package dev.overhead.qa;

/** Separate exact P32 target, with unchanged P26/P29 descriptors and no producer mutation. */
public final class NaturalArrivalEvidenceRegression {
    public static void main(String[] args) throws Exception {
        PhotonBodyMinimumEvidence.clear();require(!PhotonBodyMinimumEvidence.requested()&&!PhotonPresentationEvidence.requested(),"Inactive arrival acquired observer state");
        if(args.length==1&&args[0].equals("--inactive")) {
            try {Class.forName("dev.overhead.render.FrameMaterialPolicy",false,NaturalArrivalEvidenceRegression.class.getClassLoader());
                throw new AssertionError("Older artifact unexpectedly included frame policy");}
            catch(ClassNotFoundException expected) { }
            System.out.println("Natural arrival inactive on actual older archive");return;
        }
        var arrival=PhotonBodyMinimumEvidence.ARRIVAL;
        require(arrival.floor()==240&&PhotonBodyMinimumEvidence.MINIMUM.floor()==192&&PhotonBodyMinimumEvidence.MAXIMUM.floor()==240,"Existing floors changed");
        require(!arrival.productionSha().equals(PhotonBodyMinimumEvidence.MAXIMUM.productionSha())
                &&!arrival.policy().equals(PhotonBodyMinimumEvidence.MAXIMUM.policy()),"Same-floor candidates collapsed");
        System.setProperty(PhotonBodyMinimumEvidence.ARRIVAL_PROPERTY,"true");
        try {
            require(PhotonBodyMinimumEvidence.selected()==arrival,"Explicit arrival selected another target");
            for(String other:new String[]{PhotonBodyMinimumEvidence.PROPERTY,PhotonBodyMinimumEvidence.MAXIMUM_PROPERTY}) {
                System.setProperty(other,"true");try {expect(PhotonBodyMinimumEvidence::selected);}finally {System.clearProperty(other);}
            }
        } finally {System.clearProperty(PhotonBodyMinimumEvidence.ARRIVAL_PROPERTY);}
        long owner=Thread.currentThread().threadId();
        var bad=new PhotonBodyMinimumEvidence.Session(owner,arrival);bad.checkpoint("natural-surface-start");
        expect(()->bad.begin("ENTITIES_TRANSLUCENT","overhead:pipeline/iris/test",192,false));
        var session=new PhotonBodyMinimumEvidence.Session(owner,arrival);
        for(String phase:new String[]{"natural-surface","natural-underwater","constructed-pool"}) {
            session.checkpoint(phase+"-start");Object packed=new Object();session.begin("ENTITIES_TRANSLUCENT","overhead:pipeline/iris/test",240,false);
            session.callbackBegin(packed,2,240);session.usable(true);
            session.emitterBegin(packed,2,240,new PhotonBodyMinimumEvidence.Cursor(3,new byte[]{1},new byte[]{(byte)0xf0},2,240));
            for(int v=0;v<3;v++)session.uv2Returned(240,240);
            session.emitterReturned(3);session.emitterClosed();session.callbackReturned();session.end(true);session.checkpoint(phase+"-end");
        }
        session.finish();require(session.ledger.get("policy").equals(arrival.policy())&&session.ledger.get("productionJarSha256").equals(arrival.productionSha()),"Captured arrival identity differs");
        require(args.length==0||args.length==1&&args[0].equals("--production-abi"),"Unknown arrival proof");
        if(args.length==1) {
            ClassLoader loader=NaturalArrivalEvidenceRegression.class.getClassLoader();Class<?> swarm=Class.forName("dev.overhead.environment.BioluminescentSwarm",false,loader);
            var path=java.nio.file.Path.of(swarm.getProtectionDomain().getCodeSource().getLocation().toURI());require(java.nio.file.Files.isRegularFile(path),"Actual archive required");
            String sha=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(path)));
            require(sha.equals(arrival.productionSha())&&swarm.getDeclaredMethod("schoolFadeIn",int.class,boolean.class).getReturnType()==double.class,"Exact arrival archive/ABI differs");
            System.setProperty(PhotonBodyMinimumEvidence.ARRIVAL_PROPERTY,"true");
            try {require(PhotonBodyMinimumEvidence.prevalidateSelectedAbi().get("capturedBodyFloor").equals(240),"Arrival body callback ABI differs");}
            finally {System.clearProperty(PhotonBodyMinimumEvidence.ARRIVAL_PROPERTY);}
            System.out.println("productionOriginSha256="+sha);
        }
        System.out.println("NaturalArrivalEvidenceRegression passed; separate pinned identity, exact240 stream, exclusive old modes and ordered lifecycle");
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void expect(Runnable action){try{action.run();throw new AssertionError("Ambiguous or mismatched target accepted");}catch(IllegalStateException expected){}}
}
