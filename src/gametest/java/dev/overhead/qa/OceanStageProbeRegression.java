package dev.overhead.qa;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.zip.ZipFile;

/** Pure clocks/nesting/unavailability/callsite guards. No game/native execution. */
public final class OceanStageProbeRegression {
    private static int checks;
    private OceanStageProbeRegression() { }
    private static void check(boolean value,String reason){if(!value)throw new AssertionError(reason);checks++;}
    private static void rejected(Runnable operation){try{operation.run();}catch(IllegalStateException expected){checks++;return;}throw new AssertionError("Invalid probe observation accepted");}
    static final class Clock implements LongSupplier {
        long value;int calls;
        @Override public long getAsLong(){calls++;return value;}
    }
    static final class Fixture {
        final Clock wall=new Clock(),cpu=new Clock(),bytes=new Clock(),thread=new Clock();
        final OceanStageProbe.Collector ledger;
        Fixture(boolean cpuAvailable,boolean bytesAvailable,int rows){thread.value=7;ledger=new OceanStageProbe.Collector(wall,cpu,bytes,thread,7,cpuAvailable,bytesAvailable,rows);}
        void at(long w,long c,long b){wall.value=w;cpu.value=c;bytes.value=b;}
        void enter(OceanStageProbe.Stage stage,long w,long c,long b){at(w,c,b);ledger.enter(stage);}
        void exit(OceanStageProbe.Stage stage,long w,long c,long b){at(w,c,b);ledger.exit(stage);}
    }
    @SuppressWarnings("unchecked") private static Map<String,Object> stage(Map<String,Object> report,String name){
        var row=((List<Map<String,Object>>)report.get("rows")).getFirst();return (Map<String,Object>)((Map<?,?>)row.get("stages")).get(name);
    }
    private static void complete(Fixture f){
        f.ledger.start();f.enter(OceanStageProbe.Stage.CLIENT_ENVELOPE,0,0,0);
        f.enter(OceanStageProbe.Stage.OCEAN_CORE,10,8,5);
        f.enter(OceanStageProbe.Stage.HABITAT_SELECTION,20,10,8);f.exit(OceanStageProbe.Stage.HABITAT_SELECTION,30,14,16);
        f.enter(OceanStageProbe.Stage.MOVE_AND_EXTRACT,50,20,24);
        f.enter(OceanStageProbe.Stage.HABITAT_EFFECTS,60,25,30);
        f.enter(OceanStageProbe.Stage.PLANKTON_GLINT_PASS,70,30,35);
        int before=f.wall.calls+f.cpu.calls+f.bytes.calls;
        f.ledger.column(12,8);f.ledger.column(12,8);f.ledger.column(99,8);
        check(before==f.wall.calls+f.cpu.calls+f.bytes.calls,"Column counters performed timing/allocation reads");
        f.exit(OceanStageProbe.Stage.PLANKTON_GLINT_PASS,100,45,50);
        f.exit(OceanStageProbe.Stage.HABITAT_EFFECTS,120,55,60);
        f.exit(OceanStageProbe.Stage.MOVE_AND_EXTRACT,140,70,70);f.exit(OceanStageProbe.Stage.OCEAN_CORE,160,85,80);
        f.enter(OceanStageProbe.Stage.CLOUD_PUBLICATION,170,90,85);f.exit(OceanStageProbe.Stage.CLOUD_PUBLICATION,180,95,90);
        f.exit(OceanStageProbe.Stage.CLIENT_ENVELOPE,200,100,100);f.ledger.stop();
    }
    private static void clockAccounting(){
        Fixture f=new Fixture(true,true,2);complete(f);var report=f.ledger.report();
        check(stage(report,"CLIENT_ENVELOPE").get("wallNanos").equals(200L),"Wall time unavailable");
        check(stage(report,"CLIENT_ENVELOPE").get("threadCpuNanos").equals(100L),"Wall time was mislabeled as CPU");
        check(stage(report,"CLIENT_ENVELOPE").get("exclusiveWallNanos").equals(40L),"Inclusive children double-counted");
        check(stage(report,"CLIENT_ENVELOPE").get("exclusiveThreadCpuNanos").equals(18L),"CPU child accounting differs");
        check(stage(report,"CLIENT_ENVELOPE").get("exclusiveAllocatedBytes").equals(20L),"Allocation child accounting differs");
        check(stage(report,"OCEAN_CORE").get("exclusiveWallNanos").equals(50L),"Ocean child accounting differs");
        check(stage(report,"HABITAT_EFFECTS").get("exclusiveWallNanos").equals(30L),"Whole loop was not isolated");
        var row=((List<?>)report.get("rows")).getFirst();var values=(Map<?,?>)row;
        check(values.get("columnCalls").equals(3L) && values.get("habitatHashTimeGroups").equals(2L)
                && values.get("duplicateHashTimeColumns").equals(1L),"Hash/time group counter differs");
        check(values.get("cloudPublished").equals(true),"Publication was not aligned to the same tick");
        rejected(f.ledger::start);
    }
    private static void unavailable(){
        Fixture f=new Fixture(false,false,1);complete(f);var report=f.ledger.report();
        check(stage(report,"CLIENT_ENVELOPE").get("threadCpuNanos")==null,"Unsupported CPU fabricated zero");
        check(stage(report,"CLIENT_ENVELOPE").get("allocatedBytes")==null,"Unsupported bytes fabricated zero");
        check(f.cpu.calls==0 && f.bytes.calls==0,"Unsupported provider was queried");
        var serialized=com.google.gson.JsonParser.parseString(OceanStageProbe.json(report)).getAsJsonObject()
                .getAsJsonArray("rows").get(0).getAsJsonObject().getAsJsonObject("stages").getAsJsonObject("CLIENT_ENVELOPE");
        check(serialized.has("threadCpuNanos") && serialized.get("threadCpuNanos").isJsonNull()
                && serialized.has("allocatedBytes") && serialized.get("allocatedBytes").isJsonNull(),
                "Unavailable counter keys were omitted from serialized evidence");
        var completeness=(Map<?,?>)report.get("metricCompleteness");
        check(((Map<?,?>)completeness.get("threadCpuNanos")).get("complete").equals(false),"Missing CPU promoted to complete");
        Fixture negative=new Fixture(true,true,1);negative.ledger.start();
        negative.enter(OceanStageProbe.Stage.CLIENT_ENVELOPE,0,10,10);
        negative.enter(OceanStageProbe.Stage.OCEAN_CORE,1,20,20);
        negative.exit(OceanStageProbe.Stage.OCEAN_CORE,2,-1,-1);negative.exit(OceanStageProbe.Stage.CLIENT_ENVELOPE,3,-1,-1);negative.ledger.stop();
        check(stage(negative.ledger.report(),"OCEAN_CORE").get("threadCpuNanos")==null,"Negative CPU fabricated elapsed value");
    }
    private static void invalidLifetimes(){
        Fixture cross=new Fixture(true,true,1);cross.thread.value=8;rejected(cross.ledger::start);
        Fixture missing=new Fixture(true,true,1);missing.ledger.start();missing.enter(OceanStageProbe.Stage.CLIENT_ENVELOPE,0,0,0);
        rejected(()->missing.exit(OceanStageProbe.Stage.CLIENT_ENVELOPE,10,10,10));
        Fixture bad=new Fixture(true,true,1);bad.ledger.start();bad.enter(OceanStageProbe.Stage.CLIENT_ENVELOPE,0,0,0);
        rejected(()->bad.enter(OceanStageProbe.Stage.PLANKTON_GLINT_PASS,1,1,1));
        Fixture open=new Fixture(true,true,1);open.ledger.start();open.enter(OceanStageProbe.Stage.CLIENT_ENVELOPE,0,0,0);rejected(open.ledger::stop);
        Fixture counter=new Fixture(true,true,1);counter.ledger.start();rejected(()->counter.ledger.column(1,1));
        Fixture exhausted=new Fixture(true,true,1);complete(exhausted);
        exhausted.ledger.active=true;rejected(()->exhausted.enter(OceanStageProbe.Stage.CLIENT_ENVELOPE,300,200,200));
    }
    private static void signedWallOrigin(){
        for(long[] clock:new long[][]{{-200,-170,-150,-100},{-30,-20,20,30},
                {Long.MAX_VALUE-5,Long.MAX_VALUE-4,Long.MIN_VALUE+1,Long.MIN_VALUE+5}}) {
            Fixture f=new Fixture(true,true,1);f.ledger.start();
            f.enter(OceanStageProbe.Stage.CLIENT_ENVELOPE,clock[0],0,0);
            f.enter(OceanStageProbe.Stage.OCEAN_CORE,clock[1],10,10);
            f.exit(OceanStageProbe.Stage.OCEAN_CORE,clock[2],20,20);
            f.exit(OceanStageProbe.Stage.CLIENT_ENVELOPE,clock[3],30,30);f.ledger.stop();
            check(stage(f.ledger.report(),"CLIENT_ENVELOPE").get("wallNanos").equals(clock[3]-clock[0]),
                    "Legal signed nanoTime origin or wrap was mistaken for a missing duration");
        }
        Fixture reversed=new Fixture(true,true,1);reversed.ledger.start();
        reversed.enter(OceanStageProbe.Stage.CLIENT_ENVELOPE,100,0,0);
        reversed.enter(OceanStageProbe.Stage.OCEAN_CORE,101,10,10);
        reversed.exit(OceanStageProbe.Stage.OCEAN_CORE,102,20,20);
        rejected(()->reversed.exit(OceanStageProbe.Stage.CLIENT_ENVELOPE,99,30,30));
    }
    private static byte[] syntheticLoop(boolean missingValidation,boolean movedColumn){
        // ASM-only callsite inventory, deliberately never defined as an executable JVM class.
        ClassWriter out=new ClassWriter(0);out.visit(Opcodes.V17,Opcodes.ACC_PUBLIC,"dev/overhead/environment/BioluminescentSwarm",null,"java/lang/Object",null);
        var method=out.visitMethod(Opcodes.ACC_PRIVATE,"extractHabitats",OceanStageProbeAbi.HABITATS,null,null);method.visitCode();
        for(int phase=0;phase<3;phase++){
            method.visitMethodInsn(Opcodes.INVOKEINTERFACE,"java/util/List","iterator","()Ljava/util/Iterator;",true);
            if(phase==(movedColumn?2:1))method.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/overhead/environment/BioluminescentSwarm","planktonColumnInto","()V",false);
            if(phase==1){
                if(!missingValidation)method.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"dev/overhead/environment/BioluminescentSwarm","verified","(Ldev/overhead/render/PlanktonColumn$Scratch;)Z",false);
                method.visitMethodInsn(Opcodes.INVOKESTATIC,"dev/overhead/environment/BioluminescentSwarm","surfaceGlint","()V",false);
            }
        }
        method.visitInsn(Opcodes.RETURN);method.visitMaxs(0,0);method.visitEnd();out.visitEnd();return out.toByteArray();
    }
    private static void inactiveIsolation() throws Exception {
        String name="dev.overhead.qa.EarlyOceanQaMixinPlugin";
        byte[] bytes;try(var stream=OceanStageProbeRegression.class.getClassLoader().getResourceAsStream(name.replace('.','/')+".class")){bytes=stream.readAllBytes();}
        ClassLoader isolated=new ClassLoader(OceanStageProbeRegression.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String candidate,boolean resolve) throws ClassNotFoundException {
                if(candidate.startsWith("dev.overhead.qa.OceanStage") || candidate.startsWith("dev.overhead.qa.mixin.OceanStage")
                        || candidate.startsWith("dev.overhead.render.PlanktonColumn"))throw new ClassNotFoundException("Optional family deliberately unavailable");
                if(!candidate.equals(name))return super.loadClass(candidate,resolve);
                Class<?> loaded=findLoadedClass(candidate);if(loaded==null)loaded=defineClass(candidate,bytes,0,bytes.length);
                if(resolve)resolveClass(loaded);return loaded;
            }
        };
        String saved=System.getProperty(OceanStageProbe.PROPERTY);System.clearProperty(OceanStageProbe.PROPERTY);
        try {
            Class<?> plugin=Class.forName(name,true,isolated);Object target=plugin.getConstructor().newInstance();
            check(Boolean.FALSE.equals(plugin.getMethod("shouldApplyMixin",String.class,String.class).invoke(target,
                    "not.present.OldProduction","dev.overhead.qa.mixin.OceanStageSwarmMixin")),
                    "Inactive optional hook linked its unavailable helper or P22 target types");
        } finally {if(saved==null)System.clearProperty(OceanStageProbe.PROPERTY);else System.setProperty(OceanStageProbe.PROPERTY,saved);}
    }
    private static void modeAndCallsiteGuards() {
        OceanStageProbeAbi.validateLoop(syntheticLoop(false,false));checks++;
        rejected(()->OceanStageProbeAbi.validateLoop(syntheticLoop(true,false)));
        rejected(()->OceanStageProbeAbi.validateLoop(syntheticLoop(false,true)));
        String[] names={OceanStageProbe.PROPERTY,"overhead.qa.earlyOceanAllocationOnly","overhead.qa.logicalPrefixObservation","overhead.qa.sceneResetV4","overhead.qa.earlyOceanTimingOnly"};
        String[] saved=new String[names.length];for(int i=0;i<names.length;i++)saved[i]=System.getProperty(names[i]);
        try {
            for(String name:names)System.clearProperty(name);
            var plugin=new EarlyOceanQaMixinPlugin();
            check(!plugin.shouldApplyMixin("does.not.exist","dev.overhead.qa.mixin.OceanStageSwarmMixin"),"Inactive probe resolved a target");
            System.setProperty(OceanStageProbe.PROPERTY,"true");rejected(OceanStageProbe::validateRequestedMode);
            for(int i=1;i<=3;i++)System.setProperty(names[i],"true");OceanStageProbe.validateRequestedMode();checks++;
            System.setProperty(names[4],"true");rejected(OceanStageProbe::validateRequestedMode);
        } finally {for(int i=0;i<names.length;i++){if(saved[i]==null)System.clearProperty(names[i]);else System.setProperty(names[i],saved[i]);}}
    }
    public static void main(String[] args) throws Exception {
        if(args.length>1)throw new IllegalArgumentException("Optional exact P22 archive only");
        clockAccounting();unavailable();invalidLifetimes();signedWallOrigin();modeAndCallsiteGuards();inactiveIsolation();
        if(args.length==1){Path jar=Path.of(args[0]);check(OceanStageProbeAbi.sha(Files.readAllBytes(jar)).equals(OceanStageProbe.PRODUCTION),"Selected P22 differs");
            try(ZipFile archive=new ZipFile(jar.toFile())){OceanStageProbeAbi.validateLoop(archive.getInputStream(archive.getEntry(OceanStageProbeAbi.SWARM)).readAllBytes());checks++;}}
        System.out.println("Ocean coarse probe guards passed: checks="+checks+"; actualP22AbiProof="+(args.length==1?"verified":"not_requested")+"; no native/performance acceptance");
    }
}
