package dev.overhead.render;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DepthHandleTest {
    private final Object world = new Object(), device = new Object(), target = new Object(), nativeView = new Object();

    private RenderFrameStamp stamp(long frame, long generation, Object level, Object gpu, Object buffer,
                                   Object depthView, int width, int height) {
        return new RenderFrameStamp(frame, generation, level, gpu, buffer, depthView, width, height);
    }

    private RenderFrameStamp original() { return stamp(10, 2, world, device, target, nativeView, 1920, 1080); }

    @Test void sameSizeCannotAuthorizeBorrowingAcrossFramesWorldsTargetsOrContexts() {
        RenderFrameStamp frame = original();
        assertTrue(frame.matches(original()));
        assertFalse(frame.matches(stamp(11, 2, world, device, target, nativeView, 1920, 1080)));
        assertFalse(frame.matches(stamp(10, 2, new Object(), device, target, nativeView, 1920, 1080)));
        assertFalse(frame.matches(stamp(10, 2, world, new Object(), target, nativeView, 1920, 1080)));
        assertFalse(frame.matches(stamp(10, 2, world, device, new Object(), nativeView, 1920, 1080)));
        assertFalse(frame.matches(stamp(10, 2, world, device, target, new Object(), 1920, 1080)));
    }

    @Test void resourceReloadAndRenderScaleInvalidateEvenWhenTheWorldRemainsLoaded() {
        RenderFrameStamp frame = original();
        assertFalse(frame.matches(stamp(10, 3, world, device, target, nativeView, 1920, 1080)));
        assertFalse(frame.matches(stamp(10, 2, world, device, target, nativeView, 1440, 810)));
        assertFalse(frame.matches(stamp(10, 2, world, device, target, nativeView, 1920, 810)));
        assertFalse(frame.matches(null));
    }

    @Test void preparationMayReuseOnlyTheImmediatelyPreviousUnchangedProjectionContext() {
        RenderFrameStamp previous = original();
        assertTrue(previous.projectionCompatible(stamp(11, 2, world, device, target, nativeView, 1920, 1080)));
        assertFalse(previous.matches(stamp(11, 2, world, device, target, nativeView, 1920, 1080)),
                "A reusable projection must not make a previous frame's resource loan valid");
        assertFalse(previous.projectionCompatible(stamp(12, 2, world, device, target, nativeView, 1920, 1080)));
        assertFalse(previous.projectionCompatible(stamp(11, 3, world, device, target, nativeView, 1920, 1080)));
        assertFalse(previous.projectionCompatible(stamp(11, 2, world, device, target, nativeView, 1440, 810)));
        assertFalse(previous.projectionCompatible(stamp(11, 2, new Object(), device, target, nativeView, 1920, 1080)));
    }

    @Test void disconnectedOrUninitializedFramesCannotValidateThemselves() {
        for (var frame : new RenderFrameStamp[]{stamp(0, 2, world, device, target, nativeView, 1920, 1080),
                stamp(10, 2, null, device, target, nativeView, 1920, 1080),
                stamp(10, 2, world, null, target, nativeView, 1920, 1080),
                stamp(10, 2, world, device, target, null, 1920, 1080),
                stamp(10, 2, world, device, target, nativeView, 0, 1080)}) assertFalse(frame.matches(frame));
    }

    @Test void closedForeignResourcesInvalidateWithoutClosingAnyOfTheLoans() {
        var texture = new ForeignResource(); var view = new ForeignResource(); var sampler = new ForeignResource();
        var handle = new DepthHandle<>(original(), new Matrix4f(), texture, view, sampler);
        assertTrue(handle.valid(original(), ForeignResource::open, ForeignResource::open));
        assertFalse(handle.valid(stamp(11, 2, world, device, target, nativeView, 1920, 1080),
                ForeignResource::open, ForeignResource::open));
        view.open = false; // The owner retired its view without consulting Overhead.
        assertFalse(handle.valid(original(), ForeignResource::open, ForeignResource::open));
        view.open = true; texture.open = false;
        assertFalse(handle.valid(original(), ForeignResource::open, ForeignResource::open));
        assertSame(texture, handle.texture()); assertSame(view, handle.view()); assertSame(sampler, handle.sampler());
        assertEquals(0, texture.closeCalls + view.closeCalls + sampler.closeCalls);
        assertFalse(AutoCloseable.class.isAssignableFrom(DepthHandle.class), "A borrowed handle must expose no ownership operation");
    }

    @Test void projectionAndReturnedTransformsCannotBeMutatedByTheOwnerOrConsumer() {
        Matrix4f ownerMatrix = new Matrix4f().translation(1, 2, 3);
        var handle = new DepthHandle<>(original(), ownerMatrix, new Object(), new Object(), new Object());
        ownerMatrix.zero();
        Matrix4f first = handle.transform(new Matrix4f());
        assertEquals(1, first.m30()); assertEquals(2, first.m31()); assertEquals(3, first.m32());
        first.zero();
        assertEquals(1, handle.transform(new Matrix4f()).m30());
    }

    @Test void nonFiniteProjectionNeverAuthorizesDepthSampling() {
        var handle = new DepthHandle<>(original(), new Matrix4f().m00(Float.NaN), new Object(), new Object(), new Object());
        assertFalse(handle.valid(original(), ignored -> true, ignored -> true));
    }

    @Test void executionRejectsChangedProjectionAndReplacedForeignViewsOrSamplers() {
        var texture = new ForeignResource(); var view = new ForeignResource(); var sampler = new ForeignResource();
        var projection = new Matrix4f().perspective(1.2f, 16f / 9, .1f, 4096, true);
        var handle = new DepthHandle<>(original(), projection, texture, view, sampler);
        assertTrue(handle.matchesProjection(new Matrix4f(projection)));
        assertFalse(handle.matchesProjection(new Matrix4f(projection).m00(projection.m00() * 1.1f)));
        assertFalse(handle.matchesProjection(null));
        assertTrue(handle.matchesResources(texture, view, sampler));
        assertFalse(handle.matchesResources(new ForeignResource(), view, sampler));
        assertFalse(handle.matchesResources(texture, new ForeignResource(), sampler));
        assertFalse(handle.matchesResources(texture, view, new ForeignResource()));
        assertEquals(0, texture.closeCalls + view.closeCalls + sampler.closeCalls);
    }

    private static final class ForeignResource implements AutoCloseable {
        boolean open = true;
        int closeCalls;
        boolean open() { return open; }
        @Override public void close() { closeCalls++; open = false; }
    }
}
