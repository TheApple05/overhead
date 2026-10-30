package dev.overhead.qa;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** Opt-in passive input receipts. Off mode never resolves production semantic classes. */
public final class NaturalAnimalReceipt {
    public static final String PROPERTY = "overhead.qa.naturalAnimalReceipts";
    public static final String POLICY = "p26-natural-ordered-animal-completed-frame-input-receipts-v1";
    public static final String PRODUCTION_SHA = "dcc4c603b8492ef01a11952b7250490a51f9667a0475c9ab15e506710e9ca5be";
    public static final List<Integer> FRAMES = List.of(10,30,50,70,90,110,130,150,170,190,210,230,250,270,290,310);
    public static final int MAX_ANIMALS = 96, MAX_FACES = 8192, MAX_REPORT_BYTES = 8 * 1024 * 1024;
    private static volatile Active active;
    private NaturalAnimalReceipt() { }
    public static boolean requested() { return Boolean.getBoolean(PROPERTY); }
    /** Only this opt-in report is compact. Scalar and controller raw-file limits remain unchanged. */
    static String compactFinalReport(Map<String,Object> report) { return new com.google.gson.GsonBuilder().create().toJson(report); }
    public static Map<String,Object> prevalidateSelectedAbi() throws ReflectiveOperationException {
        new Wire();
        var builder=Wire.type("dev.overhead.render.SceneGeometry$Builder");
        var context=Wire.type("dev.overhead.render.SceneGeometry$Context");
        require(builder.getDeclaredMethod("quad",Wire.type("dev.overhead.render.AmbientQuad"),double.class,context,byte.class).getReturnType()==void.class,
                "Actual role-aware outer quad ABI differs");
        require(builder.getDeclaredMethod("finish").getReturnType()==Wire.type("dev.overhead.render.SceneGeometry$Packed"),"Actual finish ABI differs");
        return Map.of("outerQuadMethods",1,"finishMethods",1,"maxAnimals",MAX_ANIMALS,"maxFaces",MAX_FACES);
    }
    public static void validateRequestedMode() {
        if (!requested()) return;
        PhotonBodyMinimumEvidence.validateRequestedMode();
        require(PhotonBodyMinimumEvidence.requested()
                && PhotonBodyMinimumEvidence.selected().productionSha().equals(System.getProperty("overhead.qa.expectedEvidenceJarSha256")), "Exact selected receipt mode required");
    }
    static void prepare(Map<String,Object> report) {
        if (!requested()) return;
        validateRequestedMode(); require(active == null, "Duplicate natural receipt observer");
        active = new Active(report);
    }
    public static void published(Object producer) { if (active != null) active.published(producer); }
    public static void frameBegin() { if (active != null) active.frameBegin(); }
    public static void extractionBegin(Object ambient,Object world,Object camera,float partial) { if (active != null) active.extractionBegin(ambient,world,camera,partial); }
    public static void extractionReturned(Object result) { if (active != null) active.extractionReturned(result); }
    public static void extractionFinally(boolean returned) { if (active != null) active.extractionFinally(returned); }
    public static int quadBegin(Object builder) { return active == null ? -1 : active.quadBegin(builder); }
    public static void quadReturned(Object builder,Object quad,byte role,int before) { if (active != null && before >= 0) active.quadReturned(builder,quad,role,before); }
    public static void builderFinished(Object builder,Object packed) { if (active != null) active.builderFinished(builder,packed); }
    public static void prepared(Object prepared) { if (active != null) active.prepared(prepared); }
    public static void emitted(Object packed,int mask,int vertices,String actualProgram,boolean shadow,boolean usable) {
        if (active != null) active.emitted(packed,mask,vertices,actualProgram,shadow,usable);
    }
    public static void worldReturned() { if (active != null) active.worldReturned(); }
    /** Invalidation can originate in a reload prepare worker. Borrowed references are dropped on their owner before use. */
    public static void invalidate() { Active state = active; if (state != null) state.invalidations.incrementAndGet(); }
    public static void capture(String recording,int frame,int tick,double distance,Object client) {
        if (active != null && recording.equals("early-native-underwater") && FRAMES.contains(frame)) active.capture(frame,tick,distance,client);
    }
    static void checkpoint(String name) { if (active != null) active.checkpoint(name); }
    static void worldClosedNormally() { if (active != null) active.closedNormally(); }
    static void clear() { Active state = active; active = null; if (state != null) state.clear(); }
    private static void require(boolean valid,String message) { if (!valid) throw new IllegalStateException(message); }
    static int completeQuad(int before,int after) {
        int delta=after-before;require(before>=0&&before%3==0&&after>=before&&after<=65520&&(delta==0||delta==6),"Unknown complete-quad admission");return delta;
    }
    static int[] sourceOwners(int faces,int[] firsts,int[] counts) {
        require(faces>=0&&faces<=MAX_FACES&&firsts!=null&&counts!=null&&firsts.length==counts.length&&firsts.length<=MAX_ANIMALS,"Invalid source bounds");
        int[] owners=new int[faces];Arrays.fill(owners,-1);int previous=0;
        for(int a=0;a<firsts.length;a++) {int first=firsts[a],count=counts[a];
            require(first>=previous&&count>0&&(long)first+count<=faces,"Incomplete, overlapping or invalid source range");
            Arrays.fill(owners,first,first+count,a);previous=first+count;
        }
        return owners;
    }

    /** Pure capture identity gate; IDs never identify an animal row. */
    static final class Gate {
        final long owner; long epoch, lastFrame; int next; boolean closed;
        Object world,target,device; int width,height;
        Gate(long owner) { this.owner=owner; }
        void bind(long generation,Object world,Object target,Object device,int width,int height,long thread) {
            require(!closed&&thread==owner&&generation>=epoch&&world!=null&&target!=null&&device!=null&&width>0&&height>0,"Unavailable frame identity");
            this.epoch=generation;this.world=world;this.target=target;this.device=device;this.width=width;this.height=height;
        }
        void take(int index,long serial,long generation,Object world,Object target,Object device,int width,int height,long thread) {
            require(!closed&&thread==owner&&next<FRAMES.size()&&index==FRAMES.get(next)&&serial>lastFrame
                    &&generation==epoch&&world==this.world&&target==this.target&&device==this.device&&width==this.width&&height==this.height,
                    "Missing, stale, replaced or ambiguous predetermined receipt");
            next++;lastFrame=serial;
        }
        void invalidate(long epoch) { this.epoch=epoch;world=target=device=null; }
        void close() { closed=true;world=target=device=null; }
    }

    /** These types are reached only after the explicit pin/flag guard. No producer is ticked or queried for terrain. */
    private static final class Active {
        final long owner=Thread.currentThread().threadId();
        final AtomicLong invalidations=new AtomicLong();
        final Gate gate=new Gate(owner);
        final Wire wire;
        final Map<String,Object> ledger=new LinkedHashMap<>();
        final List<Map<String,Object>> samples=new ArrayList<>();
        Publication publication;
        Frame pending,completed;
        boolean recording,insideExtraction,closed;
        long serial,observedInvalidation;
        String unavailable="";
        Active(Map<String,Object> report) {
            try { wire=new Wire(); }
            catch (ReflectiveOperationException error) { throw new IllegalStateException("Natural receipt ABI unavailable",error); }
            var descriptor=PhotonBodyMinimumEvidence.selected();
            ledger.put("schemaVersion",1);ledger.put("policy",descriptor.receiptPolicy());ledger.put("productionJarSha256",descriptor.productionSha());
            ledger.put("status","prepared");ledger.put("predeterminedFrames",FRAMES);ledger.put("samples",samples);
            ledger.put("worldClosedNormally",false);ledger.put("gpuCompletionClaimed",false);ledger.put("performanceAcceptance",false);
            ledger.put("naturalVisibilityAcceptance",false);ledger.put("maxAnimals",MAX_ANIMALS);ledger.put("maxFaces",MAX_FACES);
            ledger.put("maxReportBytes",MAX_REPORT_BYTES);ledger.put("sourcePolicy","ordered-source-ranges-before-image-selection-no-id-collapse");
            ledger.put("imageBinding","latest-completed-main-target-before-original-screenshot-request-no-GPU-fence-claim");
            ledger.put("limits","Geometric/input measurements only; not visible pixels, texture survival, occlusion or fog attribution. Shader depth planes remain unavailable when SHADER_DEFINED.");
            report.put("naturalAnimalReceipts",ledger);
        }
        boolean owner() {
            if (Thread.currentThread().threadId()!=owner) { unavailable="wrong_thread";return false; }
            long epoch=invalidations.get();
            if (epoch!=observedInvalidation) {
                observedInvalidation=epoch;publication=null;pending=null;completed=null;insideExtraction=false;gate.invalidate(epoch);
                unavailable="render_state_invalidated";
            }
            return !closed;
        }
        void bad(String reason) { unavailable=reason;pending=null;insideExtraction=false; }
        void published(Object producer) {
            if (!owner()) return;
            try {
                var ambient=(dev.overhead.render.AmbientSceneSnapshot)wire.ambient.get(producer);
                var environment=(dev.overhead.environment.EnvironmentEffects)wire.environment.get(producer);
                var swarm=environment.ocean();
                Object world=wire.world.get(ambient);
                if (world==null) { publication=null;return; }
                var faces=swarm.snapshot();var animals=swarm.visibleAnimals();
                require(faces.size()<=MAX_FACES&&animals.size()<=MAX_ANIMALS,"Producer bounds exceeded");
                for(int i=0;i<faces.size();i++)require(ambient.rawFaces().get(i)==faces.get(i),"Producer prefix identity differs");
                publication=new Publication(ambient,world,ambient.rawFaces().subList(0,Math.min(MAX_FACES,ambient.rawFaces().size())),
                        animals,swarm.visibleEffects(),faces.size(),(long)wire.swarmTick.get(swarm));
            } catch (ReflectiveOperationException|RuntimeException error) { publication=null;unavailable="missing_or_ambiguous_producer"; }
        }
        void frameBegin() {
            if (!owner()||!recording) return;
            if(completed!=null) {
                var client=net.minecraft.client.Minecraft.getInstance();var window=client.getWindow();
                if(client.level!=completed.publication.world||client.gameRenderer.mainRenderTarget()!=completed.target
                        ||com.mojang.blaze3d.systems.RenderSystem.getDevice()!=completed.device
                        ||window.getWidth()!=completed.camera.width()||window.getHeight()!=completed.camera.height()) {
                    invalidations.incrementAndGet();owner();
                }
            }
            pending=null;insideExtraction=false;serial++;
        }
        void extractionBegin(Object ambient,Object world,Object rawCamera,float partial) {
            if (!owner()||!recording) return;
            if(insideExtraction||pending!=null) {bad("multiple_or_nested_extractions");return;}
            if(publication==null||ambient!=publication.ambient||world!=publication.world) {bad("source_generation_world_mismatch");return;}
            try {
                var camera=(net.minecraft.client.renderer.state.level.CameraRenderState)rawCamera;
                require(camera.initialized&&camera.viewRotationMatrix.isFinite()&&camera.projectionMatrix.isFinite()
                        &&camera.pos!=null&&Float.isFinite(partial),"Uninitialized camera");
                var client=net.minecraft.client.Minecraft.getInstance();var window=client.getWindow();
                var copied=new NaturalAnimalProjection.Camera(camera.pos.x(),camera.pos.y(),camera.pos.z(),camera.viewRotationMatrix.get(new float[16]),
                        camera.projectionMatrix.get(new float[16]),window.getWidth(),window.getHeight(),camera.depthFar,false,NaturalAnimalProjection.ClipDepth.UNKNOWN);
                pending=new Frame(serial,observedInvalidation,publication,copied,partial);insideExtraction=true;unavailable="";
            } catch(RuntimeException error) {bad("camera_or_projection_unavailable");}
        }
        int quadBegin(Object builder) {
            if(!owner()||!recording||!insideExtraction||pending==null)return -1;
            try {return wire.builderSize.getInt(builder);}
            catch(ReflectiveOperationException error){bad("builder_size_unavailable");return -1;}
        }
        void quadReturned(Object builder,Object rawQuad,byte role,int before) {
            if(!owner()||pending==null||!insideExtraction)return;
            try {
                int after=wire.builderSize.getInt(builder),delta=completeQuad(before,after);
                require(++pending.quadCalls<=MAX_FACES,"Quad observation bound exceeded");
                var quad=(dev.overhead.render.AmbientQuad)rawQuad;
                Integer index=pending.publication.index.get(quad);
                if(index==null)return;
                require(index>=0,"Repeated source-face reference is ambiguous");
                int animal=pending.publication.actor[index];
                if(animal<0&&quad.material()!=dev.overhead.render.AmbientQuad.Material.GLOW)return;
                require(role==pending.publication.roles[index],"Source role differs from actual builder role");
                if(delta==6)pending.builders.computeIfAbsent(builder,key->new ArrayList<>()).add(new Span(animal,index,before,role));
            } catch(ReflectiveOperationException|RuntimeException error){bad("quad_admission_identity_unavailable");}
        }
        void builderFinished(Object builder,Object packed) {
            if(!owner()||!recording||!insideExtraction||pending==null)return;
            List<Span> spans=pending.builders.remove(builder);
            if(spans==null)return;
            try {
                int[] colors=(int[])wire.packedColors.get(packed);float[] positions=(float[])wire.packedPositions.get(packed);
                byte[] roles=(byte[])wire.packedRoles.get(packed);
                require(colors.length<=65520&&positions.length==colors.length*3&&roles!=null&&roles.length==colors.length/3,"Packed ABI differs");
                for(Span span:spans)require(span.first>=0&&span.first+6<=colors.length&&roles[span.first/3]==span.role
                        &&roles[span.first/3+1]==span.role,"Actual complete output span differs");
                require(!pending.outputs.containsKey(packed),"Repeated builder finish");
                pending.outputs.put(packed,new Output(positions,colors,List.copyOf(spans)));
            } catch(ReflectiveOperationException|RuntimeException error){bad("finished_output_unavailable");}
        }
        void extractionReturned(Object result) {
            if(!owner()||!recording||!insideExtraction||pending==null)return;
            try {
                pending.geometry=wire.resultGeometry.invoke(result);pending.counters=wire.resultCounters.invoke(result);
                require(pending.builders.isEmpty(),"Unfinished borrowed builder span");
                for(Object packed:pending.outputs.keySet())require(packed==wire.geometrySolid.invoke(pending.geometry)
                        ||packed==wire.geometryTranslucent.invoke(pending.geometry)||packed==wire.geometrySurface.invoke(pending.geometry),"Output belongs to another extraction");
                insideExtraction=false;
            }catch(ReflectiveOperationException|RuntimeException error){bad("extraction_result_unavailable");}
        }
        void extractionFinally(boolean returned) { if(!owner()||!recording)return;if(!returned||insideExtraction)bad("unfinished_extraction"); }
        void prepared(Object prepared) {
            if(!owner()||!recording||pending==null)return;
            try {
                Object geometry=wire.preparedGeometry.invoke(prepared);
                if(geometry!=pending.geometry)return;
                require(pending.stamp==null,"Multiple submission preparations");
                Object frameState=wire.preparedState.invoke(prepared);Object stamp=wire.stateStamp.invoke(frameState);
                require(wire.stampWorld.invoke(stamp)==pending.publication.world,"Prepared world differs");
                pending.stamp=stamp;pending.actualFrame=((Number)wire.stampFrame.invoke(stamp)).longValue();
                pending.target=wire.stampTarget.invoke(stamp);pending.device=wire.stampDevice.invoke(stamp);
                require(((Number)wire.stampWidth.invoke(stamp)).intValue()==pending.camera.width()
                        &&((Number)wire.stampHeight.invoke(stamp)).intValue()==pending.camera.height(),"Prepared viewport differs");
                Object iris=wire.stateIris.invoke(frameState);pending.reverse=(boolean)wire.irisReverse.invoke(iris);
                Object caps=wire.stateCapabilities.invoke(frameState);pending.depthConvention=String.valueOf(wire.capabilitiesDepth.invoke(caps));
            }catch(ReflectiveOperationException|RuntimeException error){bad("prepared_frame_unavailable");}
        }
        void emitted(Object packed,int mask,int vertices,String program,boolean shadow,boolean usable) {
            if(!owner()||!recording||pending==null)return;
            Output output=pending.outputs.get(packed);if(output==null)return;
            try {
                require(pending.stamp!=null&&!shadow&&usable&&vertices>0&&mask>0&&(mask&~7)==0,"Shadow, stale or unprepared callback");
                int expected=0;byte[] roles=(byte[])wire.packedRoles.get(packed);
                for(byte role:roles)if((mask&(1<<role))!=0)expected+=3;
                require(vertices==expected&&(output.forwardedMask&mask)==0,"Missing or duplicated actual output return");
                require((mask&3)==0||program.equals("ENTITIES_TRANSLUCENT"),"BODY/LEGACY program differs");
                require((mask&4)==0||program.equals("EMISSIVE_ENTITIES"),"CORE program differs");
                output.forwardedMask|=mask;output.emitterReturns++;
            }catch(ReflectiveOperationException|RuntimeException error){bad("callback_program_or_return_unavailable");}
        }
        void worldReturned() {
            if(!owner()||!recording)return;
            if(pending==null||insideExtraction||pending.stamp==null||pending.geometry==null) {completed=null;return;}
            for(Output output:pending.outputs.values())for(Span span:output.spans)
                if(span.role!=3&&(output.forwardedMask&(1<<span.role))==0) {bad("missing_completed_callback");completed=null;return;}
            completed=pending;pending=null;
            gate.bind(completed.epoch,completed.publication.world,completed.target,completed.device,completed.camera.width(),completed.camera.height(),owner);
        }
        void capture(int index,int tick,double distance,Object rawClient) {
            if(!owner()||!recording)return;
            var row=new LinkedHashMap<String,Object>();row.put("frame",index);row.put("clientTick",tick);row.put("routeDistanceBlocks",distance);
            row.put("file",String.format(java.util.Locale.ROOT,"early-native-underwater-frames/frame-%06d.png",index));
            try {
                var client=(net.minecraft.client.Minecraft)rawClient;Frame frame=completed;
                require(frame!=null&&unavailable.isEmpty(),"No unambiguous completed frame");
                require(frame.epoch==invalidations.get()&&client.level==frame.publication.world
                        &&client.gameRenderer.mainRenderTarget()==frame.target&&com.mojang.blaze3d.systems.RenderSystem.getDevice()==frame.device,
                        "World, target or graphics epoch changed");
                var window=client.getWindow();gate.take(index,frame.actualFrame,frame.epoch,client.level,client.gameRenderer.mainRenderTarget(),
                        com.mojang.blaze3d.systems.RenderSystem.getDevice(),window.getWidth(),window.getHeight(),Thread.currentThread().threadId());
                row.putAll(frame.reduce());row.put("status","available");
            } catch(RuntimeException|ReflectiveOperationException error) {
                row.put("status","unavailable");row.put("reason",unavailable.isEmpty()?"capture_identity_or_input_unavailable":unavailable);
            }
            require(samples.size()<FRAMES.size(),"Receipt sample bound exceeded");samples.add(Map.copyOf(row));
            ledger.put("status","recording_input_receipts");
        }
        void checkpoint(String name) {
            if(!owner())return;
            if(name.equals("natural-underwater-start")) {
                require(!recording&&samples.isEmpty(),"Repeated natural receipt route");recording=true;completed=pending=null;serial=0;unavailable="";
                ledger.put("status","recording_input_receipts");
            } else if(name.equals("natural-underwater-end")) {
                recording=false;completed=pending=null;publication=null;insideExtraction=false;
                ledger.put("status",samples.size()==FRAMES.size()&&samples.stream().allMatch(row->row.get("status").equals("available"))
                        ?"completed_inputs_only_requires_visual_review":"unavailable_inputs_no_diagnostic_pass");
                ledger.put("retainedFrameReferencesCleared",true);
                require(new com.google.gson.Gson().toJson(ledger).getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=MAX_REPORT_BYTES,
                        "Natural receipt scalar report exceeds its explicit bound");
            }
        }
        void closedNormally() { if(owner()){closed=true;gate.close();clear();ledger.put("worldClosedNormally",true);} }
        void clear() { publication=null;pending=completed=null;insideExtraction=false;recording=false;gate.close();ledger.put("retainedFrameReferencesCleared",true); }
    }

    private static final class Publication {
        final dev.overhead.render.AmbientSceneSnapshot ambient;
        final Object world;
        final List<dev.overhead.render.AmbientQuad> faces;
        final List<dev.overhead.environment.BioluminescentSwarm.VisibleAnimal> animals;
        final String[] effectKinds;
        final long tick;
        final int[] actor;
        final byte[] roles;
        final IdentityHashMap<dev.overhead.render.AmbientQuad,Integer> index=new IdentityHashMap<>();
        Publication(dev.overhead.render.AmbientSceneSnapshot ambient,Object world,List<dev.overhead.render.AmbientQuad> faces,
                    List<dev.overhead.environment.BioluminescentSwarm.VisibleAnimal> animals,
                    List<dev.overhead.environment.BioluminescentSwarm.VisibleEffect> effects,int oceanFaces,long tick) {
            this.ambient=ambient;this.world=world;this.faces=faces;this.animals=animals;this.tick=tick;
            actor=sourceOwners(faces.size(),animals.stream().mapToInt(a->a.firstQuad()).toArray(),animals.stream().mapToInt(a->a.quadCount()).toArray());roles=new byte[faces.size()];
            effectKinds=new String[faces.size()];
            for(var effect:effects) {
                require(effect.firstQuad()>=0&&effect.quadCount()>0&&effect.firstQuad()+effect.quadCount()<=oceanFaces,"Invalid explicit effect source range");
                for(int q=0;q<effect.quadCount();q++) {int index=effect.firstQuad()+q;
                    require(actor[index]<0&&effectKinds[index]==null,"Overlapping explicit effect source range");
                    effectKinds[index]=effect.kind();roles[index]=(byte)effect.shaderRoles().roleAt(q).ordinal();
                }
            }
            for(int i=0;i<faces.size();i++){Integer old=index.put(faces.get(i),i);if(old!=null)index.put(faces.get(i),-2);}
            int previous=0;
            for(int a=0;a<animals.size();a++) {
                var animal=animals.get(a);int first=animal.firstQuad(),count=animal.quadCount();
                require(first>=previous&&count>0&&first+count<=faces.size(),"Overlapping or invalid animal range");previous=first+count;
                boolean detailed=animal.jelly()?count==48:count==28;
                require(count==(detailed?(animal.jelly()?48:28):12),"Unknown actual producer topology");
                var expected=dev.overhead.environment.OceanWildlifeGeometry.shaderRoleLayout(animal.jelly(),detailed,faces.subList(first,first+count));
                require(!expected.isLegacy()&&expected.quadCount()==animal.shaderRoles().quadCount(),"Producer topology/material signature differs");
                for(int q=0;q<count;q++) {
                    var role=animal.shaderRoles().roleAt(q);require(role==expected.roleAt(q),"Producer role signature differs");
                    actor[first+q]=a;roles[first+q]=(byte)role.ordinal();
                }
            }
        }
    }
    private record Span(int animal,int sourceFace,int first,byte role) { }
    private static final class Output {
        final float[] positions;final int[] colors;final List<Span> spans;int forwardedMask,emitterReturns;
        Output(float[] positions,int[] colors,List<Span> spans){this.positions=positions;this.colors=colors;this.spans=spans;}
    }
    private static final class Frame {
        final long serial,epoch;
        final Publication publication;
        final NaturalAnimalProjection.Camera camera;
        final float partial;
        final IdentityHashMap<Object,List<Span>> builders=new IdentityHashMap<>();
        final IdentityHashMap<Object,Output> outputs=new IdentityHashMap<>();
        Object geometry,counters,stamp,target,device;long actualFrame;boolean reverse;String depthConvention="";int quadCalls;
        Frame(long serial,long epoch,Publication publication,NaturalAnimalProjection.Camera camera,float partial) {
            this.serial=serial;this.epoch=epoch;this.publication=publication;this.camera=camera;this.partial=partial;
        }
        Map<String,Object> reduce() throws ReflectiveOperationException {
            var result=new LinkedHashMap<String,Object>();result.put("completedMainFrame",actualFrame);result.put("generation",publication.ambient.generation());
            result.put("simulationTick",publication.tick);result.put("graphicsEpoch",epoch);result.put("partialTicks",partial);
            result.put("camera",Map.of("x",camera.x(),"y",camera.y(),"z",camera.z(),"width",camera.width(),"height",camera.height(),
                    "depthFar",camera.depthFar(),"depthConvention",depthConvention,"reverseDepth",reverse));
            result.put("cameraSha256",hashCamera(camera,false));result.put("projectionSha256",hashCamera(camera,true));
            result.put("sourceSha256",hashFaces(publication.faces));result.put("sourceAnimalCount",publication.animals.size());
            result.put("sourceFaceCount",publication.faces.size());result.put("actualOuterQuadCalls",quadCalls);
            result.put("sourcePublicationIdentityMatched",true);result.put("worldIdentityMatched",true);result.put("mainTargetIdentityMatched",true);
            result.put("extractionCounters",scalarRecord(counters));
            var rows=new ArrayList<Map<String,Object>>();
            var actualCamera=new NaturalAnimalProjection.Camera(camera.x(),camera.y(),camera.z(),camera.viewRotation(),camera.projection(),
                    camera.width(),camera.height(),camera.depthFar(),reverse,NaturalAnimalProjection.ClipDepth.UNKNOWN);
            for(int a=0;a<publication.animals.size();a++) {
                var animal=publication.animals.get(a);var row=new LinkedHashMap<String,Object>();
                row.put("ordinal",a);row.put("id",Long.toString(animal.id()));row.put("kind",animal.jelly()?"jelly":"fish");
                row.put("lod",animal.quadCount()==12?"reduced":"detailed");row.put("firstSourceQuad",animal.firstQuad());row.put("sourceQuads",animal.quadCount());
                row.put("center",Map.of("x",animal.center().x(),"y",animal.center().y(),"z",animal.center().z()));row.put("producerRadius",animal.radius());
                double dx=animal.center().x()-camera.x(),dy=animal.center().y()-camera.y(),dz=animal.center().z()-camera.z();
                row.put("producerCenterDistance",Math.sqrt(dx*dx+dy*dy+dz*dz));
                Vertices bodySource=new Vertices(),anatomySource=new Vertices(),bodyOutput=new Vertices(),anatomyOutput=new Vertices();
                int[] sourceRoles=new int[4],outputRoles=new int[4],forwardedRoles=new int[4];int accepted=0;
                for(int q=animal.firstQuad();q<animal.firstQuad()+animal.quadCount();q++) {
                    var face=publication.faces.get(q);int role=publication.roles[q];sourceRoles[role]+=6;
                    if(role==1)bodySource.source(face,actualCamera);
                    if(face.material()!=dev.overhead.render.AmbientQuad.Material.GLOW)anatomySource.source(face,actualCamera);
                }
                for(Output output:outputs.values())for(Span span:output.spans)if(span.animal==a) {
                    accepted++;outputRoles[span.role]+=6;
                    if((output.forwardedMask&(1<<span.role))!=0)forwardedRoles[span.role]+=6;
                    if(span.role==1)bodyOutput.output(output,span.first);
                    if(publication.faces.get(span.sourceFace).material()!=dev.overhead.render.AmbientQuad.Material.GLOW)anatomyOutput.output(output,span.first);
                }
                row.put("actualAcceptedQuads",accepted);row.put("sourceMinusOutputQuads",animal.quadCount()-accepted);
                row.put("sourceRoleVertices",roleCounts(sourceRoles));row.put("actualOutputRoleVertices",roleCounts(outputRoles));
                row.put("actualForwardedRoleVertices",roleCounts(forwardedRoles));
                row.put("sourceBodyCurrentEndpoint",bodySource.summary(actualCamera));row.put("sourceNonGlowAnatomyCurrentEndpoint",anatomySource.summary(actualCamera));
                row.put("actualOutputBody",bodyOutput.summary(actualCamera));row.put("actualOutputNonGlowAnatomy",anatomyOutput.summary(actualCamera));
                row.put("sourcePoseSha256",hashFaces(publication.faces.subList(animal.firstQuad(),animal.firstQuad()+animal.quadCount())));
                row.put("actualOutputBodySha256",bodyOutput.hash());row.put("actualOutputAnatomySha256",anatomyOutput.hash());
                row.put("outputAbsenceReason","unattributed_when_not_observed; source-minus-output is not a known cull cause");rows.add(Map.copyOf(row));
            }
            result.put("animals",List.copyOf(rows));result.put("sourceProjectionPolicy","current-tick endpoint vertices with rendered camera; actual output positions include production interpolation");
            var glow=new ArrayList<Map<String,Object>>();
            for(Output output:outputs.values())for(Span span:output.spans)if(span.animal<0) {
                var vertices=new Vertices();vertices.output(output,span.first);var summary=vertices.summary(actualCamera);
                @SuppressWarnings("unchecked") var bounds=(Map<String,Object>)summary.get("clippedPixelBounds");
                boolean rankKnown=Boolean.TRUE.equals(bounds.get("available"));
                double score=rankKnown?Math.max(((Number)bounds.get("widthPixels")).doubleValue(),((Number)bounds.get("heightPixels")).doubleValue()):0;
                var row=new LinkedHashMap<String,Object>();row.put("sourceOrdinal",span.sourceFace);row.put("material","GLOW");row.put("sourceRole",span.role);
                String kind=publication.effectKinds[span.sourceFace];row.put("producerKindAvailable",kind!=null);row.put("producerKind",kind==null?"unknown":kind);
                row.put("actualForwarded",(output.forwardedMask&(1<<span.role))!=0);row.put("rankingSpanPixels",score);row.put("rankingSpanAvailable",rankKnown);
                row.put("actualOutput",summary);row.put("actualOutputSha256",vertices.hash());glow.add(Map.copyOf(row));
            }
            glow.sort(java.util.Comparator.<Map<String,Object>>comparingDouble(row->((Number)row.get("rankingSpanPixels")).doubleValue()).reversed()
                    .thenComparingInt(row->((Number)row.get("sourceOrdinal")).intValue()));
            result.put("largestNonAnimalGlow",List.copyOf(glow.subList(0,Math.min(8,glow.size()))));
            result.put("admittedNonAnimalGlowFaces",glow.size());
            result.put("forwardedNonAnimalGlowFaces",glow.stream().filter(row->Boolean.TRUE.equals(row.get("actualForwarded"))).count());
            result.put("nonAnimalGlowRankingPolicy","top-eight-actual-admitted-non-animal-GLOW-source-faces-by-viewport-clipped-positive-W-span-source-ordinal-ties; shader depth/occlusion unknown");
            result.put("anatomyPolicy","Non-GLOW materials, including CORE-tagged physical jelly tentacles; BODY measured separately");
            result.put("outputStage","Actual extraction output before ownership masks; per-role completed forwarded counts recorded separately");
            result.put("shaderNearFarClipAvailable",false);result.put("shaderNearFarClipReason","actual PreparedFrame depth convention is SHADER_DEFINED; no clip-control guess");
            return Map.copyOf(result);
        }
    }
    private static final class Vertices {
        final List<Float> positions=new ArrayList<>();final List<Integer> colors=new ArrayList<>();
        void source(dev.overhead.render.AmbientQuad q,NaturalAnimalProjection.Camera camera) {
            var points=List.of(q.a(),q.b(),q.c(),q.d());int[] c={q.argb(),q.colorB(),q.colorC(),q.colorD()};
            for(int corner:new int[]{0,1,2,0,2,3}){var p=points.get(corner);positions.add((float)(p.x()-camera.x()));positions.add((float)(p.y()-camera.y()));positions.add((float)(p.z()-camera.z()));colors.add(c[corner]);}
        }
        void output(Output output,int first) {for(int i=first;i<first+6;i++){positions.add(output.positions[i*3]);positions.add(output.positions[i*3+1]);positions.add(output.positions[i*3+2]);colors.add(output.colors[i]);}}
        float[] positions(){float[] result=new float[positions.size()];for(int i=0;i<result.length;i++)result[i]=positions.get(i);return result;}
        int[] colors(){return colors.stream().mapToInt(Integer::intValue).toArray();}
        Map<String,Object> summary(NaturalAnimalProjection.Camera camera){return NaturalAnimalProjection.summarize(positions(),colors(),0,colors.size(),camera);}
        String hash(){return hashBytes(out->{for(float p:positions)out.writeInt(Float.floatToRawIntBits(p));for(int c:colors)out.writeInt(c);});}
    }
    private static Map<String,Integer> roleCounts(int[] counts){return Map.of("LEGACY",counts[0],"LIT_BODY",counts[1],"ORGANISM_CORE",counts[2],"SOFT_HALO",counts[3]);}
    private static Map<String,Object> scalarRecord(Object record)throws ReflectiveOperationException {
        var values=new LinkedHashMap<String,Object>();require(record!=null&&record.getClass().isRecord(),"Missing extraction counters");
        for(var component:record.getClass().getRecordComponents()){var method=component.getAccessor();method.setAccessible(true);Object value=method.invoke(record);
            require(value instanceof Number||value instanceof Boolean,"Non-scalar extraction counter");values.put(component.getName(),value);}
        return Map.copyOf(values);
    }
    private interface WriteHash {void write(java.io.DataOutputStream out)throws java.io.IOException;}
    private static String hashBytes(WriteHash write){try{var bytes=new java.io.ByteArrayOutputStream();var out=new java.io.DataOutputStream(bytes);write.write(out);
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
    }catch(java.io.IOException|java.security.GeneralSecurityException error){throw new IllegalStateException(error);}}
    private static String hashCamera(NaturalAnimalProjection.Camera camera,boolean projection){return hashBytes(out->{if(!projection){out.writeDouble(camera.x());out.writeDouble(camera.y());out.writeDouble(camera.z());out.writeInt(camera.width());out.writeInt(camera.height());out.writeDouble(camera.depthFar());}
        for(float value:projection?camera.projection():camera.viewRotation())out.writeInt(Float.floatToRawIntBits(value));});}
    private static String hashFaces(List<dev.overhead.render.AmbientQuad> faces){return hashBytes(out->{out.writeInt(faces.size());for(var q:faces){
        out.writeUTF(q.material().name());out.writeInt(q.frame());out.writeInt(q.argb());out.writeInt(q.colorB());out.writeInt(q.colorC());out.writeInt(q.colorD());
        out.writeBoolean(q.emissive());out.writeBoolean(q.afterTerrain());var rect=q.uvRect();out.writeBoolean(rect!=null);
        if(rect!=null){out.writeFloat(rect.u0());out.writeFloat(rect.v0());out.writeFloat(rect.u1());out.writeFloat(rect.v1());}
        for(var point:List.of(q.a(),q.b(),q.c(),q.d())){out.writeDouble(point.x());out.writeDouble(point.y());out.writeDouble(point.z());}
        var previous=q.previous();out.writeBoolean(previous!=null);if(previous!=null)for(var point:List.of(previous.a(),previous.b(),previous.c(),previous.d())){out.writeDouble(point.x());out.writeDouble(point.y());out.writeDouble(point.z());}
    }});}
    private static final class Wire {
        final Field ambient,environment,world,swarmTick,builderSize,packedPositions,packedColors,packedRoles;
        final Method resultGeometry,resultCounters,geometrySolid,geometryTranslucent,geometrySurface,preparedGeometry,preparedState,stateStamp,stateIris,stateCapabilities,
                stampWorld,stampFrame,stampTarget,stampDevice,stampWidth,stampHeight,irisReverse,capabilitiesDepth;
        Wire()throws ReflectiveOperationException {
            var client=type("dev.overhead.OverheadClient");var snapshot=type("dev.overhead.render.AmbientSceneSnapshot");var swarm=type("dev.overhead.environment.BioluminescentSwarm");
            var builder=type("dev.overhead.render.SceneGeometry$Builder");var packed=type("dev.overhead.render.SceneGeometry$Packed");
            ambient=field(client,"ambientSnapshot",snapshot);environment=field(client,"environment",type("dev.overhead.environment.EnvironmentEffects"));world=field(snapshot,"worldIdentity",Object.class);
            swarmTick=field(swarm,"ticks",long.class);builderSize=field(builder,"size",int.class);packedPositions=field(packed,"positions",float[].class);
            packedColors=field(packed,"colors",int[].class);packedRoles=field(packed,"shaderRoles",byte[].class);
            var result=type("dev.overhead.render.SceneGeometry$SnapshotExtraction");var geometry=type("dev.overhead.render.SceneGeometry");
            resultGeometry=method(result,"geometry");resultCounters=method(result,"counters");geometrySolid=method(geometry,"solid");geometryTranslucent=method(geometry,"translucent");geometrySurface=method(geometry,"surface");
            var prepared=type("dev.overhead.render.OverheadRenderer$PreparedFrame");var state=type("dev.overhead.render.OverheadRenderer$FrameState");var stamp=type("dev.overhead.render.RenderFrameStamp");
            preparedGeometry=method(prepared,"geometry");preparedState=method(prepared,"state");stateStamp=method(state,"stamp");stateIris=method(state,"iris");stateCapabilities=method(state,"capabilities");
            stampWorld=method(stamp,"world");stampFrame=method(stamp,"frame");stampTarget=method(stamp,"target");stampDevice=method(stamp,"device");stampWidth=method(stamp,"width");stampHeight=method(stamp,"height");
            irisReverse=method(type("dev.overhead.render.IrisCompat$State"),"reverseZ");capabilitiesDepth=method(type("dev.overhead.render.RenderCapabilities"),"depthConvention");
        }
        static Class<?> type(String name)throws ClassNotFoundException{return Class.forName(name,false,NaturalAnimalReceipt.class.getClassLoader());}
        static Field field(Class<?> type,String name,Class<?> expected)throws ReflectiveOperationException{Field value=type.getDeclaredField(name);require(value.getType()==expected,"Unknown exact receipt field ABI");value.setAccessible(true);return value;}
        static Method method(Class<?> type,String name)throws ReflectiveOperationException{Method value=type.getDeclaredMethod(name);value.setAccessible(true);return value;}
    }
}
