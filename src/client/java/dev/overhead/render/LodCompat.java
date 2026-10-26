package dev.overhead.render;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicLong;

/** Optional, read-only LOD integration. Never loads terrain or changes another mod's settings. */
public final class LodCompat {
    static final Identifier DEPTH_TEXTURE = Identifier.fromNamespaceAndPath("overhead", "runtime/dh_depth");
    private static final Status NONE = new Status(false, "none", "native-terrain", 0, false, true, true, "");
    private static final Adapter VOXY = new Adapter("voxy", VoxyAccess::new);
    private static final Adapter DH = new Adapter("distanthorizons", DhAccess::new);
    private static final AtomicLong GENERATION = new AtomicLong();
    private static final DepthPublicationGate DEPTH_PUBLICATION = new DepthPublicationGate();
    private static volatile long frameNumber;
    private static volatile RenderFrameStamp frameStamp;
    private static volatile Status lastStatus = NONE;
    private static volatile Projection projection;
    private static volatile Projection completedProjection;
    private static volatile DepthHandle<GpuTexture, GpuTextureView, GpuSampler> borrowedDepth;
    private static volatile Object textureManager;
    private static volatile ProjectionReader projectionReader;
    private static boolean projectionWarning;

    private LodCompat() { }

    /** State of the most recently inspected render path; it does not claim a visual test passed. */
    public record Status(boolean active, String provider, String depthPath, int distanceBlocks,
                         boolean nativeExtendedSky, boolean reverseZ, boolean zeroToOne,
                         String limitation) { }

    public static Status status() { return lastStatus; }
    static boolean installed() { return VOXY.installed || DH.installed; }

    static long frameNumber() { return frameNumber; }

    static void beginFrame() {
        frameNumber++;
        frameStamp = null;
        DEPTH_PUBLICATION.beginFrame();
        // DH publishes later than Minecraft prepares feature buffers. A previous projection may
        // bootstrap preparation only under unchanged inputs; execution requires a new publication.
        borrowedDepth = null;
    }

    static void invalidate() {
        GENERATION.incrementAndGet();
        frameStamp = null;
        DEPTH_PUBLICATION.beginFrame();
        projection = null;
        completedProjection = null;
        borrowedDepth = null;
        lastStatus = NONE;
    }

    static RenderFrameStamp currentFrame() {
        var client = Minecraft.getInstance();
        if (client == null || client.gameRenderer == null) return null;
        var target = client.gameRenderer.mainRenderTarget();
        if (target == null) return null;
        var current = frameStamp;
        var device = RenderSystem.tryGetDevice();
        var nativeView = target.getDepthTextureView();
        long generation = GENERATION.get();
        if (current != null && current.matches(frameNumber, generation, client.level, device,
                target, nativeView, target.width, target.height)) return current;
        return frameStamp = new RenderFrameStamp(frameNumber, generation, client.level,
                device, target, nativeView, target.width, target.height);
    }

    static Status inspect(boolean shaderPack) {
        var client = Minecraft.getInstance();
        if (client.level == null) {
            projection = null;
            borrowedDepth = null;
            return lastStatus = NONE;
        }
        borrowedDepth = null;
        Status voxy = VOXY.read(shaderPack);
        Status dh = DH.read(shaderPack);
        Status selected = select(voxy, dh, VOXY.installed, DH.installed);
        if (!selected.depthPath.equals("dh-blaze-depth")) borrowedDepth = null;
        if (selected.depthPath.equals("dh-blaze-depth") && textureManager != client.getTextureManager()) {
            client.getTextureManager().register(DEPTH_TEXTURE, new DepthTexture());
            textureManager = client.getTextureManager();
        }
        return lastStatus = selected;
    }

    static Status select(Status voxy, Status dh, boolean voxyInstalled, boolean dhInstalled) {
        // A temporarily unavailable adapter cannot prove that its terrain renderer is inactive.
        if (voxyInstalled && dhInstalled) return new Status(voxy.active || dh.active,
                "voxy+distanthorizons", "unverified-combined", 0, false, true, true,
                "Both LOD providers are installed; simultaneous terrain rendering is not an established depth composition path.");
        return dh.active ? dh : voxy;
    }

    /** Called by the optional DH 7.x parameter observer; copies values because DH reuses its object. */
    public static void captureDhProjection(Object params) {
        if (!DH.installed) return;
        try {
            ProjectionReader reader = projectionReader;
            if (reader == null) projectionReader = reader = new ProjectionReader(params.getClass());
            String pass = String.valueOf(reader.pass.get(params));
            if (pass.equals("TRANSPARENT")) return;
            Object matrix = reader.matrix.get(params);
            float[] rowMajor = new float[16];
            for (int i = 0; i < 16; i++) rowMajor[i] = reader.elements[i].getFloat(matrix);
            Matrix4f copy = fromRowMajor(rowMajor);
            if (!copy.isFinite()) return;
            RenderFrameStamp stamp = currentFrame();
            if (stamp != null && stamp.matches(stamp)) projection = new Projection(copy, stamp,
                    new Matrix4f(clientProjection()));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            if (!projectionWarning) LoggerFactory.getLogger("Overhead/LOD").warn("DH projection observer is unavailable", error);
            projectionWarning = true;
        }
    }

    static Matrix4f depthTransform(Matrix4fc cameraRotation) {
        var current = depthHandle();
        return current == null ? null : current.transform(cameraRotation);
    }

    /** Called only after the Blaze3D backend actually cleared its current depth attachment. */
    public static void depthCleared(Object params) { DEPTH_PUBLICATION.cleared(currentFrame(), params); }

    /** A skipped/failed/cancelled clear or a deferred/fade pass cannot publish depth contents. */
    public static void depthCompleted(Object params, boolean deferred) {
        if (deferred) return;
        Projection before = projection;
        captureDhProjection(params);
        Projection value = projection;
        if (value != null && value != before && value.stamp.matches(currentFrame())
                && DEPTH_PUBLICATION.complete(currentFrame(), params, false)) completedProjection = value;
    }

    static Matrix4f fromRowMajor(float[] values) {
        if (values.length != 16) throw new IllegalArgumentException("A projection needs 16 values");
        return new Matrix4f().set(values).transpose();
    }

    static DepthHandle<GpuTexture, GpuTextureView, GpuSampler> depthHandle() {
        var value = borrowedDepth;
        return usable(value) ? value : null;
    }

    static boolean usable(DepthHandle<GpuTexture, GpuTextureView, GpuSampler> value) {
        return value != null && value == borrowedDepth && value.valid(currentFrame(),
                texture -> !texture.isClosed(), view -> !view.isClosed());
    }

    private static Matrix4fc clientProjection() {
        return Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.projectionMatrix;
    }

    private static boolean preparable(Projection value) {
        return value != null && value.stamp.projectionCompatible(currentFrame())
                && value.nativeProjection.equals(clientProjection(), 0.000001f);
    }

    /** Last check happens after DH rendering, before a prepared borrowed view reaches the GPU. */
    public static boolean validatePreparedDepth(PreparedRenderType prepared) {
        var handle = depthHandle();
        Projection current = completedProjection;
        if (handle == null || current == null || !DEPTH_PUBLICATION.completed(currentFrame()) || !current.stamp.matches(currentFrame())
                || !handle.matchesProjection(current.matrix) || !DH.matchesCurrentDepth(handle)) return false;
        for (var texture : prepared.textures()) {
            if (texture.name().equals("OverheadLodDepth"))
                return texture.textureView() == handle.view() && texture.sampler() == handle.sampler();
        }
        return false;
    }

    private record Projection(Matrix4f matrix, RenderFrameStamp stamp, Matrix4f nativeProjection) { }
    private static final class ProjectionReader {
        final Field pass, matrix;
        final Field[] elements = new Field[16];
        ProjectionReader(Class<?> type) throws ReflectiveOperationException {
            pass = type.getField("renderPass"); matrix = type.getField("dhProjectionMatrix");
            for (int row = 0; row < 4; row++) for (int column = 0; column < 4; column++)
                elements[row * 4 + column] = matrix.getType().getField("m" + row + column);
        }
    }

    /** The LOD renderer owns these objects, including resize and resource reload. */
    private static final class DepthTexture extends AbstractTexture {
        // A queued draw also rechecks its loan before emitting vertices. If invalidation happens
        // between enqueue and binding, bind the current native target while emitting no far mesh.
        // Keeping a previous DH texture here would resurrect a closed resource after resize.
        @Override public GpuTexture getTexture() {
            var current = depthHandle();
            return current == null ? Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTexture() : current.texture();
        }
        @Override public GpuTextureView getTextureView() {
            var current = depthHandle();
            return current == null ? Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTextureView() : current.view();
        }
        @Override public GpuSampler getSampler() {
            var current = depthHandle();
            return current == null ? RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST) : current.sampler();
        }
        @Override public void close() { /* Never close another renderer's GPU resources. */ }
    }

    // Resolve signatures without running another mod's static initialization during our entrypoint.
    private static Class<?> optionalClass(String name) throws ClassNotFoundException {
        return Class.forName(name, false, LodCompat.class.getClassLoader());
    }

    private interface Factory { Access create() throws ReflectiveOperationException; }
    private static final class Adapter {
        final boolean installed;
        private final String id;
        private final Factory factory;
        private Access access;
        private long retryAfter, warningAfter;
        Adapter(String id, Factory factory) {
            this.id = id; this.factory = factory;
            installed = FabricLoader.getInstance().isModLoaded(id);
        }
        Status read(boolean shaders) {
            long now = System.nanoTime();
            if (!installed || now < retryAfter) return NONE;
            try {
                if (access == null) access = factory.create();
                return access.inspect(shaders);
            } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                // Startup and reload can publish an API before its renderer. Retry without
                // permanently poisoning this process, and rate-limit both reflection and logs.
                retryAfter = now + 250_000_000L;
                if (now >= warningAfter) {
                    LoggerFactory.getLogger("Overhead/LOD").warn("Optional {} render API is temporarily unavailable; using native nearby depth", id, error);
                    warningAfter = now + 30_000_000_000L;
                }
                return NONE;
            }
        }

        boolean matchesCurrentDepth(DepthHandle<GpuTexture, GpuTextureView, GpuSampler> handle) {
            if (!(access instanceof DhAccess dh)) return false;
            try { return dh.matchesCurrentDepth(handle); }
            catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
                borrowedDepth = null;
                return false;
            }
        }
    }

    private abstract static class Access {
        abstract Status inspect(boolean shaderPack) throws ReflectiveOperationException;
    }

    private static final class VoxyAccess extends Access {
        private final Field config;
        private final Field distance;
        private final Method enabled;
        private final Method renderer;
        VoxyAccess() throws ReflectiveOperationException {
            Class<?> configType = optionalClass("me.cortex.voxy.client.config.VoxyConfig");
            config = configType.getField("CONFIG");
            distance = configType.getField("sectionRenderDistance");
            enabled = configType.getMethod("isRenderingEnabled");
            renderer = optionalClass("me.cortex.voxy.client.core.IVoxyRenderSystemHolder").getMethod("getNullable");
        }
        @Override Status inspect(boolean shaders) throws ReflectiveOperationException {
            Object settings = config.get(null);
            if (!(boolean) enabled.invoke(settings) || renderer.invoke(null) == null) return NONE;
            int blocks = Math.clamp(Math.round(distance.getFloat(settings) * 512), 64, 32_768);
            return new Status(true, "voxy", shaders ? "iris-pack-forward-entities" : "voxy-main-depth", blocks,
                    !shaders, true, true, shaders ? "LOD depth composition is shader-pack dependent; requires visual validation." : "");
        }
    }

    private static final class DhAccess extends Access {
        private final Field config, proxy;
        private final Method graphics, rendering, distance, value, wrapper, unwrap, engine, direction, range;
        private final Field success, payload;
        DhAccess() throws ReflectiveOperationException {
            Class<?> api = optionalClass("com.seibel.distanthorizons.api.DhApi");
            if ((int) api.getMethod("getApiMajorVersion").invoke(null) != 7)
                throw new IllegalStateException("DH depth integration requires API 7");
            Class<?> delayed = optionalClass("com.seibel.distanthorizons.api.DhApi$Delayed");
            config = delayed.getField("configs"); proxy = delayed.getField("renderProxy");
            graphics = optionalClass("com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig").getMethod("graphics");
            Class<?> graphic = optionalClass("com.seibel.distanthorizons.api.interfaces.config.client.IDhApiGraphicsConfig");
            rendering = graphic.getMethod("renderingEnabled"); distance = graphic.getMethod("chunkRenderDistance");
            value = optionalClass("com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue").getMethod("getValue");
            Class<?> render = optionalClass("com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderProxy");
            wrapper = render.getMethod("getDhDepthTextureBlazeWrapper"); engine = render.getMethod("getRenderingEngine");
            direction = render.getMethod("getDepthDirection"); range = render.getMethod("getDepthRange");
            unwrap = optionalClass("com.seibel.distanthorizons.api.interfaces.IDhApiUnsafeWrapper").getMethod("getWrappedMcObject");
            Class<?> result = optionalClass("com.seibel.distanthorizons.api.objects.DhApiResult");
            success = result.getField("success"); payload = result.getField("payload");
        }
        boolean matchesCurrentDepth(DepthHandle<GpuTexture, GpuTextureView, GpuSampler> handle) throws ReflectiveOperationException {
            Object render = proxy.get(null);
            if (render == null) return false;
            Object result = wrapper.invoke(render);
            if (!success.getBoolean(result)) return false;
            Object[] current = (Object[]) unwrap.invoke(payload.get(result));
            return current.length >= 3 && handle.matchesResources(current[0], current[1], current[2]);
        }
        @Override Status inspect(boolean shaders) throws ReflectiveOperationException {
            Object configs = config.get(null), render = proxy.get(null);
            if (configs == null || render == null) return NONE;
            Object options = graphics.invoke(configs);
            if (!Boolean.TRUE.equals(value.invoke(rendering.invoke(options)))) return NONE;
            int blocks = Math.clamp(((Number) value.invoke(distance.invoke(options))).intValue() * 16, 64, 32_768);
            String selectedEngine = String.valueOf(engine.invoke(render));
            boolean reverse = String.valueOf(direction.invoke(render)).equals("REVERSE_Z");
            boolean zeroOne = String.valueOf(range.invoke(render)).equals("ZERO_TO_POS_ONE");
            if (shaders) return new Status(true, "distanthorizons", "iris-pack-forward-entities", blocks,
                    false, reverse, zeroOne, "LOD depth composition is shader-pack dependent; requires visual validation.");
            if (selectedEngine.equals("BLAZE_3D")) {
                Object result = wrapper.invoke(render);
                if (success.getBoolean(result)) {
                    Object[] nativeObjects = (Object[]) unwrap.invoke(payload.get(result));
                    Projection available = completedProjection;
                    if (nativeObjects.length >= 3 && nativeObjects[0] instanceof GpuTexture texture
                            && nativeObjects[1] instanceof GpuTextureView view && nativeObjects[2] instanceof GpuSampler sampler
                            && !texture.isClosed() && !view.isClosed() && preparable(available)
                            && view.texture() == texture && view.getWidth(0) == available.stamp.width()
                            && view.getHeight(0) == available.stamp.height()) {
                        borrowedDepth = new DepthHandle<>(currentFrame(), available.matrix, texture, view, sampler);
                        return new Status(true, "distanthorizons", "dh-blaze-depth", blocks, true, reverse, zeroOne, "");
                    }
                }
                return new Status(true, "distanthorizons", "dh-depth-pending", blocks, false, reverse, zeroOne,
                        "Waiting for DH's current depth texture and projection.");
            }
            return new Status(true, "distanthorizons", "dh-opengl-external-depth", blocks, false, reverse, zeroOne,
                    "DH's direct OpenGL renderer has no backend-neutral texture view; DH 3.3.4 requires its Blaze3D renderer with Iris absent for backend-neutral depth integration.");
        }
    }
}
