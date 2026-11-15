package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import dev.overhead.environment.BioluminescentSwarm;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.BodyLightDiagnosticRenderer;
import dev.overhead.render.ShaderMaterialDiagnosticRenderer;
import dev.overhead.render.ShaderMaterialRoles;
import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Same source snapshot, two predeclared actual wet views, three BODY-only light inputs each. */
public final class BodyLightDiagnosticFixture {
    private BodyLightDiagnosticFixture(){ }
    public static void run(ClientGameTestContext context,Path output)throws Exception {
        BodyLightDiagnosticEvidence.validateRequestedMode();Files.createDirectories(output);
        var report=new LinkedHashMap<String,Object>();var frames=new ArrayList<Map<String,Object>>();var stations=new ArrayList<Map<String,Object>>();
        report.put("frames",frames);report.put("stations",stations);
        boolean hud=context.computeOnClient(client->client.gui.hud.isHidden());
        var clouds=context.computeOnClient(client->new ShaderMaterialDiagnosticEvidence.CloudOptionScope(
                ()->client.options.cloudStatus().get().name(),value->client.options.cloudStatus().set(CloudStatus.valueOf(value))));
        BioluminescentSwarm[] swarm=new BioluminescentSwarm[1];
        try{
            context.runOnClient(client->{try{clouds.configure();BodyLightDiagnosticEvidence.prepare(report);if(!client.gui.hud.isHidden())client.gui.hud.toggle();}
                catch(Exception error){throw new IllegalStateException(error);}});
            report.put("pipelineAssignments",BodyLightDiagnosticRenderer.assignments());
            try(TestSingleplayerContext world=context.worldBuilder().adjustSettings(creation->{
                creation.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);creation.setSeed("683015");
                creation.getNormalPresetList().stream().filter(p->p.preset().is(WorldPresets.FLAT)).findFirst().ifPresent(creation::setWorldType);
            }).create()){
                var prepared=BioluminescentVisualFixture.prepareMaterialAnimals(context,world);swarm[0]=prepared.swarm();
                var source=context.computeOnClient(client->ShaderMaterialDiagnosticFixture.selectSource(swarm[0],true));
                var selection=new LinkedHashMap<String,Object>(source.selection());selection.put("prepTickCount",prepared.prepTickCount());
                selection.put("prepPolicy",ShaderMaterialDiagnosticEvidence.PREPARATION_POLICY);report.put("sourceSelection",Map.copyOf(selection));
                Map<String,Object> worldIdentity=ShaderMaterialDiagnosticFixture.rawSourceIdentity(source.faces(),source.ranges());
                report.put("worldSourceIdentity",worldIdentity);
                var initial=holdInitial(context);report.put("initialFraming",initial);
                var initialPose=(Map<?,?>)initial.get("settled");Vec3d initialEye=point((Map<?,?>)initialPose.get("eye"));
                Vec3d initialFoot=point((Map<?,?>)initialPose.get("player"));
                Map<String,Object> previous=null;
                for(int distance:BodyLightDiagnosticEvidence.DISTANCES){
                    var station=frame(context,world,source.center(),initialEye,initialFoot,distance);stations.add(station);
                    var camera=(Map<?,?>)station.get("actual");
                    context.runOnClient(client->{BioluminescentVisualFixture.validateMaterialSource(client,source.faces());
                        BodyLightDiagnosticRenderer.bindCamera(source.snapshot(),client.level,(String)camera.get("cameraSha256"),(String)camera.get("projectionSha256"));});
                    context.waitFor(client->BodyLightDiagnosticRenderer.ready(),160);
                    Map<String,Object> sameCamera=null;
                    for(int input:BodyLightDiagnosticEvidence.blockFloors()){
                        context.runOnClient(client->BodyLightDiagnosticRenderer.select(input));
                        context.waitFor(client->BodyLightDiagnosticRenderer.submitted(),80);context.waitTicks(24);
                        Map<String,Object> validation=context.computeOnClient(client->BioluminescentVisualFixture.validateMaterialSource(client,source.faces()));
                        String name=BodyLightDiagnosticEvidence.name(distance,input);
                        Path image=context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withDestinationDir(output).withSize(1920,1080).withDeltaTicks(0));
                        var row=new LinkedHashMap<String,Object>();row.put("name",name);row.put("distance",distance);row.put("bodyLightVariant",BodyLightDiagnosticEvidence.variant(input));
                        row.put("bodyBlockFloor",input);row.put("bodySkyPolicy","preserve-original");
                        row.put("bodyRoute","ENTITIES_TRANSLUCENT");row.put("coreRoute","EMISSIVE_ENTITIES");row.put("haloVisible",false);
                        row.put("screenshot",image.toString());row.put("sourceValidation",validation);row.putAll(worldIdentity);
                        context.runOnClient(client->{try{row.putAll(BodyLightDiagnosticRenderer.capture());row.putAll(BodyLightDiagnosticEvidence.boundary(client));
                            row.put("actualCamera",ShaderMaterialDiagnosticRenderer.cameraEvidence());row.put("playerAnchor",ShaderMaterialPlayerAnchor.snapshot(client));
                            row.put("animalMetrics",animalMetrics(client,source));}catch(Exception error){throw new IllegalStateException(error);}});
                        require(worldIdentity.equals(ShaderMaterialDiagnosticFixture.rawSourceIdentity(source.faces(),source.ranges())),"Original world geometry/roles mutated after bind");
                        if(sameCamera!=null)verifySameCamera(sameCamera,row);if(previous!=null)verifyClock(previous,row);
                        sameCamera=Map.copyOf(row);previous=sameCamera;frames.add(sameCamera);
                    }
                    context.runOnClient(client->BodyLightDiagnosticRenderer.closeCamera());
                }
                context.runOnClient(client->report.put("playerAnchor",ShaderMaterialPlayerAnchor.close(client)));
                world.getServer().runCommand("tick unfreeze");
            }
            report.put("worldClosedNormally",true);report.put("status","captures_completed_requires_visual_review");
        }catch(Exception|AssertionError error){report.put("status","failed");report.put("failureClass",error.getClass().getName());throw error;}
        finally{
            try{context.runOnClient(client->{try{report.put("lastRendererDiagnostics",BodyLightDiagnosticRenderer.diagnostics());BodyLightDiagnosticRenderer.closeCamera();if(!report.containsKey("playerAnchor"))report.put("playerAnchor",ShaderMaterialPlayerAnchor.clear());
                if(swarm[0]!=null)swarm[0].clear();BodyLightDiagnosticEvidence.clear();if(client.gui.hud.isHidden()!=hud)client.gui.hud.toggle();}
                finally{report.put("cloudOptionSetup",clouds.restore());}});}
            finally{Files.writeString(output.resolve("body-light-diagnostic-report.json"),new GsonBuilder().setPrettyPrinting().create().toJson(report));}
        }
    }
    private static Map<String,Object> holdInitial(ClientGameTestContext context)throws Exception {
        var result=new LinkedHashMap<String,Object>();
        Map<String,Object> raw=context.computeOnClient(client->{try{return ShaderMaterialDiagnosticRenderer.cameraEvidence();}catch(Exception error){throw new IllegalStateException(error);}});
        result.put("rawPreHold",raw);Vec3d foot=point((Map<?,?>)raw.get("player"));
        context.runOnClient(client->ShaderMaterialPlayerAnchor.start(client,foot,client.player.getYRot(),client.player.getXRot()));
        var readiness=new ShaderMaterialPlayerAnchor.Readiness();waitForEye(context,readiness);
        result.put("readiness",readiness.report());
        Map<String,Object> settled=context.computeOnClient(client->{try{return ShaderMaterialDiagnosticRenderer.cameraEvidence();}catch(Exception error){throw new IllegalStateException(error);}});
        require(point((Map<?,?>)settled.get("player")).equals(foot)
                &&Math.abs(point((Map<?,?>)settled.get("eye")).y()-point((Map<?,?>)raw.get("eye")).y())<=1e-6,"Initial hold changed original foot/eye height");
        result.put("settled",settled);
        // Keep this actual hold active until the next hold replaces it immediately before the server TP.
        return Map.copyOf(result);
    }
    private static void waitForEye(ClientGameTestContext context,ShaderMaterialPlayerAnchor.Readiness readiness){
        context.waitFor(client->{try{var anchor=ShaderMaterialPlayerAnchor.snapshot(client);var camera=ShaderMaterialDiagnosticRenderer.cameraEvidence();
            return readiness.poll(((Number)anchor.get("endClientTicks")).longValue(),((Number)camera.get("renderFrame")).longValue(),
                    point((Map<?,?>)camera.get("camera")),point((Map<?,?>)camera.get("eye")));}catch(Exception error){throw new IllegalStateException(error);}},80);
    }
    private static Map<String,Object> frame(ClientGameTestContext context,TestSingleplayerContext world,Vec3d center,Vec3d originalEye,Vec3d originalFoot,int distance)throws Exception {
        Vec3d target=framingPosition(center,originalEye,originalFoot,distance),eye=new Vec3d(target.x(),originalEye.y(),target.z());
        context.runOnClient(client->{validateCamera(client,eye);validateCamera(client,target);});
        double dx=center.x()-eye.x(),dy=center.y()-eye.y(),dz=center.z()-eye.z();
        float yaw=(float)Math.toDegrees(Math.atan2(-dx,dz)),pitch=(float)-Math.toDegrees(Math.atan2(dy,Math.hypot(dx,dz)));
        var row=new LinkedHashMap<String,Object>();row.put("policy",BodyLightDiagnosticEvidence.FRAMING_POLICY);row.put("distance",distance);
        row.put("schoolCenter",position(center));row.put("plannedFoot",position(target));
        context.runOnClient(client->{row.put("previousClosedAnchor",ShaderMaterialPlayerAnchor.close(client));ShaderMaterialPlayerAnchor.start(client,target,yaw,pitch);});
        world.getServer().runCommand("tp @p "+target.x()+" "+target.y()+" "+target.z()+" "+yaw+" "+pitch);
        world.getServer().runCommand("tick step 6");context.waitTicks(12);
        var readiness=new ShaderMaterialPlayerAnchor.Readiness();waitForEye(context,readiness);context.waitTicks(40);row.put("readiness",readiness.report());
        var actual=context.computeOnClient(client->{try{var value=ShaderMaterialDiagnosticRenderer.cameraEvidence();
            validateCamera(client,point((Map<?,?>)value.get("camera")));validateCamera(client,point((Map<?,?>)value.get("eye")));return value;
        }catch(Exception error){throw new IllegalStateException(error);}});row.put("actual",actual);
        for(String key:List.of("player","eye","camera")){
            Vec3d p=point((Map<?,?>)actual.get(key));require(Math.abs(p.x()-target.x())<=1e-4&&Math.abs(p.z()-target.z())<=1e-4,"Actual framing horizontal position differs");
            require(Math.abs(p.y()-(key.equals("player")?originalFoot.y():originalEye.y()))<=(key.equals("camera")?1e-4:1e-6),"Actual framing height changed");
        }
        require(Math.abs(Math.hypot(point((Map<?,?>)actual.get("camera")).x()-center.x(),point((Map<?,?>)actual.get("camera")).z()-center.z())-distance)<=1e-4,"Actual distance differs");
        row.put("cameraLoadedSourceWater",true);row.put("insideKnownPool",true);row.put("nativeCameraUnmodified",true);return Map.copyOf(row);
    }
    static Vec3d framingPosition(Vec3d center,Vec3d initialEye,Vec3d initialFoot,int distance){
        require(BodyLightDiagnosticEvidence.DISTANCES.contains(distance)&&center.isFinite()&&initialEye.isFinite()&&initialFoot.isFinite(),"Unknown predeclared framing input");
        double dx=initialEye.x()-center.x(),dz=initialEye.z()-center.z(),length=Math.hypot(dx,dz);require(length>1e-6,"Unknown original viewing direction");
        return new Vec3d(center.x()+dx/length*distance,initialFoot.y(),center.z()+dz/length*distance);
    }
    private static void validateCamera(Minecraft client,Vec3d p){require(p.isFinite()&&p.x()>=180&&p.x()<212&&p.z()>=-16&&p.z()<16&&p.y()>=75&&p.y()<80,"Predeclared camera outside known pool");
        BioluminescentVisualFixture.requireSourceWater(client,BlockPos.containing(p.x(),p.y(),p.z()),"Body-light camera");}
    static void verifySameCamera(Map<String,Object> before,Map<String,Object> after){
        for(String key:List.of("relativePackedSha256","packedRoleSha256","cameraSha256","projectionSha256","sourcePoseSha256","sourceRoleSha256",
                "controlsSha256","sourceVertexCounts","ownership","sourceValidation","animalMetrics"))require(before.get(key).equals(after.get(key)),"Fixed source/camera/control drift: "+key);
        for(String role:List.of("bodyAttributes","coreAttributes")){
            var old=(Map<?,?>)((Map<?,?>)before.get("submission")).get(role);var next=(Map<?,?>)((Map<?,?>)after.get("submission")).get(role);
            for(String key:List.of("vertices","sourceLightDistribution","sourceAlphaDistribution"))require(old.get(key).equals(next.get(key)),"Original emitted attribute distribution drifted");
            var oldHashes=(Map<?,?>)old.get("attributeSha256");var nextHashes=(Map<?,?>)next.get("attributeSha256");
            for(String key:oldHashes.keySet().stream().map(String::valueOf).toList())if(!role.equals("bodyAttributes")||!key.equals("lightSha256"))
                require(oldHashes.get(key).equals(nextHashes.get(key)),"Non-diagnostic emitted attribute changed: "+role+"/"+key);
        }
    }
    static void verifyClock(Map<String,Object> before,Map<String,Object> after){require(((Number)((Map<?,?>)after.get("shaderClock")).get("frameTimeCounter")).doubleValue()
            >((Number)((Map<?,?>)before.get("shaderClock")).get("frameTimeCounter")).doubleValue(),"Live Photon clock froze/reset");}
    private static List<Map<String,Object>> animalMetrics(Minecraft client,ShaderMaterialDiagnosticFixture.Source source){
        var result=new ArrayList<Map<String,Object>>();Vec3 eye=client.player.getEyePosition(),forward=client.player.getViewVector(1);
        var window=client.getWindow();int ordinal=0;
        for(var range:source.ranges()){
            double minX=Double.POSITIVE_INFINITY,minY=minX,maxX=Double.NEGATIVE_INFINITY,maxY=maxX,minDistance=minX,maxDistance=0;
            int vertices=0,minAlpha=255,maxAlpha=0;var alpha=new java.util.TreeMap<String,Integer>();
            for(int q=0;q<range.quadCount();q++)if(range.shaderRoles().roleAt(q)==ShaderMaterialRoles.Role.LIT_BODY){
                AmbientQuad face=source.faces().get(range.firstQuad()+q);int[] colors={face.argb(),face.colorB(),face.colorC(),face.colorD()};int corner=0;
                for(Vec3d p:List.of(face.a(),face.b(),face.c(),face.d())){
                    Vec3 point=new Vec3(p.x(),p.y(),p.z());require(point.subtract(eye).dot(forward)>.05,"Original BODY vertex lies behind diagnostic camera");
                    Vec3 projected=client.gameRenderer.projectPointToScreen(point);require(Double.isFinite(projected.x)&&Double.isFinite(projected.y),"Nonfinite BODY projection");
                    minX=Math.min(minX,projected.x);maxX=Math.max(maxX,projected.x);minY=Math.min(minY,projected.y);maxY=Math.max(maxY,projected.y);
                    double d=point.distanceTo(eye);minDistance=Math.min(minDistance,d);maxDistance=Math.max(maxDistance,d);
                    int a=colors[corner++]>>>24;minAlpha=Math.min(minAlpha,a);maxAlpha=Math.max(maxAlpha,a);alpha.merge(Integer.toString(a),1,Integer::sum);vertices++;
                }
            }
            require(vertices>0&&minX>=-1&&maxX<=1&&minY>=-1&&maxY<=1,"Complete original BODY bounding projection is clipped");
            var row=new LinkedHashMap<String,Object>();row.put("rangeOrdinal",ordinal++);row.put("firstQuad",range.firstQuad());row.put("quadCount",range.quadCount());
            row.put("bodySourceCorners",vertices);row.put("bodyProjectedWidthPixels",(maxX-minX)*window.getWidth()/2);row.put("bodyProjectedHeightPixels",(maxY-minY)*window.getHeight()/2);
            row.put("bodyNdcBounds",List.of(minX,minY,maxX,maxY));row.put("minBodyDistance",minDistance);row.put("maxBodyDistance",maxDistance);
            row.put("bodyMinSourceAlpha",minAlpha);row.put("bodyMaxSourceAlpha",maxAlpha);row.put("bodySourceAlphaDistribution",Map.copyOf(alpha));result.add(Map.copyOf(row));
        }
        require(result.size()==source.ranges().size()&&result.size()<=24,"Projected animal range inventory differs");return List.copyOf(result);
    }
    private static Vec3d point(Map<?,?> v){return new Vec3d(((Number)v.get("x")).doubleValue(),((Number)v.get("y")).doubleValue(),((Number)v.get("z")).doubleValue());}
    private static Map<String,Double> position(Vec3d p){return Map.of("x",p.x(),"y",p.y(),"z",p.z());}
    private static void require(boolean condition,String message){BodyLightDiagnosticEvidence.require(condition,message);}
}
