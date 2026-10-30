package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static dev.overhead.render.ShaderMaterialRoles.Role.*;
import static org.junit.jupiter.api.Assertions.*;

class ShaderMaterialRolesTest {
    private static final Object WORLD=new Object();
    private static final ShaderMaterialRoles.Layout BODY=ShaderMaterialRoles.uniform(1,LIT_BODY);
    private static final ShaderMaterialRoles.Layout CORE=ShaderMaterialRoles.uniform(1,ORGANISM_CORE);
    private static final ShaderMaterialRoles.Layout HALO=ShaderMaterialRoles.uniform(1,SOFT_HALO);

    @Test void immutableBoundedLayoutsRequireCompleteOrderedSpansAndUnknownCountsStayLegacy() {
        var spans=new ShaderMaterialRoles.Span[]{new ShaderMaterialRoles.Span(0,1,LIT_BODY),new ShaderMaterialRoles.Span(1,2,ORGANISM_CORE)};
        var layout=ShaderMaterialRoles.layout(3,spans);
        spans[0]=new ShaderMaterialRoles.Span(0,3,SOFT_HALO);
        assertEquals(LIT_BODY,layout.roleAt(0)); assertEquals(ORGANISM_CORE,layout.roleAt(2));
        assertEquals(LEGACY,layout.roleAt(-1)); assertEquals(LEGACY,layout.roleAt(3));
        assertSame(layout,layout.forQuadCount(3));
        assertSame(ShaderMaterialRoles.Layout.LEGACY,layout.forQuadCount(2));
        assertSame(ShaderMaterialRoles.Layout.LEGACY,ShaderMaterialRoles.orLegacy(null,3));
        assertThrows(IllegalArgumentException.class,()->ShaderMaterialRoles.layout(0));
        assertThrows(IllegalArgumentException.class,()->ShaderMaterialRoles.uniform(8193,LIT_BODY));
        assertThrows(IllegalArgumentException.class,()->ShaderMaterialRoles.layout(3,new ShaderMaterialRoles.Span(0,2,LIT_BODY)));
        assertThrows(IllegalArgumentException.class,()->ShaderMaterialRoles.layout(3,new ShaderMaterialRoles.Span(1,3,LIT_BODY)));
        assertThrows(IllegalArgumentException.class,()->ShaderMaterialRoles.layout(3,new ShaderMaterialRoles.Span(0,2,LIT_BODY),new ShaderMaterialRoles.Span(1,1,SOFT_HALO)));
        assertThrows(IllegalArgumentException.class,()->ShaderMaterialRoles.layout(3,new ShaderMaterialRoles.Span(0,3,null)));
    }

    @Test void rolesFollowBatchOffsetsSurfacePhasesSortAndInterpolationWithoutChangingAnyEmitter() {
        var faces=List.of(quad(-4,0xff112233,false).withPrevious(quad(-5,0xff112233,false)),
                quad(-40,0xff445566,false),quad(-10,0xff778899,false),quad(-6,0xffaabbcc,true));
        var batch=AmbientSceneSnapshot.Batch.boundedPrefix(faces,4,List.of(
                new AmbientSceneSnapshot.Range(0,1,true,CORE),new AmbientSceneSnapshot.Range(1,1,false,HALO),
                new AmbientSceneSnapshot.Range(2,1,true,BODY),new AmbientSceneSnapshot.Range(3,1,false,HALO)));
        var snapshot=snapshot(AmbientSceneSnapshot.Batch.raw(List.of(quad(-20,0xffabcdef,false))),batch);
        var ordinary=extract(SceneSnapshot.empty(0),snapshot,false,false,WORLD);
        var tagged=extract(SceneSnapshot.empty(0),snapshot,true,false,WORLD);
        equivalent(ordinary.geometry(),tagged.geometry()); assertEquals(ordinary.counters(),tagged.counters());
        for(var packed:List.of(ordinary.geometry().solid(),ordinary.geometry().translucent(),ordinary.geometry().surface())) {
            assertFalse(packed.hasShaderRoles(),"Ordinary extraction must not allocate per-triangle role buffers");
            assertEquals(packed.vertexCount(),packed.vertexCountForRole(LEGACY));
        }
        var packed=tagged.geometry().translucent();
        assertEquals(List.of(SOFT_HALO,SOFT_HALO,LEGACY,LEGACY,LIT_BODY,LIT_BODY,ORGANISM_CORE,ORGANISM_CORE),roles(packed));
        assertEquals(6,packed.vertexCountForRole(ORGANISM_CORE)); assertEquals(6,packed.vertexCountForRole(SOFT_HALO));
        assertEquals(List.of(SOFT_HALO,SOFT_HALO),roles(tagged.geometry().surface()));
        assertSame(CORE,batch.groups().getFirst().shaderRoles(),"Tick publications share immutable layouts");
    }

    @Test void generatedFirstTiesCannotInheritTheFollowingAmbientRole() {
        Vec3d a=new Vec3d(0,0,-20),b=new Vec3d(0,0,-10);
        var trail=new SceneSnapshot.Trail(3,List.of(new SceneSnapshot.Segment(a,a,0,.8f,.2f),new SceneSnapshot.Segment(b,b,0,.8f,.2f)));
        var scene=new SceneSnapshot(0,List.of(),List.of(trail),List.of(),List.of(),List.of(),List.of(),List.of());
        var face=new AmbientQuad(a,b,b,a,0xffabcdef,true);
        var layout=ShaderMaterialRoles.layout(2,new ShaderMaterialRoles.Span(0,1,ORGANISM_CORE),new ShaderMaterialRoles.Span(1,1,SOFT_HALO));
        var snapshot=snapshot(AmbientSceneSnapshot.Batch.boundedPrefix(List.of(face,face),2,List.of(new AmbientSceneSnapshot.Range(0,2,false,layout))));
        var tagged=extract(scene,snapshot,true,false,WORLD).geometry();
        equivalent(extract(scene,snapshot,false,false,WORLD).geometry(),tagged);
        assertEquals(30,tagged.translucent().vertexCount());
        assertEquals(List.of(LEGACY,LEGACY,LEGACY,LEGACY,LEGACY,LEGACY,ORGANISM_CORE,ORGANISM_CORE,SOFT_HALO,SOFT_HALO),roles(tagged.translucent()));
    }

    @Test void rejectedGroupsAndTransparentFacesCannotShiftLaterFaceRoles() {
        var faces=List.of(quad(20,0xff112233,false),quad(-20,0x00112233,false),quad(-30,0xff445566,false),quad(-8,0xff778899,false));
        var snapshot=snapshot(AmbientSceneSnapshot.Batch.boundedPrefix(faces,faces.size(),List.of(
                new AmbientSceneSnapshot.Range(0,1,true,BODY),new AmbientSceneSnapshot.Range(1,1,false,HALO),
                new AmbientSceneSnapshot.Range(2,1,true,CORE),new AmbientSceneSnapshot.Range(3,1,false,HALO))));
        var tagged=extract(SceneSnapshot.empty(0),snapshot,true,true,WORLD);
        var ordinary=extract(SceneSnapshot.empty(0),snapshot,false,true,WORLD);
        equivalent(ordinary.geometry(),tagged.geometry()); assertEquals(ordinary.counters(),tagged.counters());
        assertEquals(1,tagged.counters().groupsRejected());
        assertEquals(List.of(ORGANISM_CORE,ORGANISM_CORE,SOFT_HALO,SOFT_HALO),roles(tagged.geometry().translucent()));
    }

    @Test void unknownRoleTopologyAndMalformedBoundsMetadataKeepTheirLegacyGeometry() {
        var wrongCount=ShaderMaterialRoles.uniform(2,SOFT_HALO);
        var face=quad(-10,0xff112233,false);
        var validShape=AmbientSceneSnapshot.Batch.boundedPrefix(List.of(face),1,List.of(new AmbientSceneSnapshot.Range(0,1,true,wrongCount)));
        assertSame(ShaderMaterialRoles.Layout.LEGACY,validShape.groups().getFirst().shaderRoles());
        var malformed=AmbientSceneSnapshot.Batch.boundedPrefix(List.of(face),1,List.of(new AmbientSceneSnapshot.Range(0,2,true,wrongCount)));
        assertTrue(malformed.invalidMetadata());
        for(var batch:List.of(validShape,malformed)) {
            var snap=snapshot(batch);
            var tagged=extract(SceneSnapshot.empty(0),snap,true,false,WORLD);
            equivalent(extract(SceneSnapshot.empty(0),snap,false,false,WORLD).geometry(),tagged.geometry());
            assertEquals(6,tagged.geometry().translucent().vertexCount());
            assertFalse(tagged.geometry().translucent().hasShaderRoles());
        }
        assertSame(ShaderMaterialRoles.Layout.LEGACY,new AmbientSceneSnapshot.Range(0,1,true).shaderRoles());
        assertSame(ShaderMaterialRoles.Layout.LEGACY,new AmbientSceneSnapshot.MeshGroup(0,1,true,null).shaderRoles());
    }

    @Test void sourceCapStillRejectsTheEntireAnimalBeforeRetainingAnyOfItsRoles() {
        var source=Collections.nCopies(8191+28,quad(-10,0xff112233,false));
        var layout=ShaderMaterialRoles.uniform(28,ORGANISM_CORE);
        var snap=snapshot(AmbientSceneSnapshot.Batch.boundedPrefix(source,source.size(),List.of(new AmbientSceneSnapshot.Range(8191,28,true,layout))));
        var tagged=extract(SceneSnapshot.empty(0),snap,true,false,WORLD);
        assertEquals(1,tagged.counters().animalsRejectedBySourceCap());
        assertEquals(8191*6,tagged.geometry().translucent().vertexCount());
        assertFalse(tagged.geometry().translucent().hasShaderRoles());
        assertEquals(0,tagged.geometry().translucent().vertexCountForRole(ORGANISM_CORE));
        assertEquals(extract(SceneSnapshot.empty(0),snap,false,false,WORLD).counters(),tagged.counters());
    }

    @Test void retainedRolesAndArraysSurviveLaterExtractionsAndWorldChanges() {
        var source=new ArrayList<>(List.of(quad(-10,0xff112233,false)));
        var snap=snapshot(AmbientSceneSnapshot.Batch.boundedPrefix(source,1,List.of(new AmbientSceneSnapshot.Range(0,1,true,CORE))));
        var retained=extract(SceneSnapshot.empty(0),snap,true,false,WORLD).geometry();
        var before=record(retained.translucent(),3); source.clear();
        var next=snapshot(AmbientSceneSnapshot.Batch.boundedPrefix(Collections.nCopies(43,quad(-5,0xffabcdef,false)),43,
                List.of(new AmbientSceneSnapshot.Range(0,43,false,ShaderMaterialRoles.uniform(43,SOFT_HALO)))));
        extract(SceneSnapshot.empty(0),next,true,false,WORLD);
        assertEquals(before,record(retained.translucent(),3)); assertEquals(List.of(ORGANISM_CORE,ORGANISM_CORE),roles(retained.translucent()));
        var stale=extract(SceneSnapshot.empty(0),snap,true,false,new Object());
        assertTrue(stale.counters().staleWorld()); assertEquals(0,stale.geometry().translucent().vertexCount());
        assertFalse(stale.geometry().translucent().hasShaderRoles());
    }

    @Test void packedRoleMetadataRejectsUnknownCodesAndOutOfRangeTriangleAccess() {
        assertThrows(IllegalArgumentException.class,()->new SceneGeometry.Packed(new float[9],new int[3],new float[6],null,new byte[0]));
        assertThrows(IllegalArgumentException.class,()->new SceneGeometry.Packed(new float[9],new int[3],new float[6],null,new byte[]{99}));
        var legacy=new SceneGeometry.Packed(new float[9],new int[3],new float[6],null);
        assertFalse(legacy.hasShaderRoles()); assertEquals(LEGACY,legacy.roleAtTriangle(0));
        assertThrows(IndexOutOfBoundsException.class,()->legacy.roleAtTriangle(-1));
        assertThrows(IndexOutOfBoundsException.class,()->legacy.roleAtTriangle(1));
    }

    private static AmbientSceneSnapshot snapshot(AmbientSceneSnapshot.Batch... batches) {
        return AmbientSceneSnapshot.compose(1,WORLD,List.of(batches),AmbientSceneSnapshot.PublicationWork.NONE);
    }
    private static SceneGeometry.SnapshotExtraction extract(SceneSnapshot scene,AmbientSceneSnapshot snapshot,boolean retain,boolean frustum,Object world) {
        return retain ? SceneGeometry.extractSnapshotWithShaderRolesWithinRange(scene,snapshot,world,camera(frustum),.375f,0,RenderRangePolicy.UNRESTRICTED)
                : SceneGeometry.extractSnapshotWithinRange(scene,snapshot,world,camera(frustum),.375f,0,RenderRangePolicy.UNRESTRICTED);
    }
    private static CameraRenderState camera(boolean frustum) {
        var camera=new CameraRenderState(); camera.initialized=true; camera.pos=Vec3.ZERO; camera.depthFar=1000;
        camera.cullFrustum=frustum ? new Frustum(new Matrix4f(),new Matrix4f().perspective((float)Math.PI/2,1,.05f,1024)) : null;
        if(frustum)camera.cullFrustum.prepare(0,0,0); return camera;
    }
    private static AmbientQuad quad(double z,int color,boolean surface) {
        return new AmbientQuad(new Vec3d(-.5,-.5,z),new Vec3d(.5,-.5,z),new Vec3d(.5,.5,z),new Vec3d(-.5,.5,z),color,true,surface,AmbientQuad.Material.GLOW);
    }
    private static List<ShaderMaterialRoles.Role> roles(SceneGeometry.Packed packed) {
        var result=new ArrayList<ShaderMaterialRoles.Role>();
        for(int i=0;i<packed.vertexCount()/3;i++)result.add(packed.roleAtTriangle(i));
        return result;
    }
    private static void equivalent(SceneGeometry a,SceneGeometry b) {
        var first=List.of(a.solid(),a.translucent(),a.surface());var second=List.of(b.solid(),b.translucent(),b.surface());
        for(int phase=0;phase<3;phase++)for(int route=0;route<4;route++)assertEquals(record(first.get(phase),route),record(second.get(phase),route));
    }
    private static List<String> record(SceneGeometry.Packed packed,int route) {
        var out=new Recorder();
        switch(route) {case 0->packed.emit(out);case 1->packed.emitLod(out,new Matrix4f().perspective(1.2f,1.7f,.05f,4096,true));case 2->packed.emitIrisParticle(out);default->packed.emitIrisEntity(out);}
        return out.values;
    }
    private static final class Recorder implements VertexConsumer {
        final List<String> values=new ArrayList<>();
        private VertexConsumer add(String name,float... args) {var text=new StringBuilder(name);for(float v:args)text.append(':').append(Float.floatToRawIntBits(v));values.add(text.toString());return this;}
        @Override public VertexConsumer addVertex(float x,float y,float z){return add("v",x,y,z);}
        @Override public VertexConsumer setColor(int argb){values.add("c:"+argb);return this;}
        @Override public VertexConsumer setColor(int r,int g,int b,int a){return setColor(a<<24|r<<16|g<<8|b);}
        @Override public VertexConsumer setUv(float u,float v){return add("uv",u,v);}
        @Override public VertexConsumer setUv1(int u,int v){values.add("uv1:"+u+':'+v);return this;}
        @Override public VertexConsumer setUv2(int u,int v){values.add("uv2:"+u+':'+v);return this;}
        @Override public VertexConsumer setUv3(float u,float v){return add("uv3",u,v);}
        @Override public VertexConsumer setNormal(float x,float y,float z){return add("n",x,y,z);}
        @Override public VertexConsumer setLineWidth(float width){return add("line",width);}
    }
}
