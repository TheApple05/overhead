package dev.overhead.qa;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Exact-build QA diagnostics only. Never packaged with the production mod. */
public final class VoxyInitializationProbe {
    private VoxyInitializationProbe() { }

    /** Call before constructing the isolated test world, after Minecraft's renderer has initialized. */
    public static Map<String, Object> beforeWorld(ClientGameTestContext context) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (!FabricLoader.getInstance().isModLoaded("voxy")) return result;
        context.runOnClient(client -> {
            try {
                String backend = RenderSystem.getDevice().getDeviceInfo().backendName();
                result.put("backend", backend);
                Class<?> common = Class.forName("me.cortex.voxy.commonImpl.VoxyCommon");
                boolean before = (boolean) common.getMethod("isAvailable").invoke(null);
                result.put("availableBefore", before);
                result.put("normalInitializationInvokedByQa", false);
                if (backend.toLowerCase(Locale.ROOT).contains("opengl")) {
                    Class<?> gl = Class.forName("org.lwjgl.opengl.GL");
                    Object capabilities = gl.getMethod("getCapabilities").invoke(null);
                    for (String flag : new String[]{"OpenGL33", "OpenGL43", "OpenGL46", "GL_ARB_compute_shader", "GL_ARB_indirect_parameters"})
                        result.put(flag, capabilities.getClass().getField(flag).getBoolean(capabilities));
                    for (String pointer : new String[]{"glDispatchComputeIndirect", "glMultiDrawElementsIndirectCountARB"})
                        result.put(pointer + "Present", capabilities.getClass().getField(pointer).getLong(capabilities) != 0);
                    result.put("glVersion", Class.forName("org.lwjgl.opengl.GL11C").getMethod("glGetString", int.class).invoke(null, 0x1F02));
                    if (!before) {
                        // Use the mod's normal capability checks; never manufacture a factory or force its flags.
                        Class.forName("me.cortex.voxy.client.VoxyClient").getMethod("initVoxyClient").invoke(null);
                        result.put("normalInitializationInvokedByQa", true);
                    }
                }
                boolean after = (boolean) common.getMethod("isAvailable").invoke(null);
                result.put("availableAfter", after);
                LoggerFactory.getLogger("Overhead/QA").info("Voxy initialization diagnostics: {}", result);
                if (!after) throw new IllegalStateException("Voxy capability initialization remains unavailable: " + result);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot inspect exact-build Voxy initialization", failure);
            }
        });
        return Map.copyOf(result);
    }
}
