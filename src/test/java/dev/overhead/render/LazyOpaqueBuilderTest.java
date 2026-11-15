package dev.overhead.render;

import dev.overhead.scene.Vec3d;
import org.junit.jupiter.api.Test;
import java.lang.reflect.*;
import static org.junit.jupiter.api.Assertions.*;

class LazyOpaqueBuilderTest {
    private static final Class<?> BUILDER = java.util.Arrays.stream(SceneGeometry.class.getDeclaredClasses())
            .filter(c -> c.getSimpleName().equals("Builder")).findFirst().orElseThrow();

    @Test void emptyOpaqueBuildersShareOnlyEmptyArraysAndKeepDistinctResults() throws Exception {
        Object first = builder(12288, true), second = builder(12288, true);
        for (String field : new String[]{"positions", "uv", "colors"}) {
            assertEquals(0, Array.getLength(field(first, field)));
            assertSame(field(first, field), field(second, field));
        }
        Object packed = finish(first);
        assertNotSame(packed, finish(second));
        assertEquals(0, ((SceneGeometry.Packed) packed).vertexCount());
        assertNull(field(first, "colors"));
        InvocationTargetException error = assertThrows(InvocationTargetException.class, () -> finish(first));
        assertInstanceOf(IllegalStateException.class, error.getCause());
    }

    @Test void deferredAndHistoricalBuildersProduceExactArraysAcrossGrowthAndCaps() throws Exception {
        for (int maximum : new int[]{0, 2, 3, 255, 256, 257, 1024}) {
            Object eager = builder(maximum, false), deferred = builder(maximum, true);
            assertEquals(Math.min(maximum, 256), Array.getLength(field(eager, "colors")));
            for (int i = 0; i < 400; i++) {
                triangle(eager, i); triangle(deferred, i);
                if ((int) field(eager, "size") > 0)
                    assertEquals(Array.getLength(field(eager, "colors")), Array.getLength(field(deferred, "colors")));
            }
            assertPackedEquals(finish(eager), finish(deferred));
        }
    }

    @Test void laterBuildersCannotMutateRetainedSubmittedStorage() throws Exception {
        Object first = builder(1024, true); triangle(first, 1);
        Object packed = finish(first);
        float[] saved = ((float[]) field(packed, "positions")).clone();
        for (int i = 0; i < 32; i++) {
            Object next = builder(1024, true); triangle(next, i + 2);
            Object output = finish(next);
            for (String name : new String[]{"positions", "uv", "colors"})
                assertNotSame(field(packed, name), field(output, name));
        }
        assertArrayEquals(saved, (float[]) field(packed, "positions"));
    }

    @Test void rejectedNonfiniteTrianglesDoNotAllocateOpaqueStorage() throws Exception {
        Object deferred = builder(1024, true);
        Method method = BUILDER.getDeclaredMethod("triangle", Vec3d.class, Vec3d.class, Vec3d.class, int.class, Vec3d.class);
        method.setAccessible(true);
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
            method.invoke(deferred, new Vec3d(invalid, 1, -4), new Vec3d(1, 2, -4), new Vec3d(0, 2, -5), -1, Vec3d.ZERO);
        assertEquals(0, field(deferred, "size"));
        assertEquals(0, Array.getLength(field(deferred, "positions")));
        assertEquals(0, Array.getLength(field(deferred, "colors")));
    }

    @Test void historicalExplicitCapacityConstructorRemainsEager() throws Exception {
        Constructor<?> ctor = BUILDER.getDeclaredConstructor(int.class, int.class); ctor.setAccessible(true);
        for (int initial : new int[]{0, 1, 256, 512, 2048}) {
            Object eager = ctor.newInstance(1024, initial);
            assertEquals(Math.min(1024, initial), Array.getLength(field(eager, "colors")));
            triangle(eager, 1);
            assertEquals(3, ((SceneGeometry.Packed) finish(eager)).vertexCount());
        }
    }

    private static Object builder(int maximum, boolean deferred) throws Exception {
        if (deferred) { Method method = BUILDER.getDeclaredMethod("opaque", int.class); method.setAccessible(true); return method.invoke(null, maximum); }
        Constructor<?> ctor = BUILDER.getDeclaredConstructor(int.class); ctor.setAccessible(true); return ctor.newInstance(maximum);
    }
    private static void triangle(Object builder, int offset) throws Exception {
        Method method = BUILDER.getDeclaredMethod("triangle", Vec3d.class, Vec3d.class, Vec3d.class, int.class, Vec3d.class);
        method.setAccessible(true);
        method.invoke(builder, new Vec3d(offset, 1, -4), new Vec3d(offset + 1, 2, -4), new Vec3d(offset, 2, -5), 0xffabcdef, Vec3d.ZERO);
    }
    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(owner);
    }
    private static Object finish(Object builder) throws Exception {
        Method method = BUILDER.getDeclaredMethod("finish"); method.setAccessible(true); return method.invoke(builder);
    }
    private static void assertPackedEquals(Object expected, Object actual) throws Exception {
        assertArrayEquals((float[]) field(expected, "positions"), (float[]) field(actual, "positions"));
        assertArrayEquals((float[]) field(expected, "uv"), (float[]) field(actual, "uv"));
        assertArrayEquals((int[]) field(expected, "colors"), (int[]) field(actual, "colors"));
        assertArrayEquals((byte[]) field(expected, "shaderLight"), (byte[]) field(actual, "shaderLight"));
        assertArrayEquals((byte[]) field(expected, "shaderRoles"), (byte[]) field(actual, "shaderRoles"));
    }
}
