package dev.overhead.qa;

import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;

/** Dedicated constructed QA only. The native camera is never read or written by this anchor. */
public final class ShaderMaterialPlayerAnchor {
    public static final String POLICY="actual-local-player-end-client-tick-anchor-v1";
    private static boolean registered;
    private static State active;
    private static Backend backend;
    private static Map<String,Object> retained=Map.of();
    private ShaderMaterialPlayerAnchor() { }

    public static void install() {
        if(!ShaderMaterialDiagnosticEvidence.requested()&&!BodyLightDiagnosticEvidence.requested())return;
        require(!registered,"Anchor callback registered twice");registered=true;
        ClientTickEvents.END_CLIENT_TICK.register(client->{
            State state=active;if(state==null||state.failure!=null)return;
            try{state.apply(client.level,client.player,Thread.currentThread().threadId(),backend,true);}
            catch(RuntimeException error){if(state.failure==null){state.violations++;state.failure=error;}}
        });
    }
    static void start(Minecraft client,Vec3d target,float yaw,float pitch) {
        require((ShaderMaterialDiagnosticEvidence.requested()||BodyLightDiagnosticEvidence.requested())&&registered&&active==null,"Invalid anchor start");
        require(client.level!=null&&client.player!=null,"Missing anchor world/player");
        startOwned(client.level,client.player,Thread.currentThread().threadId(),target,yaw,pitch,new PlayerBackend(client.player));
    }
    static void startOwned(Object world,Object player,long owner,Vec3d target,float yaw,float pitch,Backend sink){
        require(active==null,"Previous player hold is still active");backend=sink;retained=Map.of();
        active=new State(world,player,owner,target,yaw,pitch);active.apply(world,player,owner,backend,false);
    }
    static Map<String,Object> snapshot(Minecraft client) {
        require(active!=null,"Missing active player anchor");
        return active.snapshot(client.level,client.player,Thread.currentThread().threadId(),backend);
    }
    static Map<String,Object> close(Minecraft client) {
        return closeOwned(client.level,client.player,Thread.currentThread().threadId());
    }
    static Map<String,Object> closeOwned(Object world,Object player,long owner){
        require(active!=null,"Missing player anchor close");active.snapshot(world,player,owner,backend);
        return clear();
    }
    static Map<String,Object> clear() {
        State previous=active;active=null;backend=null;
        if(previous!=null){previous.closed=true;retained=previous.report();}
        return retained;
    }
    static boolean activeForRegression(){return active!=null;}
    static State stateForRegression(){return active;}
    static final class Readiness {
        static final String POLICY="two-distinct-client-tick-and-native-frame-eye-agreement-before-framing-v1";
        int polls;long firstTick=-1,lastTick=-1,lastFrame=-1;double maxDelta;final List<Map<String,Object>> matches=new ArrayList<>();
        boolean poll(long tick,long frame,Vec3d camera,Vec3d eye){
            require(++polls<=160&&tick>=0&&frame>0&&camera!=null&&eye!=null&&camera.isFinite()&&eye.isFinite(),"Invalid/bounded initial native-camera readiness");
            if(firstTick<0)firstTick=tick;require(tick-firstTick<=80,"Initial camera did not settle within80 client ticks");
            double distance=camera.distanceTo(eye);maxDelta=Math.max(maxDelta,distance);
            if(tick==0)return false;
            if(distance>1e-4){matches.clear();lastTick=tick;lastFrame=frame;return false;}
            if(tick<=lastTick||frame<=lastFrame)return matches.size()>=2;
            lastTick=tick;lastFrame=frame;matches.add(Map.of("clientTick",tick,"renderFrame",frame,"camera",vector(camera),"eye",vector(eye)));
            return matches.size()>=2;
        }
        Map<String,Object> report(){require(matches.size()==2,"Initial camera lacks two distinct stable native observations");
            return Map.of("policy",POLICY,"tickLimit",80,"polls",polls,"stableDistinctTicks",2,"observations",List.copyOf(matches),"maxCameraEyeDelta",maxDelta);}
    }
    interface Backend { Pose read();void write(Vec3d target,float yaw,float pitch); }
    record Pose(Vec3d position,Vec3d previousPosition,Vec3d tickPreviousPosition,Vec3d velocity,
                float yaw,float pitch,float previousYaw,float previousPitch) {
        boolean finite(){return position!=null&&previousPosition!=null&&tickPreviousPosition!=null&&velocity!=null
                &&position.isFinite()&&previousPosition.isFinite()&&tickPreviousPosition.isFinite()&&velocity.isFinite()
                &&Float.isFinite(yaw)&&Float.isFinite(pitch)&&Float.isFinite(previousYaw)&&Float.isFinite(previousPitch);}
        boolean matches(Vec3d target,float y,float p){return finite()&&position.equals(target)&&previousPosition.equals(target)&&tickPreviousPosition.equals(target)
                &&velocity.x()==0&&velocity.y()==0&&velocity.z()==0&&yaw==y&&pitch==p&&previousYaw==y&&previousPitch==p;}
        Map<String,Object> map(){return Map.of("position",vector(position),"previousPosition",vector(previousPosition),"tickPreviousPosition",vector(tickPreviousPosition),
                "velocity",vector(velocity),"yaw",yaw,"pitch",pitch,"previousYaw",previousYaw,"previousPitch",previousPitch);}
    }
    static final class State {
        final Object world,player;final long owner;final Vec3d target;final float yaw,pitch;
        int endTicks,immediate,corrections,violations;boolean closed;
        Pose before,after;double maxPositionCorrection,maxVelocity;RuntimeException failure;
        State(Object world,Object player,long owner,Vec3d target,float yaw,float pitch){
            require(world!=null&&player!=null&&owner>0&&target!=null&&target.isFinite()&&Float.isFinite(yaw)&&Float.isFinite(pitch),"Unknown anchor owner/pose");
            this.world=world;this.player=player;this.owner=owner;this.target=target;this.yaw=yaw;this.pitch=pitch;
        }
        void ownership(Object currentWorld,Object currentPlayer,long thread){
            if(failure!=null)throw failure;
            if(closed||currentWorld!=world||currentPlayer!=player||thread!=owner)fail("Wrong or closed anchor world/player/thread");
        }
        void fail(String message){if(failure!=null)throw failure;violations++;failure=new IllegalStateException("Shader player anchor: "+message+"; actual="+(after==null?"unobserved":after.map()));throw failure;}
        void apply(Object currentWorld,Object currentPlayer,long thread,Backend sink,boolean tickEnd){
            ownership(currentWorld,currentPlayer,thread);
            if(endTicks+immediate>=10_000)fail("Anchor lifetime bound exceeded");
            before=sink.read();if(!before.finite())fail("Nonfinite actual player pose");
            if(!before.matches(target,yaw,pitch))corrections++;
            maxPositionCorrection=Math.max(maxPositionCorrection,before.position.distanceTo(target));
            maxVelocity=Math.max(maxVelocity,Math.sqrt(before.velocity.lengthSquared()));
            // Synchronize the actual entity and all native interpolation inputs, never CameraRenderState.
            sink.write(target,yaw,pitch);after=sink.read();
            if(!after.matches(target,yaw,pitch))fail("Actual player/velocity/previous pose did not accept anchoring");
            if(tickEnd)endTicks++;else immediate++;
        }
        Map<String,Object> snapshot(Object currentWorld,Object currentPlayer,long thread,Backend sink){
            ownership(currentWorld,currentPlayer,thread);after=sink.read();
            if(!after.matches(target,yaw,pitch))fail("Actual player drifted between END_CLIENT_TICK and capture");
            return report();
        }
        Map<String,Object> report(){
            var value=new LinkedHashMap<String,Object>();value.put("policy",POLICY);value.put("active",!closed);value.put("closed",closed);
            value.put("target",vector(target));value.put("yaw",yaw);value.put("pitch",pitch);value.put("endClientTicks",endTicks);value.put("immediateApplications",immediate);
            value.put("poseCorrections",corrections);value.put("worldOwnershipVerified",violations==0);value.put("playerOwnershipVerified",violations==0);value.put("ownerThreadVerified",violations==0);
            value.put("violations",violations);value.put("previousPoseSynchronized",after!=null&&after.matches(target,yaw,pitch));
            value.put("velocityZero",after!=null&&after.velocity.lengthSquared()==0);value.put("nativeCameraUnmodified",true);
            value.put("lastBefore",before==null?Map.of():before.map());value.put("lastAfter",after==null?Map.of():after.map());
            value.put("maxPositionCorrection",maxPositionCorrection);value.put("maxVelocity",maxVelocity);
            if(failure!=null)value.put("failureReason",failure.toString());return Map.copyOf(value);
        }
    }
    private static final class PlayerBackend implements Backend {
        final LocalPlayer player;PlayerBackend(LocalPlayer player){this.player=player;}
        @Override public Pose read(){return new Pose(copy(player.position()),copy(player.oldPosition()),new Vec3d(player.xo,player.yo,player.zo),copy(player.getDeltaMovement()),
                player.getYRot(),player.getXRot(),player.yRotO,player.xRotO);}
        @Override public void write(Vec3d target,float yaw,float pitch){player.setPos(target.x(),target.y(),target.z());player.setYRot(yaw);player.setXRot(pitch);
            player.setDeltaMovement(Vec3.ZERO);player.setOldPosAndRot();}
    }
    private static Vec3d copy(Vec3 value){return new Vec3d(value.x,value.y,value.z);}
    private static Map<String,Double> vector(Vec3d value){return Map.of("x",value.x(),"y",value.y(),"z",value.z());}
    private static void require(boolean condition,String message){if(!condition)throw new IllegalStateException("Shader player anchor: "+message);}
}
