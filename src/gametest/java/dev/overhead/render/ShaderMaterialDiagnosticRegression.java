package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Pure emitter/gate proof on the selected semantic production archive, without Iris or a GPU. */
public final class ShaderMaterialDiagnosticRegression {
    public static void main(String[] args) throws Exception {
        SceneGeometry.Packed source=source(false);Recorder all=new Recorder();source.emitIrisEntity(all);
        var reference=new Recorder();var full=new ShaderMaterialDiagnosticRenderer.Gate(reference,source,
                ShaderMaterialDiagnosticRenderer.Route.ENTITY,ShaderMaterialDiagnosticRenderer.Route.ENTITY,true);
        source.emitIrisEntity(full);full.finish();require(all.vertices.equals(reference.vertices),"Reference changed original complete emitter stream");
        ChainConsumer directChain=new ChainConsumer(),gatedChain=new ChainConsumer();source.emitIrisEntity(directChain);
        var fluentGate=new ShaderMaterialDiagnosticRenderer.Gate(gatedChain,source,
                ShaderMaterialDiagnosticRenderer.Route.ENTITY,ShaderMaterialDiagnosticRenderer.Route.ENTITY,true);
        source.emitIrisEntity(fluentGate);fluentGate.finish();
        require(directChain.record.vertices.equals(gatedChain.record.vertices),"Accepted fluent vertex/attribute sinks were not preserved");
        for(var core:ShaderMaterialDiagnosticRenderer.Route.values())for(boolean halo:new boolean[]{false,true}) {
            int[] combined=new int[4];
            var ledger=new ShaderMaterialDiagnosticRenderer.FrameDraw(1,1,core,halo,false,ShaderMaterialDiagnosticRenderer.roleCounts(source));
            for(var actual:ShaderMaterialDiagnosticRenderer.Route.values()) {
                Recorder target=new Recorder();var gate=new ShaderMaterialDiagnosticRenderer.Gate(target,source,core,actual,halo);
                if(actual==ShaderMaterialDiagnosticRenderer.Route.PARTICLE)source.emitIrisParticle(gate);else source.emitIrisEntity(gate);
                gate.finish();require(target.vertices.size()%3==0,"Gate split a triangle");
                if(!target.vertices.isEmpty())ledger.complete(actual,gate.forwarded);
                for(int i=0;i<4;i++)combined[i]+=gate.forwarded[i];
                for(int i=0;i<target.vertices.size();i+=3) {
                    for(int corner=0;corner<3;corner++) {
                        var vertex=target.vertices.get(i+corner);float x=Float.intBitsToFloat(vertex.get(0));
                        int sourceIndex=(int)x;require(sourceIndex>=0 && sourceIndex<12 && sourceIndex%3==corner,"Noncontiguous original triangle forwarded");
                        require(vertex.get(3)==0xff010000+sourceIndex && vertex.get(4)==Float.floatToRawIntBits(sourceIndex/16f),"Color/UV changed");
                        require(vertex.get(6)==0 && vertex.get(7)==240,"Original shader light changed");
                        if(actual!=ShaderMaterialDiagnosticRenderer.Route.PARTICLE)
                            require(vertex.subList(8,11).equals(all.vertices.get(sourceIndex).subList(8,11)),"Original entity normal changed");
                    }
                }
            }
            require(Arrays.equals(combined,new int[]{0,3,6,halo?3:0}),"Whole-role partition lost/duplicated vertices");
            require(ledger.evidence!=null && ledger.evidence.get("completedForwardedVertices").equals(Arrays.stream(combined).sum()),"Completed frame ledger lost the actual forwarded stream");
            try{ledger.evidence.put("gpuCompletionClaimed",true);throw new AssertionError("Mutable completed ledger");}catch(UnsupportedOperationException expected) { }
            expect(()->ledger.complete(ShaderMaterialDiagnosticRenderer.Route.ENTITY,new int[]{0,3,0,halo?3:0}));
        }
        var partial=new ShaderMaterialDiagnosticRenderer.FrameDraw(2,1,ShaderMaterialDiagnosticRenderer.Route.PARTICLE,true,false,ShaderMaterialDiagnosticRenderer.roleCounts(source));
        partial.complete(ShaderMaterialDiagnosticRenderer.Route.ENTITY,new int[]{0,3,0,3});
        require(partial.evidence==null,"Missing CORE callback produced completed evidence");
        expect(()->partial.complete(ShaderMaterialDiagnosticRenderer.Route.EMISSIVE,new int[]{0,0,6,0}));
        var wrongThread=new java.util.concurrent.atomic.AtomicBoolean();
        Thread thread=new Thread(()->{try{partial.complete(ShaderMaterialDiagnosticRenderer.Route.PARTICLE,new int[]{0,0,6,0});}
            catch(IllegalStateException expected){wrongThread.set(true);}});thread.start();thread.join();
        require(wrongThread.get() && partial.evidence==null,"Wrong-thread callback acquired completed evidence");
        partial.complete(ShaderMaterialDiagnosticRenderer.Route.PARTICLE,new int[]{0,0,6,0});require(partial.evidence!=null,"Complete positive callbacks were not retained");
        Recorder target=new Recorder();var incomplete=new ShaderMaterialDiagnosticRenderer.Gate(target,source,
                ShaderMaterialDiagnosticRenderer.Route.ENTITY,ShaderMaterialDiagnosticRenderer.Route.ENTITY,false);
        expect(incomplete::finish);
        require(incomplete.addVertex(0,0,0)==incomplete && incomplete.setColor(1)==incomplete
                && incomplete.setUv(0,0)==incomplete && incomplete.setUv1(0,0)==incomplete
                && incomplete.setUv2(0,0)==incomplete && incomplete.setUv3(0,0)==incomplete
                && incomplete.setNormal(0,1,0)==incomplete && incomplete.setLineWidth(1)==incomplete,"Fluent consumer escaped gate");
        var alternate=source(true);
        require(ShaderMaterialDiagnosticRenderer.payloadHash(source).equals(ShaderMaterialDiagnosticRenderer.payloadHash(alternate)),"Raw payload identity mixed semantic metadata");
        require(!ShaderMaterialDiagnosticRenderer.roleHash(source).equals(ShaderMaterialDiagnosticRenderer.roleHash(alternate)),"Role identity ignored topology assignments");
        sourceAndExtractionEvidence();
        System.out.println("ShaderMaterialDiagnosticRegression passed; complete reference, six partitions, attributes, bounds and separate identities");
    }
    private static void sourceAndExtractionEvidence() throws Exception {
        var a=new dev.overhead.scene.Vec3d(195,78,-2);var b=a.add(1,0,0);var c=a.add(1,0,1);var d=a.add(0,0,1);
        var face=new AmbientQuad(a,b,c,d,0xffabcdef,true,false,AmbientQuad.Material.FISH);
        var roles=ShaderMaterialRoles.uniform(1,ShaderMaterialRoles.Role.LIT_BODY);
        var ranges=List.of(new AmbientSceneSnapshot.Range(0,1,true,roles));
        var before=dev.overhead.qa.ShaderMaterialDiagnosticFixture.rawSourceIdentity(List.of(face),ranges);
        require(before.equals(dev.overhead.qa.ShaderMaterialDiagnosticFixture.rawSourceIdentity(List.of(face),ranges)),"Stable original source identity changed");
        var moved=new AmbientQuad(a.add(.125,0,0),b,c,d,0xffabcdef,true,false,AmbientQuad.Material.FISH);
        var poseChanged=dev.overhead.qa.ShaderMaterialDiagnosticFixture.rawSourceIdentity(List.of(moved),ranges);
        require(!before.get("sourcePoseSha256").equals(poseChanged.get("sourcePoseSha256"))&&before.get("sourceRoleSha256").equals(poseChanged.get("sourceRoleSha256")),"World-space pose identity ignored position or mixed roles");
        var roleChanged=dev.overhead.qa.ShaderMaterialDiagnosticFixture.rawSourceIdentity(List.of(face),List.of(new AmbientSceneSnapshot.Range(0,1,true,ShaderMaterialRoles.uniform(1,ShaderMaterialRoles.Role.ORGANISM_CORE))));
        require(before.get("sourcePoseSha256").equals(roleChanged.get("sourcePoseSha256"))&&!before.get("sourceRoleSha256").equals(roleChanged.get("sourceRoleSha256")),"Original role identity ignored role assignments or mixed camera-independent pose");
        var previous=dev.overhead.qa.ShaderMaterialDiagnosticFixture.rawSourceIdentity(List.of(face.withPrevious(moved)),ranges);
        require(!before.get("sourcePoseSha256").equals(previous.get("sourcePoseSha256")),"Previous original pose was omitted");
        var transparent=new AmbientQuad(a,b,c,d,0,true,false,AmbientQuad.Material.FISH);
        var invalid=new AmbientQuad(new dev.overhead.scene.Vec3d(Double.NaN,78,-2),b,c,d,0xffabcdef,true,false,AmbientQuad.Material.FISH);
        var snapshot=AmbientSceneSnapshot.compose(1,new Object(),List.of(AmbientSceneSnapshot.Batch.raw(List.of(transparent,invalid))),AmbientSceneSnapshot.PublicationWork.NONE);
        var counters=new AmbientSceneSnapshot.FrameCounters(1,2,2,1,1,0,0,0,0,1,4,false);
        var diagnostics=ShaderMaterialDiagnosticRenderer.extractionEvidence(snapshot,new SceneGeometry.Packed(new float[0],new int[0]),counters);
        require(diagnostics.get("expectedVertices").equals(12)&&diagnostics.get("actualVertices").equals(0)
                &&diagnostics.get("sourceZeroAlphaQuads").equals(1)&&diagnostics.get("sourceNonfiniteQuads").equals(1),"Extraction loss facts were dropped");
        require(((java.util.Map<?,?>)diagnostics.get("snapshotCounters")).get("groupsRejected").equals(1),"Extraction rejection counters were lost");
    }
    private static SceneGeometry.Packed source(boolean reverse) {
        float[] positions=new float[36],uv=new float[24];int[] colors=new int[12];byte[] light=new byte[4];Arrays.fill(light,(byte)0xf0);
        for(int i=0;i<12;i++){positions[i*3]=i;positions[i*3+1]=i%3;positions[i*3+2]=(i%3)*(i%3);colors[i]=0xff010000+i;uv[i*2]=i/16f;uv[i*2+1]=i/32f;}
        byte[] roles={1,2,2,3};if(reverse)roles=new byte[]{3,2,2,1};
        return new SceneGeometry.Packed(positions,colors,uv,light,roles);
    }
    private static void expect(Runnable action){try{action.run();throw new AssertionError("Expected strict gate rejection");}catch(IllegalStateException expected){}}
    private static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static final class Recorder implements VertexConsumer {
        final List<List<Integer>> vertices=new ArrayList<>();ArrayList<Integer> current;
        @Override public VertexConsumer addVertex(float x,float y,float z){current=new ArrayList<>(List.of(Float.floatToRawIntBits(x),Float.floatToRawIntBits(y),Float.floatToRawIntBits(z),0,0,0,0,0,0,0,0));vertices.add(current);return this;}
        @Override public VertexConsumer setColor(int value){current.set(3,value);return this;}
        @Override public VertexConsumer setColor(int r,int g,int b,int a){return setColor(a<<24|r<<16|g<<8|b);}
        @Override public VertexConsumer setUv(float u,float v){current.set(4,Float.floatToRawIntBits(u));current.set(5,Float.floatToRawIntBits(v));return this;}
        @Override public VertexConsumer setUv1(int u,int v){return this;}
        @Override public VertexConsumer setUv2(int u,int v){current.set(6,u);current.set(7,v);return this;}
        @Override public VertexConsumer setUv3(float u,float v){return this;}
        @Override public VertexConsumer setNormal(float x,float y,float z){current.set(8,Float.floatToRawIntBits(x));current.set(9,Float.floatToRawIntBits(y));current.set(10,Float.floatToRawIntBits(z));return this;}
        @Override public VertexConsumer setLineWidth(float width){return this;}
    }
    /** Every accepted addVertex and attribute returns another valid consumer instance. */
    private static final class ChainConsumer implements VertexConsumer {
        final Recorder record;final boolean root;
        ChainConsumer(){this(new Recorder(),true);}ChainConsumer(Recorder record,boolean root){this.record=record;this.root=root;}
        private VertexConsumer next(){return new ChainConsumer(record,false);}
        private void attribute(){require(!root,"Attribute written to original target instead of returned sink");}
        @Override public VertexConsumer addVertex(float x,float y,float z){require(root,"Vertex should start from original target");record.addVertex(x,y,z);return next();}
        @Override public VertexConsumer setColor(int color){attribute();record.setColor(color);return next();}
        @Override public VertexConsumer setColor(int r,int g,int b,int a){attribute();record.setColor(r,g,b,a);return next();}
        @Override public VertexConsumer setUv(float u,float v){attribute();record.setUv(u,v);return next();}
        @Override public VertexConsumer setUv1(int u,int v){attribute();record.setUv1(u,v);return next();}
        @Override public VertexConsumer setUv2(int u,int v){attribute();record.setUv2(u,v);return next();}
        @Override public VertexConsumer setUv3(float u,float v){attribute();record.setUv3(u,v);return next();}
        @Override public VertexConsumer setNormal(float x,float y,float z){attribute();record.setNormal(x,y,z);return next();}
        @Override public VertexConsumer setLineWidth(float width){attribute();record.setLineWidth(width);return next();}
    }
}
