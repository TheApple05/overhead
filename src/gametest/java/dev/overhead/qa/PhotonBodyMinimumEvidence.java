package dev.overhead.qa;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** P26-only actual callback/returned-UV2 observations. No production semantic class is linked off-mode. */
public final class PhotonBodyMinimumEvidence {
    public static final String PROPERTY="overhead.qa.photonBodyMinimum";
    public static final String MAXIMUM_PROPERTY="overhead.qa.photonBodyMaximum";
    public static final String ARRIVAL_PROPERTY="overhead.qa.naturalArrival";
    public static final String PRODUCTION_SHA="dcc4c603b8492ef01a11952b7250490a51f9667a0475c9ab15e506710e9ca5be";
    public static final String PRESENTATION_POLICY="photon-p26-observed-program-selected-body-minimum-v1";
    public static final String POLICY="actual-p26-body-callback-captured-floor-returned-uv2-v1";
    public static final RunDescriptor MINIMUM=new RunDescriptor(PRODUCTION_SHA,192,PRESENTATION_POLICY,POLICY,
            "p26-natural-ordered-animal-completed-frame-input-receipts-v1");
    public static final RunDescriptor MAXIMUM=new RunDescriptor("25e034f332d4b5b2e989293a854c2533cd16bfaa361c792f54b20f4f5038a56c",240,
            "photon-p29-observed-program-selected-body-maximum-v1","actual-p29-body-callback-captured-floor-returned-uv2-v1",
            "p29-natural-ordered-animal-completed-frame-input-receipts-v1");
    public static final RunDescriptor ARRIVAL=new RunDescriptor("157f7a79eaf1f02b25aa8383bd2315f553282111e60d8007b4fe6041ad133b8b",240,
            "photon-p32-observed-program-natural-arrival-v1","actual-p32-arrival-body-callback-captured-floor-returned-uv2-v1",
            "p32-natural-arrival-completed-frame-input-receipts-v1");
    /** Selected once at preparation; no run may accept both candidates or both floors. */
    public record RunDescriptor(String productionSha,int floor,String presentationPolicy,String policy,String receiptPolicy) { }
    static final List<String> COUNTERS=List.of("bodyCallbacks","bodyCallbackReturns","bodyEmitterReturns","uv2Calls","bodyVertices","legacyVertices",
            "coreVertices","haloVertices","shadowCallbacks","staleCallbacks","failedStreams");
    private static Session session;
    private static Wire wire;
    private PhotonBodyMinimumEvidence(){ }
    public static boolean requested(){return Boolean.getBoolean(PROPERTY)||Boolean.getBoolean(MAXIMUM_PROPERTY)||Boolean.getBoolean(ARRIVAL_PROPERTY);}
    static RunDescriptor selected(){
        int modes=(Boolean.getBoolean(PROPERTY)?1:0)+(Boolean.getBoolean(MAXIMUM_PROPERTY)?1:0)+(Boolean.getBoolean(ARRIVAL_PROPERTY)?1:0);
        require(modes<=1,"Pinned body observation modes are exclusive");
        return Boolean.getBoolean(ARRIVAL_PROPERTY)?ARRIVAL:Boolean.getBoolean(MAXIMUM_PROPERTY)?MAXIMUM:MINIMUM;
    }
    public static void validateRequestedMode(){
        if(!requested())return;
        ShaderCompatibilityEvidence.validateRequestedMode();
        require(!Boolean.getBoolean(PhotonPresentationEvidence.PROPERTY)&&ShaderCompatibilityEvidence.requested()
                &&selected().productionSha().equals(System.getProperty("overhead.qa.expectedEvidenceJarSha256"))
                &&(!(Boolean.getBoolean(MAXIMUM_PROPERTY)||Boolean.getBoolean(ARRIVAL_PROPERTY))||Boolean.getBoolean(NaturalAnimalReceipt.PROPERTY))
                &&"photon_v1.4.zip".equals(System.getProperty("overhead.qa.shaderPack"))
                &&!ShaderMaterialDiagnosticEvidence.requested()&&!BodyLightDiagnosticEvidence.requested(),"Exact separate P26 functional recipe required");
    }
    static void prepare(Map<String,Object> report)throws ReflectiveOperationException {
        if(!requested())return;
        validateRequestedMode();require(session==null,"Duplicate selected body stream session");wire=Wire.create();session=new Session(Thread.currentThread().threadId(),selected());
        report.put(session.descriptor==ARRIVAL?"photonNaturalArrival":session.descriptor==MAXIMUM?"photonBodyMaximum":"photonBodyMinimum",session.ledger);
    }
    public static boolean active(){return requested()&&session!=null&&session.phaseOpen;}
    static void contextBegin(String program,String pipeline,int capturedFloor,boolean shadow){if(active())session.begin(program,pipeline,capturedFloor,shadow);}
    static void contextEnd(boolean returned){if(active())session.end(returned);}
    static void usableReturned(boolean usable){if(active())session.usable(usable);}
    public static void callbackBegin(Object packed,int mask,int floor){if(active())session.callbackBegin(packed,mask,floor);}
    public static void callbackReturned(){if(active())session.callbackReturned();}
    public static void emitterBegin(Object packed,int mask,int floor){
        if(!active())return;
        try{session.emitterBegin(packed,mask,floor,wire.cursor(packed,mask,floor));}
        catch(ReflectiveOperationException error){throw new IllegalStateException("Cannot observe actual original packed light/role bytes",error);}
    }
    /** Called only after the actual owned setUv2 invocation returns, preserving its fluent return unchanged. */
    public static void uv2Returned(int block,int sky){if(active())session.uv2Returned(block,sky);}
    public static void emitterReturned(int actual){if(active())session.emitterReturned(actual);}
    public static void emitterClosed(){if(active())session.emitterClosed();}
    static void checkpoint(String name){if(requested()){require(session!=null,"Missing P26 stream session");session.checkpoint(name);}}
    static void worldClosedNormally(){if(requested()){require(session!=null,"Missing P26 close");session.finish();}}
    static void clear(){session=null;wire=null;}
    public static Map<String,Object> prevalidateSelectedAbi()throws ReflectiveOperationException {
        ClassLoader loader=PhotonBodyMinimumEvidence.class.getClassLoader();Class<?> renderer=Class.forName("dev.overhead.render.OverheadRenderer",false,loader);
        Class<?> packed=Class.forName("dev.overhead.render.SceneGeometry$Packed",false,loader),vertex=Class.forName("com.mojang.blaze3d.vertex.VertexConsumer",false,loader);
        Class<?> state=Class.forName("dev.overhead.render.OverheadRenderer$FrameState",false,loader),pose=Class.forName("com.mojang.blaze3d.vertex.PoseStack$Pose",false,loader);
        Method emitter=packed.getDeclaredMethod("emitIrisEntitySelectedBodyLit",vertex,int.class,int.class);
        require(emitter.getReturnType()==int.class&&Arrays.stream(packed.getDeclaredMethods()).filter(m->m.getName().equals(emitter.getName())).count()==1,"Ambiguous/missing direct body emitter ABI");
        Method callback=renderer.getDeclaredMethod("lambda$selectedBodyDraw$0",state,packed,int.class,int.class,pose,vertex);
        require(callback.getReturnType()==void.class&&Arrays.stream(renderer.getDeclaredMethods()).filter(m->m.getName().startsWith("lambda$selectedBodyDraw$")).count()==1,"Ambiguous body callback ABI");
        Wire.create();return Map.of("newBodyCallbacks",1,"newIntEmitters",1,"capturedBodyFloor",selected().floor());
    }
    static final class Wire {
        final Field colors,roles,light;
        Wire(Field colors,Field roles,Field light){this.colors=colors;this.roles=roles;this.light=light;}
        static Wire create()throws ReflectiveOperationException {
            Class<?> packed=Class.forName("dev.overhead.render.SceneGeometry$Packed",false,PhotonBodyMinimumEvidence.class.getClassLoader());
            Field colors=field(packed,"colors",int[].class),roles=field(packed,"shaderRoles",byte[].class),light=field(packed,"shaderLight",byte[].class);
            return new Wire(colors,roles,light);
        }
        static Field field(Class<?> type,String name,Class<?> expected)throws ReflectiveOperationException {
            Field field=type.getDeclaredField(name);require(field.getType()==expected,"Unknown packed stream field ABI");field.setAccessible(true);return field;
        }
        Cursor cursor(Object packed,int mask,int floor)throws IllegalAccessException {
            return new Cursor(((int[])colors.get(packed)).length,(byte[])roles.get(packed),(byte[])light.get(packed),mask,floor);
        }
    }
    /** Borrowed immutable bytes exist only during one emitter call and are cleared in its finally hook. */
    static final class Cursor {
        final int vertices,mask,floor,expected;final byte[] roles,light;final int[] actualRoles=new int[4];
        int triangle,corner,seen;
        Cursor(int vertices,byte[] roles,byte[] light,int mask,int floor){
            require(vertices>=0&&vertices<=65520&&vertices%3==0&&mask>=0&&mask<=15&&(floor==192||floor==240),"Invalid bounded selected body stream input");
            int triangles=vertices/3;require((roles==null||roles.length==triangles)&&(light==null||light.length==triangles),"Original packed lengths differ");
            this.vertices=vertices;this.roles=roles;this.light=light;this.mask=mask;this.floor=floor;
            int total=0;for(int i=0;i<triangles;i++){int role=role(i);if((mask&(1<<role))!=0)total+=3;}expected=total;
        }
        int role(int index){int role=roles==null?0:Byte.toUnsignedInt(roles[index]);require(role<4,"Unknown original role byte");return role;}
        int observe(int actualBlock,int actualSky){
            while(triangle<vertices/3&&(mask&(1<<role(triangle)))==0)triangle++;
            require(triangle<vertices/3&&seen<expected,"Duplicated/unselected UV2 call");
            int role=role(triangle),source=light==null?255:Byte.toUnsignedInt(light[triangle]);
            int originalBlock=(source&15)<<4,sky=source&240,expectedBlock=role==1?Math.max(originalBlock,floor):originalBlock;
            require(actualBlock==expectedBlock&&actualSky==sky,"Actual forwarded BODY floor, original sky or non-BODY light differs");
            actualRoles[role]++;seen++;if(++corner==3){corner=0;triangle++;}
            return role<<8|source;
        }
        void returned(int actual){require(actual==expected&&actual==seen&&actual>0&&actual%3==0&&corner==0,"Returned int and exact complete UV2 stream differ");}
    }
    static final class Context {
        final String program,pipeline;final int capturedFloor;final boolean shadow;
        Boolean usable;Object callbackPacked;int callbackMask,callbackFloor;boolean body,callbackReturned,emitterReturned;Cursor cursor;
        Context(String program,String pipeline,int capturedFloor,boolean shadow){this.program=program;this.pipeline=pipeline;this.capturedFloor=capturedFloor;this.shadow=shadow;}
    }
    static final class Session {
        final long owner;final RunDescriptor descriptor;final Context[] stack=new Context[4];int depth;boolean phaseOpen,closed;long violations;
        final Map<String,Object> ledger=new LinkedHashMap<>();final Map<String,Long> counters=zero(),baseline=zero();
        final long[] source=new long[1024],forwarded=new long[1024],deltas=new long[64],sourceBase=new long[1024],forwardedBase=new long[1024],deltaBase=new long[64];
        final List<Map<String,Object>> points=new ArrayList<>();
        Session(long owner){this(owner,MINIMUM);}
        Session(long owner,RunDescriptor descriptor){this.owner=owner;require(descriptor==MINIMUM||descriptor==MAXIMUM||descriptor==ARRIVAL,"Unknown selected body descriptor");this.descriptor=descriptor;
            ledger.put("schemaVersion",1);ledger.put("policy",descriptor.policy());ledger.put("status","running");ledger.put("productionJarSha256",descriptor.productionSha());
            ledger.put("checkpoints",List.of());ledger.put("worldClosedNormally",false);ledger.put("gpuCompletionClaimed",false);ledger.put("performanceAcceptance",false);}
        void guard(boolean valid,String message){if(!valid){violations++;throw new IllegalStateException(message);}}
        void owner(){guard(Thread.currentThread().threadId()==owner,"P26 observer thread changed");}
        Context current(){owner();guard(depth>0,"P26 callback/emitter lacks actual submission context");return stack[depth-1];}
        void add(String name,long amount){long old=counters.get(name);guard(amount>=0&&old<=1_000_000_000_000L-amount,"P26 counter overflow");counters.put(name,old+amount);}
        void increment(long[] data,int index){guard(data[index]<1_000_000_000_000L,"P26 histogram overflow");data[index]++;}
        void begin(String program,String pipeline,int floor,boolean shadow){owner();guard(phaseOpen&&!closed&&depth<stack.length&&floor==descriptor.floor()
                &&PhotonPresentationEvidence.PROGRAMS.contains(program)&&pipeline.startsWith("overhead:pipeline/iris/"),"Unknown actual P26 callback binding/floor");
            stack[depth++]=new Context(program,pipeline,floor,shadow);}
        void usable(boolean value){Context c=current();guard(c.usable==null,"Duplicate actual usability return");c.usable=value;if(c.body&&!value)add("staleCallbacks",1);}
        void callbackBegin(Object packed,int mask,int floor){Context c=current();guard(!c.body&&packed!=null&&mask>=0&&mask<=15&&floor==c.capturedFloor
                &&floor==descriptor.floor()&&c.program.equals("ENTITIES_TRANSLUCENT"),"Actual body callback does not match captured frame/program/floor");
            c.body=true;c.callbackPacked=packed;c.callbackMask=mask;c.callbackFloor=floor;add("bodyCallbacks",1);if(c.shadow)add("shadowCallbacks",1);}
        void callbackReturned(){Context c=current();guard(c.body&&!c.callbackReturned&&c.cursor==null,"Missing/duplicate body callback return");c.callbackReturned=true;add("bodyCallbackReturns",1);}
        void emitterBegin(Object packed,int mask,int floor,Cursor cursor){Context c=current();guard(c.body&&Boolean.TRUE.equals(c.usable)&&!c.shadow&&c.cursor==null&&!c.emitterReturned
                &&c.callbackPacked==packed&&c.callbackMask==mask&&c.callbackFloor==floor&&cursor.floor==floor&&cursor.mask==mask,
                "Unscoped/nested/stale selected body emitter or different captured args");c.cursor=cursor;}
        void uv2Returned(int block,int sky){Context c=current();guard(c.cursor!=null,"UV2 return outside actual new emitter");int encoded=c.cursor.observe(block,sky),role=encoded>>8,original=encoded&255;
            increment(source,role*256+original);increment(forwarded,role*256+(sky|(block>>4)));increment(deltas,role*16+(block-((original&15)<<4))/16);add("uv2Calls",1);}
        void emitterReturned(int actual){Context c=current();guard(c.cursor!=null&&!c.emitterReturned,"Missing/duplicate P26 emitter return");c.cursor.returned(actual);
            c.emitterReturned=true;add("bodyEmitterReturns",1);add("legacyVertices",c.cursor.actualRoles[0]);add("bodyVertices",c.cursor.actualRoles[1]);
            add("coreVertices",c.cursor.actualRoles[2]);add("haloVertices",c.cursor.actualRoles[3]);}
        void emitterClosed(){Context c=current();if(c.cursor!=null&&!c.emitterReturned)add("failedStreams",1);c.cursor=null;}
        void end(boolean returned){Context c=current();stack[--depth]=null;
            guard(returned&&c.cursor==null&&(!c.body||c.callbackReturned&&c.usable!=null&&(c.usable?c.emitterReturned:!c.emitterReturned)),"Incomplete/failed P26 callback lifecycle");}
        void checkpoint(String name){owner();guard(!closed&&violations==0&&depth==0&&points.size()<6&&ShaderCompatibilityEvidence.CHECKPOINTS.get(points.size()).equals(name),"P26 phase order/lifecycle differs");
            boolean end=name.endsWith("-end");guard(phaseOpen==end,"P26 phase boundary differs");var delta=difference(counters,baseline,end);
            if(end)guard(delta.get("bodyCallbacks")>0&&delta.get("bodyCallbacks").equals(delta.get("bodyCallbackReturns"))
                    &&delta.get("bodyCallbacks").equals(delta.get("bodyEmitterReturns"))&&delta.get("bodyVertices")>0
                    &&delta.get("uv2Calls")==delta.get("bodyVertices")+delta.get("legacyVertices")
                    &&delta.get("coreVertices")==0&&delta.get("haloVertices")==0&&delta.get("shadowCallbacks")==0
                    &&delta.get("staleCallbacks")==0&&delta.get("failedStreams")==0,"Missing actual BODY callback/UV2 coverage or invalid role/shadow/stale forwarding");
            points.add(Map.of("name",name,"counters",Map.copyOf(counters),"phaseDelta",delta,"capturedBodyFloor",descriptor.floor(),
                    "sourceUv2",histogram(source,null),"forwardedUv2",histogram(forwarded,null),"blockDeltas",deltaHistogram(deltas,null),
                    "sourceUv2Delta",histogram(source,end?sourceBase:source),"forwardedUv2Delta",histogram(forwarded,end?forwardedBase:forwarded),"blockDeltasDelta",deltaHistogram(deltas,end?deltaBase:deltas)));
            ledger.put("checkpoints",List.copyOf(points));phaseOpen=!end;
            if(!end){baseline.putAll(counters);System.arraycopy(source,0,sourceBase,0,source.length);System.arraycopy(forwarded,0,forwardedBase,0,forwarded.length);System.arraycopy(deltas,0,deltaBase,0,deltas.length);}
        }
        void finish(){owner();guard(points.size()==6&&!phaseOpen&&depth==0&&violations==0&&!closed,"Incomplete P26 normal close");closed=true;ledger.put("worldClosedNormally",true);ledger.put("status","actual_body_floor_observed_requires_natural_visual_review");}
    }
    static Map<String,Long> zero(){var result=new LinkedHashMap<String,Long>();for(String key:COUNTERS)result.put(key,0L);return result;}
    static Map<String,Long> difference(Map<String,Long> values,Map<String,Long> start,boolean end){var result=new LinkedHashMap<String,Long>();values.forEach((key,value)->result.put(key,end?value-start.get(key):0));return Map.copyOf(result);}
    static Map<String,Map<String,Long>> histogram(long[] data,long[] base){var result=new LinkedHashMap<String,Map<String,Long>>();for(int role=0;role<4;role++){
        var values=new LinkedHashMap<String,Long>();for(int light=0;light<256;light++){int index=role*256+light;long count=data[index]-(base==null?0:base[index]);if(count>0)values.put(((light&15)<<4)+","+(light&240),count);}
        result.put(PhotonPresentationEvidence.ROLES.get(role),Map.copyOf(values));}return Map.copyOf(result);}
    static Map<String,Map<String,Long>> deltaHistogram(long[] data,long[] base){var result=new LinkedHashMap<String,Map<String,Long>>();for(int role=0;role<4;role++){
        var values=new LinkedHashMap<String,Long>();for(int step=0;step<16;step++){int index=role*16+step;long count=data[index]-(base==null?0:base[index]);if(count>0)values.put(Integer.toString(step*16),count);}
        result.put(PhotonPresentationEvidence.ROLES.get(role),Map.copyOf(values));}return Map.copyOf(result);}
    static void require(boolean valid,String message){if(!valid)throw new IllegalStateException(message);}
}
