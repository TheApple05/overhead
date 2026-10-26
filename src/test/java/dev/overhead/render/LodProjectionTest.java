package dev.overhead.render;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

class LodProjectionTest {
    @Test void dhRowMajorProjectionIsConvertedWithoutMovingTranslationIntoPerspective() {
        Matrix4f converted = LodCompat.fromRowMajor(new float[]{
                1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16});
        Vector4f transformed = converted.transform(new Vector4f(1, 2, 3, 1));
        assertEquals(18, transformed.x()); assertEquals(46, transformed.y());
        assertEquals(74, transformed.z()); assertEquals(102, transformed.w());
    }

    @Test void lodClipCoordinatesMatchProjectionForBothDepthDirectionsAndRanges() {
        float[] positions = {2, 3, -80, -4, 9, -176, 0, 64, -512};
        int[] colors = {0x80304050, 0xffffffff, 0x40123456};
        var mesh = new SceneGeometry.Packed(positions, colors);
        for (boolean zeroOne : new boolean[]{false, true}) for (boolean reverse : new boolean[]{false, true}) {
            Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9,
                    reverse ? 8192 : 7.5f, reverse ? 7.5f : 8192, zeroOne).rotateY(.2f);
            var uv = new ArrayList<float[]>();
            var emittedColors = new ArrayList<Integer>();
            VertexConsumer consumer = (VertexConsumer) Proxy.newProxyInstance(VertexConsumer.class.getClassLoader(),
                    new Class<?>[]{VertexConsumer.class}, (proxy, method, args) -> {
                        if (method.getName().equals("setUv3")) uv.add(new float[]{(float) args[0], (float) args[1]});
                        if (method.getName().equals("setColor") && args.length == 1) emittedColors.add((int) args[0]);
                        return method.getReturnType().isInstance(proxy) ? proxy : null;
                    });
            mesh.emitLod(consumer, projection);
            assertEquals(3, uv.size());
            assertArrayEquals(colors, emittedColors.stream().mapToInt(Integer::intValue).toArray());
            for (int i = 0; i < 3; i++) {
                Vector4f expected = projection.transform(new Vector4f(positions[i * 3], positions[i * 3 + 1], positions[i * 3 + 2], 1));
                assertEquals(expected.z, uv.get(i)[0], .0001f);
                assertEquals(expected.w, uv.get(i)[1], .0001f);
                assertTrue(Float.isFinite(uv.get(i)[0] / uv.get(i)[1]));
            }
        }
    }
}
