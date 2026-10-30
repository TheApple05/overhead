package dev.overhead.qa;

/** Must also run on actual older production archives which have no semantic-role class. */
public final class ShaderMaterialInactiveRegression {
    public static void main(String[] args) {
        System.clearProperty(ShaderMaterialDiagnosticEvidence.PROPERTY);
        new ShaderMaterialDiagnosticBootstrap().onInitializeClient();
        ShaderMaterialDiagnosticEvidence.validateRequestedMode();
        if(ShaderMaterialDiagnosticEvidence.requested() || ShaderMaterialDiagnosticEvidence.isolatesProductionRenderer())
            throw new AssertionError("Inactive material diagnostic acquired state");
        ShaderMaterialDiagnosticEvidence.clear();
        preparationSelection();
        framingPosition();
        playerAnchor();
        cloudOption();
        if(!ShaderCompatibilityEvidence.shouldFreezeShaderTime("photon_v1.4.zip",false,false)
                || ShaderCompatibilityEvidence.shouldFreezeShaderTime("photon_v1.4.zip",false,true))
            throw new AssertionError("Existing clock defaults changed");
        try {
            System.setProperty(ShaderMaterialDiagnosticEvidence.PROPERTY,"true");
            expect(ShaderMaterialDiagnosticEvidence::validateRequestedMode);
            System.setProperty(ShaderCompatibilityEvidence.LIVE_CLOCK_PROPERTY,"true");
            System.setProperty("overhead.qa.shaderPack","photon_v1.4.zip");
            System.setProperty("overhead.qa.expectedEvidenceJarSha256","0".repeat(64));
            expect(ShaderMaterialDiagnosticEvidence::validateRequestedMode);
            System.setProperty("overhead.qa.expectedEvidenceJarSha256",ShaderMaterialDiagnosticEvidence.PRODUCTION_SHA);
            ShaderMaterialDiagnosticEvidence.validateRequestedMode();
            System.setProperty(ShaderCompatibilityEvidence.PROPERTY,"true");
            expect(ShaderMaterialDiagnosticEvidence::validateRequestedMode);
        } finally {
            for(String name:new String[]{ShaderMaterialDiagnosticEvidence.PROPERTY,ShaderCompatibilityEvidence.PROPERTY,
                    ShaderCompatibilityEvidence.LIVE_CLOCK_PROPERTY,"overhead.qa.shaderPack","overhead.qa.expectedEvidenceJarSha256"})System.clearProperty(name);
            ShaderMaterialDiagnosticEvidence.clear();
        }
        System.out.println("ShaderMaterialInactiveRegression passed; no semantic-role or Iris API is required");
    }
    private static void expect(Runnable action) {
        try {action.run();throw new AssertionError("Expected inactive/unsupported mode rejection");}
        catch(IllegalStateException expected) { }
    }
    private static void preparationSelection() {
        for(int threshold:new int[]{1,79,80,120,240}) {
            int[] steps={0},probes={0},firstProbe={0};
            int selected=ShaderMaterialDiagnosticEvidence.selectPreparation(tick->{
                if(tick!=steps[0]+1)throw new AssertionError("Production steps skipped/reordered");steps[0]=tick;
            },()->{probes[0]++;if(firstProbe[0]==0)firstProbe[0]=steps[0];return steps[0]>=threshold;},()->"unused");
            int expected=Math.max(80,threshold);
            if(selected!=expected || steps[0]!=expected || firstProbe[0]!=80 || probes[0]!=expected-79)
                throw new AssertionError("Did not stop at first qualifying input topology within80..240");
        }
        int[] steps={0},probes={0};
        try {
            ShaderMaterialDiagnosticEvidence.selectPreparation(tick->steps[0]=tick,()->{probes[0]++;return false;},
                    ()->"missingTypes=[jelly_detailed]; sourceCounts={selectedAnimals=24}");
            throw new AssertionError("No-selection preparation must fail");
        }catch(IllegalStateException expected) {
            if(steps[0]!=240 || probes[0]!=161 || !expected.getMessage().contains("missingTypes=[jelly_detailed]")
                    || !expected.getMessage().contains("sourceCounts={selectedAnimals=24}"))
                throw new AssertionError("Preparation timeout lost exact bounds or missing input evidence");
        }
    }
    private static void framingPosition() {
        var school=new dev.overhead.scene.Vec3d(196.5,78.5,-2.5);
        var eye=new dev.overhead.scene.Vec3d(196.5,78.32,-5.5);var foot=new dev.overhead.scene.Vec3d(196.5,76.7,-5.5);
        var destination=ShaderMaterialDiagnosticEvidence.framingPosition(school,eye,foot);
        if(destination.x()!=196.5||destination.z()!=-10.5||destination.y()!=foot.y())throw new AssertionError("Fixed framing changed direction/height/distance");
        var diagonal=ShaderMaterialDiagnosticEvidence.framingPosition(school,school.add(-3,0,-4),foot);
        if(Math.abs(Math.hypot(diagonal.x()-school.x(),diagonal.z()-school.z())-8)>1e-12||diagonal.y()!=foot.y())throw new AssertionError("Diagonal framing distance changed");
        expect(()->ShaderMaterialDiagnosticEvidence.framingPosition(school,school,foot));
        expect(()->ShaderMaterialDiagnosticEvidence.framingPosition(school,new dev.overhead.scene.Vec3d(Double.NaN,0,0),foot));
    }
    private static void playerAnchor() {
        ShaderMaterialPlayerAnchor.install();
        if(ShaderMaterialPlayerAnchor.activeForRegression()||!ShaderMaterialPlayerAnchor.clear().isEmpty())throw new AssertionError("Inactive anchor acquired player state");
        Object world=new Object(),player=new Object();long owner=Thread.currentThread().threadId();
        var target=new dev.overhead.scene.Vec3d(196.5,76.397185,-10.5);
        var backend=new AnchorBackend(target.add(0,-.25,0));
        var state=new ShaderMaterialPlayerAnchor.State(world,player,owner,target,12,-2);
        state.apply(world,player,owner,backend,false);
        if(!backend.pose.matches(target,12,-2)||state.immediate!=1||state.corrections!=1)throw new AssertionError("Immediate actual/previous pose anchoring failed");
        for(int tick=0;tick<20;tick++) {
            backend.pose=new ShaderMaterialPlayerAnchor.Pose(target.add(0,-.08,0),target.add(0,-.1,0),target.add(0,-.1,0),new dev.overhead.scene.Vec3d(0,-.08,0),13,-2,11,-2);
            state.apply(world,player,owner,backend,true);
            var snapshot=state.snapshot(world,player,owner,backend);
            if(!Boolean.TRUE.equals(snapshot.get("active"))||!Boolean.TRUE.equals(snapshot.get("previousPoseSynchronized"))||!Boolean.TRUE.equals(snapshot.get("velocityZero")))throw new AssertionError("Drift correction or native interpolation synchronization failed");
        }
        if(state.endTicks!=20||state.corrections!=21||backend.writes!=21)throw new AssertionError("Anchor counters drifted");
        state.closed=true;expect(()->state.apply(world,player,owner,backend,true));
        if(backend.writes!=21)throw new AssertionError("Closed anchor mutated player");
        for(int violation=0;violation<3;violation++) {
            var rejected=new ShaderMaterialPlayerAnchor.State(world,player,owner,target,12,-2);var sink=new AnchorBackend(target);int type=violation;
            expect(()->rejected.apply(type==0?new Object():world,type==1?new Object():player,type==2?owner+1:owner,sink,true));
            if(sink.reads!=0||sink.writes!=0||rejected.violations!=1)throw new AssertionError("Foreign world/player/thread touched a backend");
        }
        var drifted=new ShaderMaterialPlayerAnchor.State(world,player,owner,target,12,-2);var sink=new AnchorBackend(target);
        drifted.apply(world,player,owner,sink,false);sink.pose=new ShaderMaterialPlayerAnchor.Pose(target,target,target,new dev.overhead.scene.Vec3d(0,.01,0),12,-2,12,-2);
        expect(()->drifted.snapshot(world,player,owner,sink));if(drifted.violations==0)throw new AssertionError("Between-tick drift acquired valid capture evidence");
        var noWrite=new ShaderMaterialPlayerAnchor.Backend(){public ShaderMaterialPlayerAnchor.Pose read(){return new AnchorBackend(target.add(0,-1,0)).pose;}
            public void write(dev.overhead.scene.Vec3d p,float yaw,float pitch){}};
        var ignored=new ShaderMaterialPlayerAnchor.State(world,player,owner,target,12,-2);expect(()->ignored.apply(world,player,owner,noWrite,true));
        var firstBackend=new AnchorBackend(target);ShaderMaterialPlayerAnchor.startOwned(world,player,owner,target,12,-2,firstBackend);
        var firstHold=ShaderMaterialPlayerAnchor.stateForRegression();firstHold.apply(world,player,owner,firstBackend,true);
        var closed=ShaderMaterialPlayerAnchor.closeOwned(world,player,owner);
        if(ShaderMaterialPlayerAnchor.activeForRegression()||!Boolean.TRUE.equals(closed.get("closed")))throw new AssertionError("Initial hold did not close");
        var secondTarget=target.add(0,0,8);var secondBackend=new AnchorBackend(target);
        ShaderMaterialPlayerAnchor.startOwned(world,player,owner,secondTarget,0,1,secondBackend);
        int oldWrites=firstBackend.writes;expect(()->firstHold.apply(world,player,owner,firstBackend,true));
        if(firstBackend.writes!=oldWrites||!ShaderMaterialPlayerAnchor.stateForRegression().target.equals(secondTarget))throw new AssertionError("Stale hold wrote into restarted state");
        ShaderMaterialPlayerAnchor.closeOwned(world,player,owner);
        var readiness=new ShaderMaterialPlayerAnchor.Readiness();var eye=target.add(0,1.62,0);
        if(readiness.poll(0,5,eye.add(0,.003,0),eye)||readiness.poll(1,6,eye,eye)||readiness.poll(1,6,eye,eye)
                ||readiness.poll(2,6,eye,eye)||!readiness.poll(2,7,eye,eye))throw new AssertionError("Native readiness reused a tick/frame or ignored eye disagreement");
        if(!readiness.report().get("stableDistinctTicks").equals(2))throw new AssertionError("Missing native camera readiness proof");
        var timeout=new ShaderMaterialPlayerAnchor.Readiness();timeout.poll(1,1,eye.add(0,.003,0),eye);
        expect(()->timeout.poll(82,82,eye,eye));
    }
    private static final class AnchorBackend implements ShaderMaterialPlayerAnchor.Backend {
        ShaderMaterialPlayerAnchor.Pose pose;int reads,writes;
        AnchorBackend(dev.overhead.scene.Vec3d at){pose=new ShaderMaterialPlayerAnchor.Pose(at,at,at,new dev.overhead.scene.Vec3d(0,-.1,0),0,0,0,0);}
        public ShaderMaterialPlayerAnchor.Pose read(){reads++;return pose;}
        public void write(dev.overhead.scene.Vec3d target,float yaw,float pitch){writes++;pose=new ShaderMaterialPlayerAnchor.Pose(target,target,target,dev.overhead.scene.Vec3d.ZERO,yaw,pitch,yaw,pitch);}
    }
    private static void cloudOption() {
        for(String original:new String[]{"OFF","FAST","FANCY"}) {
            var value=new java.util.concurrent.atomic.AtomicReference<>(original);int[] writes={0};
            var scope=new ShaderMaterialDiagnosticEvidence.CloudOptionScope(value::get,next->{writes[0]++;value.set(next);});
            if(writes[0]!=0)throw new AssertionError("Cloud setup wrote before entering its scope");
            try{scope.configure();if(!value.get().equals("FANCY"))throw new AssertionError("Cloud FANCY was not configured before evidence");}
            finally{var result=scope.restore();if(!result.get("before").equals(original)||!result.get("restored").equals(original)||!Boolean.TRUE.equals(result.get("restoredFinally")))throw new AssertionError("Cloud cleanup lost original value");}
            scope.restore();if(writes[0]!=2)throw new AssertionError("Cloud cleanup was not idempotent");expect(scope::configure);
        }
        var value=new java.util.concurrent.atomic.AtomicReference<>("OFF");
        var unconfigured=new ShaderMaterialDiagnosticEvidence.CloudOptionScope(value::get,value::set);unconfigured.restore();
        if(!value.get().equals("OFF"))throw new AssertionError("Partial setup cleanup changed original preference");
        var ignored=new ShaderMaterialDiagnosticEvidence.CloudOptionScope(value::get,next->{});expect(ignored::configure);ignored.restore();
        var failedCapture=new ShaderMaterialDiagnosticEvidence.CloudOptionScope(value::get,value::set);
        try {try{failedCapture.configure();throw new IllegalArgumentException("synthetic capture failure");}
            finally{failedCapture.restore();}}
        catch(IllegalArgumentException expected){if(!value.get().equals("OFF"))throw new AssertionError("Capture failure skipped cloud cleanup");}
    }
}
