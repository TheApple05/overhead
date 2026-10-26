package dev.overhead.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DepthPublicationGateTest {
    private final Object world = new Object(), device = new Object(), target = new Object(), nativeView = new Object();
    private RenderFrameStamp frame(long frame) { return new RenderFrameStamp(frame, 1, world, device, target, nativeView, 1920, 1080); }

    @Test void parameterUpdatesAndSkippedTerrainRenderingCannotAuthorizePreviousDepthContents() {
        var gate = new DepthPublicationGate(); var params = new Object();
        gate.cleared(frame(1), params);
        assertTrue(gate.complete(frame(1), params, false));
        assertTrue(gate.completed(frame(1)));
        gate.beginFrame();
        // DH may update parameters, fail validation and return while its old wrapper remains.
        assertFalse(gate.complete(frame(2), params, false));
        assertFalse(gate.completed(frame(2)));
    }

    @Test void clearWithoutSuccessfulCompletionAndFadeOrDeferredPassesCannotPublish() {
        var gate = new DepthPublicationGate(); var params = new Object();
        gate.cleared(frame(2), params);
        assertFalse(gate.completed(frame(2)), "A clear followed by a thrown render must remain unpublished");
        assertFalse(gate.complete(frame(2), new Object(), false), "An unrelated fade pass cannot finish the terrain pass");
        assertFalse(gate.complete(frame(2), params, true));
        assertFalse(gate.completed(frame(2)));
        assertTrue(gate.complete(frame(2), params, false));
    }

    @Test void newClearInvalidatesEarlierCompletionAndChangedWorldOrFrameRejectsCompletion() {
        var gate = new DepthPublicationGate(); var params = new Object();
        gate.cleared(frame(3), params); assertTrue(gate.complete(frame(3), params, false));
        gate.cleared(frame(3), params); assertFalse(gate.completed(frame(3)));
        assertFalse(gate.complete(frame(4), params, false));
        assertFalse(gate.complete(new RenderFrameStamp(3, 1, new Object(), device, target, nativeView, 1920, 1080), params, false));
        assertFalse(gate.completed(frame(3)));
    }
}
