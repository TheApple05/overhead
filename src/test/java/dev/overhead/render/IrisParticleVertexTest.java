package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class IrisParticleVertexTest {
    @Test void particleVerticesKeepPositionColorAlphaAndCompleteTheirOwnLayout() {
        var mesh = new SceneGeometry.Packed(new float[]{.125f, 2, 3, 4, 5, 6, 7, 8, 9},
                new int[]{0x17446688, 0x99553311, 0xffabcdef});
        var buffer = new ParticleRecorder();
        mesh.emitIrisParticle(buffer);
        assertEquals(List.of(.125f, 2f, 3f, 4f, 5f, 6f, 7f, 8f, 9f), buffer.positions);
        assertEquals(List.of(0x17446688, 0x99553311, 0xffabcdef), buffer.colors);
        assertEquals(List.of(MaterialAtlas.u(AmbientQuad.Material.PLAIN, 0), MaterialAtlas.v(AmbientQuad.Material.PLAIN, 0),
                MaterialAtlas.u(AmbientQuad.Material.PLAIN, 1), MaterialAtlas.v(AmbientQuad.Material.PLAIN, 0),
                MaterialAtlas.u(AmbientQuad.Material.PLAIN, 0), MaterialAtlas.v(AmbientQuad.Material.PLAIN, 1)), buffer.uvs);
        assertEquals(3, buffer.lightmaps);
    }

    @Test void knownKappaRouteDoesNotAccidentallySelectAnotherPackOrVersion() {
        assertTrue(IrisCompat.isKappa53("Kappa_v5.3.zip"));
        assertTrue(IrisCompat.isKappa53("kappa_v5.3"));
        for (String other : List.of("Kappa_v5.4.zip", "Kappa_v5.3_modified.zip", "photon_v1.4.zip", "Arc_v0.15.2.zip", ""))
            assertFalse(IrisCompat.isKappa53(other), other);
    }

    private static final class ParticleRecorder implements VertexConsumer {
        final List<Float> positions = new ArrayList<>(), uvs = new ArrayList<>();
        final List<Integer> colors = new ArrayList<>();
        int lightmaps;
        @Override public VertexConsumer addVertex(float x, float y, float z) { positions.add(x); positions.add(y); positions.add(z); return this; }
        @Override public VertexConsumer setColor(int color) { colors.add(color); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a << 24 | r << 16 | g << 8 | b); }
        @Override public VertexConsumer setUv(float u, float v) { uvs.add(u); uvs.add(v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { assertEquals(240, u); assertEquals(240, v); lightmaps++; return this; }
        @Override public VertexConsumer setUv1(int u, int v) { throw new AssertionError("Particle layout has no overlay"); }
        @Override public VertexConsumer setUv3(float u, float v) { throw new AssertionError("Particle layout has no UV3"); }
        @Override public VertexConsumer setNormal(float x, float y, float z) { throw new AssertionError("Particle layout has no normal"); }
        @Override public VertexConsumer setLineWidth(float width) { throw new AssertionError("Particle layout has no line width"); }
    }
}
