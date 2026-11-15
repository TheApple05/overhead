package dev.overhead.render;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

/** Optional, retryable access to Iris's public API, without linking Iris into a normal client. */
final class IrisCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("Overhead/Iris");
    static final State INACTIVE = new State(false, false, true, false, true, "");
    private final Map<RenderPipeline, Boolean> pendingAssignments = new LinkedHashMap<>();
    private final OptionalPipelineAssignments<RenderPipeline> emissionAssignments = new OptionalPipelineAssignments<>();
    private Api access;
    private Object emissionProgram;
    private final java.util.concurrent.atomic.AtomicLong invalidations = new java.util.concurrent.atomic.AtomicLong();
    private long appliedInvalidation;
    private long retryAfter, warningAfter, packQueryAfter;
    private boolean lastPackActive;
    private State lastState = INACTIVE;

    private IrisCompat() { }

    static IrisCompat discover() {
        return FabricLoader.getInstance().isModLoaded("iris") ? new IrisCompat() : null;
    }

    private Api api() throws ReflectiveOperationException {
        if (access == null) {
            Class<?> apiType = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Class<?> programType = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            Method name = null;
            try { name = Class.forName("net.irisshaders.iris.Iris").getMethod("getCurrentPackName"); }
            catch (ReflectiveOperationException ignored) { /* Optional exact-pack routing on Iris 1.11.x. */ }
            access = new Api(apiType.getMethod("getInstance").invoke(null),
                    programType.getField("ENTITIES_TRANSLUCENT").get(null),
                    programType.getField("PARTICLES_TRANSLUCENT").get(null), name,
                    apiType.getMethod("assignPipeline", RenderPipeline.class, programType),
                    apiType.getMethod("isShaderPackInUse"), apiType.getMethod("isRenderingShadowPass"),
                    apiType.getMethod("isReverseZDuringShaders"));
        }
        return access;
    }

    void assign(RenderPipeline pipeline, boolean particles) {
        pendingAssignments.put(pipeline, particles);
        if (System.nanoTime() < retryAfter) return;
        try { assignPending(api()); }
        catch (ReflectiveOperationException | LinkageError | RuntimeException error) { unavailable(error); }
    }

    /** Attempted before pack compilation, independently from mandatory discovery and assignments. */
    void assignEmission(RenderPipeline pipeline) {
        emissionAssignments.register(pipeline);
        emissionAssignments.attempt(System.nanoTime(), this::assignEmissionPipeline);
    }

    private void assignEmissionPipeline(RenderPipeline pipeline) throws ReflectiveOperationException {
        Api api = api();
        if (emissionProgram == null)
            emissionProgram = Class.forName("net.irisshaders.iris.api.v0.IrisProgram").getField("EMISSIVE_ENTITIES").get(null);
        api.assignPipeline.invoke(api.instance, pipeline, emissionProgram);
    }

    private void assignPending(Api api) throws ReflectiveOperationException {
        var assignments = pendingAssignments.entrySet().iterator();
        while (assignments.hasNext()) {
            var entry = assignments.next();
            // Register separate pipelines with matching vertex formats; never remap shared
            // programs or change global GL state during a draw.
            api.assignPipeline.invoke(api.instance, entry.getKey(), entry.getValue() ? api.particleProgram : api.entityProgram);
            assignments.remove();
        }
    }

    /** Cheap ownership query, bounded to one reflection call per client tick. */
    boolean packInUse() {
        long now = System.nanoTime();
        if (now < packQueryAfter || now < retryAfter) return lastPackActive;
        packQueryAfter = now + 50_000_000L;
        try { return lastPackActive = (boolean) api().packInUse.invoke(access.instance); }
        catch (ReflectiveOperationException | LinkageError | RuntimeException error) { unavailable(error); return lastPackActive; }
    }

    State state() {
        long requestedInvalidation = invalidations.get();
        if (appliedInvalidation != requestedInvalidation) {
            appliedInvalidation = requestedInvalidation;
            retryAfter = 0; packQueryAfter = 0;
        }
        if (System.nanoTime() < retryAfter) return unavailableState();
        try {
            Api api = api();
            lastPackActive = (boolean) api.packInUse.invoke(api.instance);
            if (!lastPackActive) return lastState = INACTIVE;
            assignPending(api);
            String pack = "";
            try { if (api.currentPackName != null) pack = String.valueOf(api.currentPackName.invoke(null)); }
            catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                // Pack identification is optional. Its failure cannot block ordinary shader rendering.
            }
            boolean photon = isPhoton14(pack);
            boolean emissionReady = photon && emissionAssignments.attempt(System.nanoTime(), this::assignEmissionPipeline);
            return lastState = new State(true, (boolean) api.shadowPass.invoke(api.instance),
                    (boolean) api.reverseZ.invoke(api.instance), isKappa53(pack), true, "",
                    photon, emissionReady, photon ? emissionAssignments.limitation() : "");
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            unavailable(error);
            return unavailableState();
        }
    }

    /** Shadow cameras can share a frame; never cache this pass-specific answer with main state. */
    boolean shadowPass() {
        if (!lastPackActive) return false;
        if (System.nanoTime() < retryAfter) return true;
        try { return (boolean) api().shadowPass.invoke(access.instance); }
        catch (ReflectiveOperationException | LinkageError | RuntimeException error) { unavailable(error); return true; }
    }

    void invalidate() {
        // Reload preparation can run off-thread. The next actual frame drains this request;
        // it never assigns a pipeline or touches a shader pack from the preparation worker.
        invalidations.incrementAndGet();
        emissionAssignments.queueInvalidation();
    }

    private State unavailableState() {
        return new State(lastPackActive, lastPackActive, lastState.reverseZ, lastState.particles, false,
                "Iris API is temporarily unavailable; retrying before submitting shader scenery.");
    }

    private void unavailable(Throwable error) {
        long now = System.nanoTime();
        retryAfter = now + 250_000_000L;
        if (now >= warningAfter) {
            LOGGER.warn("Iris public rendering API is temporarily unavailable; retrying", error);
            warningAfter = now + 30_000_000_000L;
        }
    }

    // Kappa 5.3 lacks entities_translucent; its fallback writes deferred material buffers and
    // forces opaque alpha. Keep this exact known-pack exception narrow.
    static boolean isKappa53(String pack) {
        return "Kappa_v5.3.zip".equalsIgnoreCase(pack) || "Kappa_v5.3".equalsIgnoreCase(pack);
    }

    /** Filename recognition only; this is neither an archive hash check nor certification. */
    static boolean isPhoton14(String pack) {
        return "photon_v1.4.zip".equalsIgnoreCase(pack) || "photon_v1.4".equalsIgnoreCase(pack);
    }

    record State(boolean active, boolean shadowPass, boolean reverseZ, boolean particles,
                 boolean available, String limitation, boolean photon14, boolean emissionReady, String emissionLimitation) {
        State(boolean active, boolean shadowPass, boolean reverseZ, boolean particles, boolean available, String limitation) {
            this(active, shadowPass, reverseZ, particles, available, limitation, false, false, "");
        }
        State(boolean active, boolean shadowPass, boolean reverseZ, boolean particles) {
            this(active, shadowPass, reverseZ, particles, true, "");
        }
    }

    private record Api(Object instance, Object entityProgram, Object particleProgram, Method currentPackName,
                       Method assignPipeline, Method packInUse, Method shadowPass, Method reverseZ) { }
}
