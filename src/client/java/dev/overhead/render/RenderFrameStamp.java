package dev.overhead.render;

/** Identity, rather than elapsed time, determines whether borrowed render state is usable. */
record RenderFrameStamp(long frame, long generation, Object world, Object device, Object target,
                        Object nativeDepthView, int width, int height) {
    boolean matches(RenderFrameStamp other) {
        return other != null && matches(other.frame, other.generation, other.world, other.device, other.target,
                other.nativeDepthView, other.width, other.height);
    }

    boolean matches(long currentFrame, long currentGeneration, Object currentWorld, Object currentDevice,
                    Object currentTarget, Object currentNativeDepthView, int currentWidth, int currentHeight) {
        return frame > 0 && frame == currentFrame && generation == currentGeneration
                && world != null && world == currentWorld && device != null && device == currentDevice
                && target != null && target == currentTarget && nativeDepthView != null && nativeDepthView == currentNativeDepthView
                && width > 0 && height > 0 && width == currentWidth && height == currentHeight;
    }

    /** Projection reuse is permitted only from the immediately preceding compatible frame. */
    boolean projectionCompatible(RenderFrameStamp other) {
        return other != null && (frame == other.frame || frame + 1 == other.frame)
                && matches(frame, other.generation, other.world, other.device, other.target,
                other.nativeDepthView, other.width, other.height);
    }
}
