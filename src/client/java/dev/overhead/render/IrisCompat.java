package dev.overhead.render;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;

/** Optional access to Iris's public v0 API, without linking Iris into the normal client. */
final class IrisCompat {
    private static final Logger LOGGER = LoggerFactory.getLogger("Overhead/Iris");
    private static final State INACTIVE = new State(false, false, true, false);
    private final Object api;
    private final Object entityProgram;
    private final Object particleProgram;
    private final Method currentPackName;
    private final Method assignPipeline;
    private final Method packInUse;
    private final Method shadowPass;
    private final Method reverseZ;
    private boolean failed;

    private IrisCompat(Object api, Object entityProgram, Object particleProgram, Method currentPackName,
                       Method assignPipeline, Method packInUse, Method shadowPass, Method reverseZ) {
        this.api = api;
        this.entityProgram = entityProgram;
        this.particleProgram = particleProgram;
        this.currentPackName = currentPackName;
        this.assignPipeline = assignPipeline;
        this.packInUse = packInUse;
        this.shadowPass = shadowPass;
        this.reverseZ = reverseZ;
    }

    static IrisCompat discover() {
        if (!FabricLoader.getInstance().isModLoaded("iris")) return null;
        try {
            Class<?> apiType = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Class<?> programType = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
            Method name = null;
            try { name = Class.forName("net.irisshaders.iris.Iris").getMethod("getCurrentPackName"); }
            catch (ReflectiveOperationException ignored) { /* Optional exact-pack routing on Iris 1.11.x. */ }
            return new IrisCompat(apiType.getMethod("getInstance").invoke(null),
                    programType.getField("ENTITIES_TRANSLUCENT").get(null),
                    programType.getField("PARTICLES_TRANSLUCENT").get(null), name,
                    apiType.getMethod("assignPipeline", RenderPipeline.class, programType),
                    apiType.getMethod("isShaderPackInUse"),
                    apiType.getMethod("isRenderingShadowPass"),
                    apiType.getMethod("isReverseZDuringShaders"));
        } catch (ReflectiveOperationException | LinkageError ex) {
            LOGGER.warn("Iris public rendering API is unavailable; shader-pack scenery compatibility is disabled", ex);
            return null;
        }
    }

    void assign(RenderPipeline pipeline, boolean particles) {
        if (failed) return;
        try {
            // Each program needs its matching vertex format. Register separate pipelines up front;
            // never remap shared Iris programs or alter global GL state during a draw.
            assignPipeline.invoke(api, pipeline, particles ? particleProgram : entityProgram);
        } catch (ReflectiveOperationException | LinkageError ex) {
            disable(ex);
        }
    }

    State state() {
        if (failed) return INACTIVE;
        try {
            if (!(boolean) packInUse.invoke(api)) return INACTIVE;
            String pack = currentPackName == null ? "" : String.valueOf(currentPackName.invoke(null));
            return new State(true, (boolean) shadowPass.invoke(api), (boolean) reverseZ.invoke(api), isKappa53(pack));
        } catch (ReflectiveOperationException | LinkageError ex) {
            disable(ex);
            return INACTIVE;
        }
    }

    private void disable(Throwable error) {
        if (!failed) LOGGER.warn("Iris public rendering API failed; shader-pack scenery compatibility is disabled", error);
        failed = true;
    }

    // Kappa 5.3 lacks entities_translucent; its fallback writes deferred material buffers and
    // forces opaque alpha. Its modern textured_lit fallback is a lit translucent pass instead.
    // Keep this exact known-pack exception narrow; other packs have different fallback graphs.
    static boolean isKappa53(String pack) {
        return "Kappa_v5.3.zip".equalsIgnoreCase(pack) || "Kappa_v5.3".equalsIgnoreCase(pack);
    }

    record State(boolean active, boolean shadowPass, boolean reverseZ, boolean particles) {}
}
