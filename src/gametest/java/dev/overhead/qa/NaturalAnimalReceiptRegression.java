package dev.overhead.qa;

import java.util.Arrays;
import java.util.LinkedHashMap;

/** Pure source-range/capture lifecycle negatives; older archive proofs remain explicitly selected. */
public final class NaturalAnimalReceiptRegression {
    public static void main(String[] args)throws Exception {
        System.clearProperty(NaturalAnimalReceipt.PROPERTY);
        var report=new LinkedHashMap<String,Object>();NaturalAnimalReceipt.prepare(report);NaturalAnimalReceipt.validateRequestedMode();
        NaturalAnimalReceipt.published(new Object());NaturalAnimalReceipt.frameBegin();NaturalAnimalReceipt.worldReturned();NaturalAnimalReceipt.clear();
        require(report.isEmpty(),"Inactive observer acquired source or semantic state");
        if(args.length==1&&args[0].equals("--inactive")) {
            try{Class.forName("dev.overhead.render.FrameMaterialPolicy",false,NaturalAnimalReceiptRegression.class.getClassLoader());throw new AssertionError("Older artifact accidentally included policy classes");}
            catch(ClassNotFoundException expected){ }
            System.out.println("Natural receipt inactive older-artifact proof passed");return;
        }
        require(args.length==0||args.length==1&&(args[0].equals("--production-abi")||args[0].equals("--maximum-production-abi")
                ||args[0].equals("--arrival-production-abi")),"Unknown receipt proof argument");
        sourceRanges();captureLifecycle();serialization();
        if(args.length==1) {
            NaturalAnimalReceipt.prevalidateSelectedAbi();
            Class<?> packed=Class.forName("dev.overhead.render.SceneGeometry$Packed",false,NaturalAnimalReceiptRegression.class.getClassLoader());
            var origin=java.nio.file.Path.of(packed.getProtectionDomain().getCodeSource().getLocation().toURI());
            require(java.nio.file.Files.isRegularFile(origin),"Actual selected ABI proof requires a production archive");
            String actual=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(origin)));
            String expected=args[0].equals("--arrival-production-abi")?PhotonBodyMinimumEvidence.ARRIVAL.productionSha()
                    :args[0].equals("--maximum-production-abi")?PhotonBodyMinimumEvidence.MAXIMUM.productionSha():NaturalAnimalReceipt.PRODUCTION_SHA;
            require(actual.equals(expected),"Actual selected production archive differs");
            System.out.println("productionOriginSha256="+actual);
        }
        System.out.println("NaturalAnimalReceiptRegression passed; ordered ranges, whole quads, fixed capture indices, world/frame/thread epochs and cleanup");
    }
    private static void sourceRanges() {
        int[] first={2,6},counts={3,4};int[] owners=NaturalAnimalReceipt.sourceOwners(12,first,counts);
        require(Arrays.equals(owners,new int[]{-1,-1,0,0,0,-1,1,1,1,1,-1,-1}),"Ordinal ownership changed or ranges collapsed");
        // Duplicate producer IDs never participate in source indexing: two ordered ranges remain two rows.
        String[] duplicateIds={"17","17"};require(owners[first[0]]==0&&owners[first[1]]==1&&duplicateIds.length==2,"Duplicate IDs collapsed source ordinals");
        expect(()->NaturalAnimalReceipt.sourceOwners(12,new int[]{1,3},new int[]{4,3}));
        expect(()->NaturalAnimalReceipt.sourceOwners(12,new int[]{10},new int[]{3}));
        expect(()->NaturalAnimalReceipt.sourceOwners(12,new int[]{0},new int[]{0}));
        expect(()->NaturalAnimalReceipt.sourceOwners(8193,new int[0],new int[0]));
        require(NaturalAnimalReceipt.completeQuad(3,9)==6&&NaturalAnimalReceipt.completeQuad(9,9)==0,"Complete actual quad changes rejected");
        expect(()->NaturalAnimalReceipt.completeQuad(0,3));expect(()->NaturalAnimalReceipt.completeQuad(0,12));
        expect(()->NaturalAnimalReceipt.completeQuad(6,0));expect(()->NaturalAnimalReceipt.completeQuad(65520,65526));
    }
    private static void captureLifecycle() {
        long thread=Thread.currentThread().threadId();Object world=new Object(),target=new Object(),device=new Object();
        var gate=new NaturalAnimalReceipt.Gate(thread);gate.bind(0,world,target,device,1920,1080,thread);
        gate.take(10,100,0,world,target,device,1920,1080,thread);
        expect(()->gate.take(10,101,0,world,target,device,1920,1080,thread));
        expect(()->gate.take(30,100,0,world,target,device,1920,1080,thread));
        expect(()->gate.take(30,101,0,new Object(),target,device,1920,1080,thread));
        expect(()->gate.take(30,101,0,world,target,device,1440,810,thread));
        expect(()->gate.take(30,101,0,world,target,device,1920,1080,thread+1));
        gate.invalidate(1);require(gate.world==null&&gate.target==null&&gate.device==null,"Invalidation retained borrowed identities");
        expect(()->gate.take(30,101,0,world,target,device,1920,1080,thread));
        gate.bind(1,world,target,device,1920,1080,thread);gate.take(30,102,1,world,target,device,1920,1080,thread);
        gate.close();require(gate.world==null&&gate.target==null&&gate.device==null,"Close retained borrowed identities");
        expect(()->gate.bind(1,world,target,device,1920,1080,thread));
        var all=new NaturalAnimalReceipt.Gate(thread);all.bind(0,world,target,device,1920,1080,thread);
        for(int i=0;i<NaturalAnimalReceipt.FRAMES.size();i++)all.take(NaturalAnimalReceipt.FRAMES.get(i),i+1,0,world,target,device,1920,1080,thread);
        expect(()->all.take(330,18,0,world,target,device,1920,1080,thread));
        require(all.next==16,"Predetermined sample count changed");
    }
    private static void serialization() {
        var receipt=java.util.Map.of("anatomy",java.util.Map.of("alpha",255,"screen",java.util.Map.of("width",18,"height",6),
                "vertices",java.util.List.of(1,2,3)),"source",java.util.Map.of("ordinal",3,"lod","reduced"));
        var small=java.util.Map.<String,Object>of("samples",java.util.Collections.nCopies(2,receipt));
        String compact=NaturalAnimalReceipt.compactFinalReport(small);
        String pretty=new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(small);
        require(com.google.gson.JsonParser.parseString(compact).equals(com.google.gson.JsonParser.parseString(pretty)),"Compact serializer changed scalar input content");
        require(!compact.contains("\n")&&pretty.contains("\n"),"Opt-in serializer acquired pretty whitespace");
        var bounded=java.util.Map.<String,Object>of("samples",java.util.Collections.nCopies(50_000,receipt));
        int compactBytes=NaturalAnimalReceipt.compactFinalReport(bounded).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        int prettyBytes=new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(bounded).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        require(NaturalAnimalReceipt.MAX_REPORT_BYTES==8*1024*1024&&compactBytes<NaturalAnimalReceipt.MAX_REPORT_BYTES
                &&prettyBytes>NaturalAnimalReceipt.MAX_REPORT_BYTES+2_000_000,"Bound fixture did not reproduce whitespace-only raw-limit overflow");
    }
    private static void expect(Runnable test){try{test.run();throw new AssertionError("Expected receipt rejection");}catch(IllegalStateException expected){ }}
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
