package dev.overhead.render;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.Objects;
import java.util.function.Predicate;

/** A frame-scoped loan. This type has no close/release operation and never owns its resources. */
final class DepthHandle<T, V, S> {
    private final RenderFrameStamp stamp;
    private final Matrix4f projection;
    private final T texture;
    private final V view;
    private final S sampler;

    DepthHandle(RenderFrameStamp stamp, Matrix4fc projection, T texture, V view, S sampler) {
        this.stamp = Objects.requireNonNull(stamp);
        this.projection = new Matrix4f(projection);
        this.texture = Objects.requireNonNull(texture);
        this.view = Objects.requireNonNull(view);
        this.sampler = Objects.requireNonNull(sampler);
    }

    boolean valid(RenderFrameStamp current, Predicate<T> textureOpen, Predicate<V> viewOpen) {
        return stamp.matches(current) && projection.isFinite() && textureOpen.test(texture) && viewOpen.test(view);
    }

    Matrix4f transform(Matrix4fc rotation) { return new Matrix4f(projection).mul(rotation); }
    boolean matchesProjection(Matrix4fc current) { return current != null && projection.equals(current, 0.000001f); }
    boolean matchesResources(Object currentTexture, Object currentView, Object currentSampler) {
        return texture == currentTexture && view == currentView && sampler == currentSampler;
    }
    T texture() { return texture; }
    V view() { return view; }
    S sampler() { return sampler; }
}
