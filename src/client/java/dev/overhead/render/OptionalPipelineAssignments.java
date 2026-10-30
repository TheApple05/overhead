package dev.overhead.render;

import java.util.LinkedHashSet;
import java.util.Set;

/** Render-thread-owned optional work; a failure never changes the mandatory adapter's state. */
final class OptionalPipelineAssignments<P> {
    static final long RETRY_NANOS = 250_000_000L;
    @FunctionalInterface interface Assignment<P> { void assign(P pipeline) throws ReflectiveOperationException; }
    private final Set<P> registered = new LinkedHashSet<>();
    private final Set<P> pending = new LinkedHashSet<>();
    private final java.util.concurrent.atomic.AtomicLong invalidations = new java.util.concurrent.atomic.AtomicLong();
    private long appliedInvalidation;
    private long retryAfter;
    private String limitation = "Optional emissive pipelines have not been assigned.";

    void register(P pipeline) {
        java.util.Objects.requireNonNull(pipeline, "pipeline");
        if (registered.add(pipeline)) pending.add(pipeline);
    }
    /** Reset frame readiness/backoff; successful Iris mappings live for the pipeline object's lifetime. */
    void queueInvalidation() { invalidations.incrementAndGet(); }
    boolean ready() { return appliedInvalidation == invalidations.get() && !registered.isEmpty() && pending.isEmpty(); }
    String limitation() { return ready() ? "" : limitation; }

    boolean attempt(long now, Assignment<P> assignment) {
        long requestedInvalidation = invalidations.get();
        if (appliedInvalidation != requestedInvalidation) {
            // Iris's assignPipeline is one-shot: replaying a successful binding throws even
            // for the same program. World/resource/resize invalidation does not erase its map.
            // Only entries whose assignment has not returned successfully remain pending.
            retryAfter = 0;
            appliedInvalidation = requestedInvalidation;
            limitation = pending.isEmpty() ? "" : "Optional emissive pipelines are awaiting assignment retry.";
        }
        if (now < retryAfter) return false;
        try {
            var iterator = pending.iterator();
            while (iterator.hasNext()) {
                assignment.assign(iterator.next()); iterator.remove();
            }
            limitation = registered.isEmpty() ? "Optional emissive pipelines are not registered." : "";
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            retryAfter = now + RETRY_NANOS;
            limitation = "Optional emissive assignment is unavailable; cores use the ordinary shader route.";
        }
        return ready();
    }
}
