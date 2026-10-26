package dev.overhead.render;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;

/** Optional, read-only LOD integration. Never loads terrain or changes another mod's settings. */
public final class LodCompat {
    static final Identifier DEPTH_TEXTURE = Identifier.fromNamespaceAndPath("overhead", "runtime/dh_depth");
    private static final Status NONE = new Status(false, "none", "native-terrain", 0, false, true, true, "");
    private static final Access VOXY = discover("voxy", VoxyAccess::new);
    private static final Access DH = discover("distanthorizons", DhAccess::new);
    private static volatile Status lastStatus = NONE;
    private static volatile Projection projection;
    private static volatile BorrowedDepth borrowedDepth;
    private static volatile Object textureManager;
    private static volatile ProjectionReader projectionReader;
    private static boolean projectionWarning;

    private LodCompat() { }

    /** State of the most recently inspected render path; it does not claim a visual test passed. */
    public record Status(boolean active, String provider, String depthPath, int distanceBlocks,
                         boolean nativeExtendedSky, boolean reverseZ, boolean zeroToOne,
                         String limitation) { }

    public static Status status() { return lastStatus; }
    static boolean installed() { return VOXY != null || DH != null; }

    static Status inspect(boolean shaderPack) {
        var client = Minecraft.getInstance();
        if (client.level == null) {
            projection = null;
            borrowedDepth = null;
            return lastStatus = NONE;
        }
        Status voxy = VOXY == null ? NONE : VOXY.read(shaderPack);
        Status dh = DH == null ? NONE : DH.read(shaderPack);
        if (voxy.active && dh.active) {
            return lastStatus = new Status(true, "voxy+distanthorizons", "unverified-combined", 0,
                    false, true, true, "Simultaneous LOD renderers are not an established depth composition path.");
        }
        Status selected = dh.active ? dh : voxy;
        if (selected.depthPath.equals("dh-blaze-depth") && textureManager != client.getTextureManager()) {
            client.getTextureManager().register(DEPTH_TEXTURE, new DepthTexture());
            textureManager = client.getTextureManager();
        }
        return lastStatus = selected;
    }

    /** Called by the optional DH 7.x parameter observer; copies values because DH reuses its object. */
    public static void captureDhProjection(Object params) {
        if (DH == null) return;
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
            var client = Minecraft.getInstance();
            if (client != null && client.level != null)
                projection = new Projection(copy, client.level, System.nanoTime());
        } catch (ReflectiveOperationException | LinkageError error) {
            if (!projectionWarning) LoggerFactory.getLogger("Overhead/LOD").warn("DH projection observer is unavailable", error);
            projectionWarning = true;
        }
    }

    static Matrix4f depthTransform(Matrix4fc cameraRotation) {
        Projection current = projection;
        if (!fresh(current)) return null;
        return new Matrix4f(current.matrix).mul(cameraRotation);
    }

    static Matrix4f fromRowMajor(float[] values) {
        if (values.length != 16) throw new IllegalArgumentException("A projection needs 16 values");
        return new Matrix4f().set(values).transpose();
    }

    private static boolean fresh(Projection value) {
        return value != null && value.level == Minecraft.getInstance().level
                && System.nanoTime() - value.capturedNanos < 500_000_000L;
    }

    private record Projection(Matrix4f matrix, Object level, long capturedNanos) { }
    private record BorrowedDepth(GpuTexture texture, GpuTextureView view, GpuSampler sampler) { }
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
        private BorrowedDepth last = borrowedDepth;
        private BorrowedDepth current() {
            BorrowedDepth value = borrowedDepth;
            if (value != null) last = value;
            return last;
        }
        @Override public GpuTexture getTexture() { return current().texture; }
        @Override public GpuTextureView getTextureView() { return current().view; }
        @Override public GpuSampler getSampler() { return current().sampler; }
        @Override public void close() { /* Never close another renderer's GPU resources. */ }
    }

    // Resolve signatures without running another mod's static initialization during our entrypoint.
    private static Class<?> optionalClass(String name) throws ClassNotFoundException {
        return Class.forName(name, false, LodCompat.class.getClassLoader());
    }

    private interface Factory { Access create() throws ReflectiveOperationException; }
    private static Access discover(String id, Factory factory) {
        if (!FabricLoader.getInstance().isModLoaded(id)) return null;
        try { return factory.create(); }
        catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            LoggerFactory.getLogger("Overhead/LOD").warn("Optional {} render API is unavailable", id, error);
            return null;
        }
    }

    private abstract static class Access {
        private boolean failed;
        final Status read(boolean shaderPack) {
            if (failed) return NONE;
            try { return inspect(shaderPack); }
            catch (InvocationTargetException error) {
                // DH publishes its API before selecting a renderer during startup/reload.
                if (error.getCause() instanceof IllegalStateException) return NONE;
                failed = true;
                LoggerFactory.getLogger("Overhead/LOD").warn("Optional LOD render inspection failed", error);
                return NONE;
            }
            catch (ReflectiveOperationException | LinkageError | ClassCastException error) {
                failed = true;
                LoggerFactory.getLogger("Overhead/LOD").warn("Optional LOD render inspection failed", error);
                return NONE;
            }
        }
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
                    if (nativeObjects.length >= 3 && nativeObjects[0] instanceof GpuTexture texture
                            && nativeObjects[1] instanceof GpuTextureView view && nativeObjects[2] instanceof GpuSampler sampler
                            && !texture.isClosed() && !view.isClosed() && fresh(projection)) {
                        borrowedDepth = new BorrowedDepth(texture, view, sampler);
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
