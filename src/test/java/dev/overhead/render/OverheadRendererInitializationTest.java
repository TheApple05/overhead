package dev.overhead.render;

import dev.overhead.scene.SceneSnapshot;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import net.minecraft.client.renderer.RenderPipelines;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OverheadRendererInitializationTest {
    @Test void allPipelineAndShaderIdentifiersInitializeWithoutAGpu() {
        // Exercises static RenderTypes and every native OIT pipeline, which geometry-only tests do
        // not touch. The String pipeline overload forces minecraft:, so custom IDs must be explicit.
        assertDoesNotThrow(() -> {
            try (var renderer = new OverheadRenderer(() -> SceneSnapshot.empty(0))) {
                renderer.setEnvironmentSupplier(java.util.List::of);
            }
        });
        var pipelines = RenderPipelines.requiredPipelines().stream()
                .filter(p -> p.getLocation().getNamespace().equals("overhead")).toList();
        assertEquals(5, pipelines.size(), "Every shader variant must be precompiled during client resource reload");
        assertTrue(pipelines.stream().flatMap(p -> p.getShaders().values().stream())
                .allMatch(id -> id.getNamespace().equals("overhead")));
        var transmittance = pipelines.stream().filter(p -> p.getLocation().getPath().endsWith("_transmittance"))
                .findFirst().orElseThrow();
        assertTrue(transmittance.getColorTargetStates().stream()
                .allMatch(target -> target.blendFunction().orElseThrow().equals(BlendFunction.ADDITIVE)),
                "OIT attachment state must not inherit classic alpha blending");
    }
}
