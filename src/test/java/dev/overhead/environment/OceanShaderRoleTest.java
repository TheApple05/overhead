package dev.overhead.environment;

import dev.overhead.render.AmbientQuad;
import dev.overhead.render.ShaderMaterialRoles;
import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static dev.overhead.render.ShaderMaterialRoles.Role.*;
import static org.junit.jupiter.api.Assertions.*;

class OceanShaderRoleTest {
    @Test void anatomicalCoresAndWideHalosRemainDistinctForEveryKnownTopology() {
        for(boolean jelly:new boolean[]{false,true})for(boolean detailed:new boolean[]{false,true}) {
            ShaderMaterialRoles.Layout retained=null;
            for(double phase:new double[]{0,.7,18,117}) {
                var mesh=OceanWildlifeGeometry.mesh(new Vec3d(29_000_000.5,62.5,-29_000_000.5),.6,1.4,phase,jelly,0x58d8ff,190,detailed);
                var before=List.copyOf(mesh);
                var layout=OceanWildlifeGeometry.shaderRoleLayout(jelly,detailed,mesh);
                assertFalse(layout.isLegacy()); assertEquals(mesh.size(),layout.quadCount());
                if(retained!=null)assertSame(retained,layout,"Animated meshes reuse one immutable topology layout");
                retained=layout;
                int lit=0,core=0,halo=0;
                for(int i=0;i<mesh.size();i++) {
                    assertSame(before.get(i),mesh.get(i),"Role selection must not replace or mutate geometry");
                    switch(layout.roleAt(i)) {case LIT_BODY->lit++;case ORGANISM_CORE->core++;case SOFT_HALO->halo++;default->fail("Known topology has an unclassified face");}
                }
                assertEquals(jelly?(detailed?22:6):(detailed?22:9),lit);
                assertEquals(jelly?(detailed?24:4):(detailed?4:2),core);
                assertEquals(jelly?2:(detailed?2:1),halo);
                if(jelly) {
                    assertEquals(ORGANISM_CORE,layout.roleAt(detailed?26:6),"JELLY-textured hanging strands are anatomical cores, not bell bodies");
                    assertEquals(AmbientQuad.Material.JELLY,mesh.get(detailed?26:6).material());
                } else {
                    assertEquals(LIT_BODY,layout.roleAt(4),"The body/tail must retain shader lighting");
                    assertEquals(ORGANISM_CORE,layout.roleAt(detailed?22:8));
                    assertEquals(AmbientQuad.Material.GLOW,mesh.get(detailed?22:8).material());
                    if(detailed) {
                        assertEquals(LIT_BODY,layout.roleAt(20)); assertEquals(LIT_BODY,layout.roleAt(23));
                        assertEquals(AmbientQuad.Material.PLAIN,mesh.get(20).material());
                        assertEquals(AmbientQuad.Material.PLAIN,mesh.get(23).material());
                        assertEquals(ORGANISM_CORE,layout.roleAt(21)); assertEquals(ORGANISM_CORE,layout.roleAt(24));
                    }
                }
                assertEquals(SOFT_HALO,layout.roleAt(mesh.size()-1));
                assertEquals(AmbientQuad.Material.GLOW,mesh.getLast().material(),"The same GLOW texture serves a different semantic layer");
            }
        }
    }

    @Test void mismatchedProducerKindLodOrMaterialSignatureFallsBackWithoutHidingFaces() {
        var mesh=OceanWildlifeGeometry.mesh(Vec3d.ZERO,.6,1,2,false,0x58d8ff,190,false);
        assertSame(ShaderMaterialRoles.Layout.LEGACY,OceanWildlifeGeometry.shaderRoleLayout(true,false,mesh));
        assertSame(ShaderMaterialRoles.Layout.LEGACY,OceanWildlifeGeometry.shaderRoleLayout(false,true,mesh));
        var changed=new ArrayList<>(mesh);
        var q=changed.getFirst();
        changed.set(0,new AmbientQuad(q.a(),q.b(),q.c(),q.d(),q.argb(),q.emissive(),q.afterTerrain(),AmbientQuad.Material.JELLY));
        assertSame(ShaderMaterialRoles.Layout.LEGACY,OceanWildlifeGeometry.shaderRoleLayout(false,false,changed));
        changed.set(0,null);
        assertSame(ShaderMaterialRoles.Layout.LEGACY,OceanWildlifeGeometry.shaderRoleLayout(false,false,changed));
        assertSame(ShaderMaterialRoles.Layout.LEGACY,OceanWildlifeGeometry.shaderRoleLayout(false,false,null));
        assertEquals(12,mesh.size());
    }

    @Test void planktonOrganismsAreNotConflatedWithTheirSoftBackground() {
        var mesh=BioluminescentSwarm.planktonColumnMesh(new Vec3d(0,60,0),new Vec3d(0,60,3),17,.6,117,0x58d8ff,1);
        var roles=BioluminescentSwarm.PLANKTON_ROLES;
        assertEquals(5,mesh.size()); assertEquals(5,roles.quadCount());
        assertEquals(SOFT_HALO,roles.roleAt(0));
        assertEquals(AmbientQuad.Material.AAA_HALO,mesh.getFirst().material());
        for(int i=1;i<5;i++) {
            assertEquals(ORGANISM_CORE,roles.roleAt(i));
            assertEquals(AmbientQuad.Material.PLANKTON,mesh.get(i).material());
        }
        assertEquals(SOFT_HALO,BioluminescentSwarm.SURFACE_BLOOM_ROLES.roleAt(0));
        for(int i=0;i<3;i++)assertEquals(SOFT_HALO,BioluminescentSwarm.CREST_ROLES.roleAt(i));
        assertEquals(LEGACY,BioluminescentSwarm.CREST_ROLES.roleAt(3),"Physical foam is separate from broad illumination");
    }

    @Test void legacyVisibleRecordConstructorsKeepAllGeometryAndDefaultToLegacyRoles() {
        var animal=new BioluminescentSwarm.VisibleAnimal(7,Vec3d.ZERO,.5,false,10,12);
        var effect=new BioluminescentSwarm.VisibleEffect("plankton",Vec3d.ZERO,.7,22,5);
        assertSame(ShaderMaterialRoles.Layout.LEGACY,animal.shaderRoles());
        assertSame(ShaderMaterialRoles.Layout.LEGACY,effect.shaderRoles());
        assertEquals(10,animal.firstQuad()); assertEquals(12,animal.quadCount());
        assertEquals(22,effect.firstQuad()); assertEquals(5,effect.quadCount());
        assertSame(ShaderMaterialRoles.Layout.LEGACY,new BioluminescentSwarm.VisibleEffect("unknown",Vec3d.ZERO,.7,0,4,
                BioluminescentSwarm.PLANKTON_ROLES).shaderRoles());
    }
}
