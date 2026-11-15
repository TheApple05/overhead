package dev.overhead.qa;

/** Exact P29 contrast descriptor; the unchanged P26 descriptor still rejects floor240. */
public final class PhotonBodyMaximumRegression {
    public static void main(String[] args) throws Exception {
        PhotonBodyMinimumEvidence.clear();require(!PhotonBodyMinimumEvidence.requested()&&!PhotonBodyMinimumEvidence.active()
                &&!PhotonPresentationEvidence.requested(),"Off mode acquired shader-body state");
        if(args.length==1&&args[0].equals("--inactive")) {
            try {Class.forName("dev.overhead.render.FrameMaterialPolicy",false,PhotonBodyMaximumRegression.class.getClassLoader());
                throw new AssertionError("Older artifact unexpectedly included frame policy");}
            catch(ClassNotFoundException expected) { }
            System.out.println("Maximum observer inactive on actual older archive without FrameMaterialPolicy");return;
        }
        var minimum=PhotonBodyMinimumEvidence.MINIMUM;var maximum=PhotonBodyMinimumEvidence.MAXIMUM;
        require(minimum.floor()==192&&maximum.floor()==240&&!minimum.productionSha().equals(maximum.productionSha()),"Descriptors collapsed");
        System.setProperty(PhotonBodyMinimumEvidence.PROPERTY,"true");System.setProperty(PhotonBodyMinimumEvidence.MAXIMUM_PROPERTY,"true");
        try {expect(PhotonBodyMinimumEvidence::selected);}
        finally {System.clearProperty(PhotonBodyMinimumEvidence.PROPERTY);System.clearProperty(PhotonBodyMinimumEvidence.MAXIMUM_PROPERTY);}
        long owner=Thread.currentThread().threadId();
        expect(()->new PhotonBodyMinimumEvidence.Session(owner,new PhotonBodyMinimumEvidence.RunDescriptor(maximum.productionSha(),192,
                maximum.presentationPolicy(),maximum.policy(),maximum.receiptPolicy())));
        expect(()->new PhotonBodyMinimumEvidence.Cursor(3,new byte[]{1},new byte[]{0},2,224));
        var old=new PhotonBodyMinimumEvidence.Session(owner);old.checkpoint("natural-surface-start");
        expect(()->old.begin("ENTITIES_TRANSLUCENT","overhead:pipeline/iris/test",240,false));
        var wrong=new PhotonBodyMinimumEvidence.Session(owner,maximum);wrong.checkpoint("natural-surface-start");
        expect(()->wrong.begin("ENTITIES_TRANSLUCENT","overhead:pipeline/iris/test",192,false));
        var selected=new PhotonBodyMinimumEvidence.Session(owner,maximum);Object packed=new Object();
        for(String phase:new String[]{"natural-surface","natural-underwater","constructed-pool"}) {
            selected.checkpoint(phase+"-start");selected.begin("ENTITIES_TRANSLUCENT","overhead:pipeline/iris/test",240,false);
            selected.callbackBegin(packed,3,240);selected.usable(true);
            var cursor=new PhotonBodyMinimumEvidence.Cursor(9,new byte[]{0,1,1},new byte[]{0x31,(byte)0xf0,(byte)0xff},3,240);
            selected.emitterBegin(packed,3,240,cursor);
            for(int corner=0;corner<3;corner++)selected.uv2Returned(16,48);
            for(int vertex=0;vertex<6;vertex++)selected.uv2Returned(240,240);
            selected.emitterReturned(9);selected.emitterClosed();selected.callbackReturned();selected.end(true);selected.checkpoint(phase+"-end");
        }
        selected.finish();require(selected.ledger.get("policy").equals(maximum.policy())&&selected.ledger.get("productionJarSha256").equals(maximum.productionSha()),"Wrong captured identity");
        require(args.length==0||args.length==1&&args[0].equals("--production-abi"),"Unknown maximum proof");
        if(args.length==1) {
            Class<?> packedType=Class.forName("dev.overhead.render.SceneGeometry$Packed",false,PhotonBodyMaximumRegression.class.getClassLoader());
            var origin=java.nio.file.Path.of(packedType.getProtectionDomain().getCodeSource().getLocation().toURI());
            require(java.nio.file.Files.isRegularFile(origin),"Actual archive required");
            String sha=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(origin)));
            require(sha.equals(maximum.productionSha()),"Wrong maximum production archive");
            System.setProperty(PhotonBodyMinimumEvidence.MAXIMUM_PROPERTY,"true");
            try {require(PhotonBodyMinimumEvidence.prevalidateSelectedAbi().get("capturedBodyFloor").equals(240),"Maximum ABI selector drift");}
            finally {System.clearProperty(PhotonBodyMinimumEvidence.MAXIMUM_PROPERTY);}
            System.out.println("productionOriginSha256="+sha);
        }
        System.out.println("PhotonBodyMaximumRegression passed; exact240 stream and captured identity, P26 cross-floor rejection");
    }
    private static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void expect(Runnable action){try{action.run();throw new AssertionError("Invalid cross-mode input accepted");}catch(IllegalStateException expected){}}
}
