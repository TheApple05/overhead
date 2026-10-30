package dev.overhead.qa;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

/** Pure cursor/lifecycle negatives. Also runs inactive on real pre-FrameMaterialPolicy production archives. */
public final class PhotonBodyMinimumRegression {
    private static final byte[] ROLES={0,1,1,1,2,3},LIGHT={0x31,(byte)0xf0,(byte)0xff,0x64,0x53,0x42};
    private static final int[] BLOCK={16,192,240,192,48,32},SKY={48,240,240,96,80,64};
    public static void main(String[] args)throws Exception {
        System.clearProperty(PhotonBodyMinimumEvidence.PROPERTY);System.clearProperty(PhotonPresentationEvidence.PROPERTY);
        PhotonBodyMinimumEvidence.validateRequestedMode();PhotonBodyMinimumEvidence.clear();
        require(!PhotonBodyMinimumEvidence.active()&&!PhotonPresentationEvidence.requested(),"Default mode acquired P26 state");
        if(args.length==1&&args[0].equals("--inactive")){
            try{Class.forName("dev.overhead.render.FrameMaterialPolicy",false,PhotonBodyMinimumRegression.class.getClassLoader());
                throw new AssertionError("Inactive old-artifact proof accidentally included new production policy classes");}
            catch(ClassNotFoundException expected){ }
            System.out.println("P26 inactive proof passed on an actual archive without FrameMaterialPolicy");return;
        }
        require(args.length==0||args.length==1&&args[0].equals("--production-abi"),"Unknown P26 proof argument");
        cursorProofs();lifecycleProofs();
        if(args.length==1){
            PhotonBodyMinimumEvidence.prevalidateSelectedAbi();PhotonPresentationEvidence.prevalidateSelectedAbi();
            System.out.println("productionOriginSha256="+origin(Class.forName("dev.overhead.render.SceneGeometry$Packed",false,PhotonBodyMinimumRegression.class.getClassLoader())));
            System.out.println("harnessOriginSha256="+origin(PhotonBodyMinimumEvidence.class));
        }
        System.out.println("PhotonBodyMinimumRegression passed; exact returned UV2, captured floor, program/role/callback lifetimes and negative guards; no GPU claim");
    }
    private static void cursorProofs(){
        for(int mask=0;mask<16;mask++){
            var cursor=new PhotonBodyMinimumEvidence.Cursor(18,ROLES,LIGHT,mask,192);int count=0;
            for(int triangle=0;triangle<ROLES.length;triangle++)if((mask&(1<<ROLES[triangle]))!=0)
                for(int corner=0;corner<3;corner++){int encoded=cursor.observe(BLOCK[triangle],SKY[triangle]);
                    require(encoded>>8==ROLES[triangle]&&(encoded&255)==Byte.toUnsignedInt(LIGHT[triangle]),"Original immutable role/light witness changed");count++;}
            require(cursor.seen==count&&cursor.expected==count,"Cursor did not retain full selected triangles");
            if(count>0)cursor.returned(count);else expect(()->cursor.returned(0));
            expect(()->cursor.observe(192,240));
        }
        var legacy=new PhotonBodyMinimumEvidence.Cursor(3,null,new byte[]{0x31},1,192);
        for(int v=0;v<3;v++)legacy.observe(16,48);legacy.returned(3);
        for(int field=0;field<4;field++){
            int index=field;expect(()->new PhotonBodyMinimumEvidence.Cursor(index==0?17:18,index==1?new byte[5]:ROLES,LIGHT,index==2?16:3,index==3?128:192));
        }
        expect(()->new PhotonBodyMinimumEvidence.Cursor(3,new byte[]{4},new byte[]{0},15,192));
        var wrongBlock=new PhotonBodyMinimumEvidence.Cursor(3,new byte[]{1},new byte[]{(byte)0xf0},2,192);expect(()->wrongBlock.observe(128,240));
        var wrongSky=new PhotonBodyMinimumEvidence.Cursor(3,new byte[]{1},new byte[]{(byte)0xf0},2,192);expect(()->wrongSky.observe(192,224));
        var loweredEye=new PhotonBodyMinimumEvidence.Cursor(3,new byte[]{1},new byte[]{(byte)0xff},2,192);expect(()->loweredEye.observe(192,240));
        var changedCore=new PhotonBodyMinimumEvidence.Cursor(3,new byte[]{2},new byte[]{0x53},4,192);expect(()->changedCore.observe(192,80));
        var missing=new PhotonBodyMinimumEvidence.Cursor(3,new byte[]{1},new byte[]{(byte)0xf0},2,192);missing.observe(192,240);expect(()->missing.returned(3));
    }
    private static PhotonBodyMinimumEvidence.Session started(){var s=new PhotonBodyMinimumEvidence.Session(Thread.currentThread().threadId());s.checkpoint("natural-surface-start");return s;}
    private static void emit(PhotonBodyMinimumEvidence.Session s,Object packed){
        s.begin("ENTITIES_TRANSLUCENT","overhead:pipeline/iris/atmosphere_reverse",192,false);s.callbackBegin(packed,3,192);s.usable(true);
        s.emitterBegin(packed,3,192,new PhotonBodyMinimumEvidence.Cursor(18,ROLES,LIGHT,3,192));
        for(int triangle=0;triangle<ROLES.length;triangle++)if((3&(1<<ROLES[triangle]))!=0)
            for(int corner=0;corner<3;corner++)s.uv2Returned(BLOCK[triangle],SKY[triangle]);
        s.emitterReturned(12);s.emitterClosed();s.callbackReturned();s.end(true);
    }
    private static void lifecycleProofs()throws InterruptedException {
        var complete=started();Object packed=new Object();emit(complete,packed);complete.checkpoint("natural-surface-end");
        complete.checkpoint("natural-underwater-start");emit(complete,packed);complete.checkpoint("natural-underwater-end");
        complete.checkpoint("constructed-pool-start");emit(complete,packed);complete.checkpoint("constructed-pool-end");complete.finish();
        require(Boolean.TRUE.equals(complete.ledger.get("worldClosedNormally")),"Complete three-phase witness did not close");
        var source=(java.util.Map<?,?>)complete.points.get(1).get("sourceUv2Delta");var actual=(java.util.Map<?,?>)complete.points.get(1).get("forwardedUv2Delta");
        require(source.get("LIT_BODY").equals(java.util.Map.of("0,240",3L,"240,240",3L,"64,96",3L))
                &&actual.get("LIT_BODY").equals(java.util.Map.of("192,240",3L,"240,240",3L,"192,96",3L)),"Exact brighter-eye/original-sky histograms differ");
        expect(()->complete.begin("ENTITIES_TRANSLUCENT","overhead:pipeline/iris/atmosphere_reverse",192,false));
        for(int violation=0;violation<5;violation++){
            var s=started();int fault=violation;
            s.begin(fault==0?"EMISSIVE_ENTITIES":"ENTITIES_TRANSLUCENT","overhead:pipeline/iris/atmosphere_reverse",192,false);
            if(fault<=1)expect(()->s.callbackBegin(packed,3,fault==1?128:192));
            else {s.callbackBegin(packed,3,192);s.usable(fault!=2);
                expect(()->s.emitterBegin(fault==3?new Object():packed,fault==4?1:3,192,new PhotonBodyMinimumEvidence.Cursor(18,ROLES,LIGHT,3,192)));}
            expect(()->s.end(false));require(s.depth==0,"Failed callback retained thread context");
            expect(()->s.checkpoint("natural-surface-end"));
        }
        var failed=started();failed.begin("ENTITIES_TRANSLUCENT","overhead:pipeline/iris/atmosphere_reverse",192,false);
        failed.callbackBegin(packed,3,192);failed.usable(true);failed.emitterBegin(packed,3,192,new PhotonBodyMinimumEvidence.Cursor(18,ROLES,LIGHT,3,192));
        failed.uv2Returned(16,48);failed.emitterClosed();require(failed.counters.get("failedStreams")==1,"Failed emitter prefix was counted as complete");
        expect(()->failed.end(false));require(failed.depth==0,"Failed stream retained context");
        var missing=started();expect(()->missing.checkpoint("natural-surface-end"));
        var foreign=started();var rejected=new java.util.concurrent.atomic.AtomicBoolean();Thread thread=new Thread(()->{
            try{foreign.begin("ENTITIES_TRANSLUCENT","overhead:pipeline/iris/atmosphere_reverse",192,false);}catch(IllegalStateException expected){rejected.set(true);}});
        thread.start();thread.join();require(rejected.get()&&foreign.depth==0,"Wrong-thread callback acquired context");
    }
    private static String origin(Class<?> type)throws Exception {
        Path path=Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());require(Files.isRegularFile(path),"Packaged origin proof requires actual archives");
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
    }
    private static void expect(Runnable action){try{action.run();throw new AssertionError("Expected strict P26 witness rejection");}catch(IllegalStateException expected){ }}
    private static void require(boolean valid,String message){if(!valid)throw new AssertionError(message);}
}
