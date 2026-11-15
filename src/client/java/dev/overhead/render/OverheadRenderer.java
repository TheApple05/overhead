package dev.overhead.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.overhead.config.AtmosphereOwner;
import dev.overhead.scene.SceneSnapshot;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import org.joml.Matrix4f;

import java.util.List;
import java.util.function.Supplier;

/**
 * Backend-neutral 26.3 rendering. Extraction freezes all geometry on the level's render state;
 * drawing never reads the client world or simulation. Minecraft's staged buffers own GPU lifetime.
 */
public final class OverheadRenderer implements AutoCloseable {
    private static final Identifier MATERIALS = Identifier.fromNamespaceAndPath("overhead", "textures/misc/materials.png");
    private static final VertexFormat MATERIAL_VERTEX = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT).addAttribute("Color", GpuFormat.RGBA8_UNORM)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT).build();
    private static final IrisCompat IRIS = IrisCompat.discover();
    private static volatile FrameState frameState;
    private static volatile IrisCompat.State frameIris;
    private static volatile RenderCapabilities capabilities = RenderCapabilities.from(0, "", IrisCompat.INACTIVE, LodCompat.status(), false);
    private static boolean lifecycleRegistered;
    private final RenderStateDataKey<PreparedFrame> frame = RenderStateDataKey.create(() -> "overhead:frame");
    private static final RenderType BIRDS = RenderType.create("overhead_birds",
            RenderSetup.builder(RenderPipelines.register(pipeline("birds", true).build()))
                    .withTexture("Sampler0", MATERIALS).createRenderSetup());
    private static final RenderType ATMOSPHERE = RenderType.create("overhead_atmosphere",
            RenderSetup.builder(RenderPipelines.register(pipeline("atmosphere", false).build()))
                    .withTexture("Sampler0", MATERIALS)
                    // OIT owns the attachment formats and blend functions for its three phases.
                    // Unlike most builder properties, snippet color targets fill only empty slots.
                    .setOitPipelines(RenderPipelines.register(OitPipelineSet.builder("overhead_atmosphere",
                                    pipeline("atmosphere", false).withUnusedColorTargetState(0))
                            .withDepthBoundsModifier(b -> b.withLocation(id("pipeline/atmosphere_depth_bounds")))
                            .withTransmittanceModifier(b -> b.withLocation(id("pipeline/atmosphere_transmittance")))
                            .withAccumulateModifier(b -> b.withLocation(id("pipeline/atmosphere_accumulate")))
                            .build()))
                    .createRenderSetup());
    private final Supplier<SceneSnapshot> sceneSupplier;
    private final Supplier<AtmosphereOwner> atmosphereOwnerSupplier;
    private Supplier<List<AmbientQuad>> environmentSupplier = List::of;
    private Supplier<AmbientSceneSnapshot> ambientSnapshotSupplier;
    private static volatile AmbientSceneSnapshot.FrameCounters ambientCounters = AmbientSceneSnapshot.FrameCounters.EMPTY;
    private static volatile FrameMaterialPolicy materialPolicy = FrameMaterialPolicy.DEFAULT;
    private volatile boolean closed;
    private boolean registered;

    public OverheadRenderer(Supplier<SceneSnapshot> sceneSupplier) { this(sceneSupplier, () -> AtmosphereOwner.AUTO); }
    public OverheadRenderer(Supplier<SceneSnapshot> sceneSupplier, Supplier<AtmosphereOwner> atmosphereOwnerSupplier) {
        this.sceneSupplier = sceneSupplier;
        this.atmosphereOwnerSupplier = atmosphereOwnerSupplier == null ? () -> AtmosphereOwner.AUTO : atmosphereOwnerSupplier;
    }

    public void setEnvironmentSupplier(Supplier<List<AmbientQuad>> supplier) {
        environmentSupplier = supplier == null ? List::of : supplier;
        ambientSnapshotSupplier = null;
    }

    /** Optional grouped publications; historical list-only fixture renderers retain their path. */
    public void setAmbientSnapshotSupplier(Supplier<AmbientSceneSnapshot> supplier) { ambientSnapshotSupplier = supplier; }
    public static AmbientSceneSnapshot.FrameCounters ambientExtractionCounters() { return ambientCounters; }

    private static RenderPipeline.Builder pipeline(String name, boolean depthWrite) {
        return pipeline(name, depthWrite, true);
    }
    private static RenderPipeline.Builder pipeline(String name, boolean depthWrite, boolean textured) {
        var builder = RenderPipeline.builder()
                .withLocation(id("pipeline/" + name))
                .withVertexShader(id("core/ambient"))
                .withFragmentShader(id("core/ambient"))
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.FOG)
                .withVertexBinding(0, textured ? MATERIAL_VERTEX : DefaultVertexFormat.POSITION_COLOR)
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withCull(false)
                // 26.3 uses reverse Z, unlike the old Blaze3D renderer.
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, depthWrite))
                .withColorTargetState(depthWrite ? ColorTargetState.DEFAULT
                        : new ColorTargetState(BlendFunction.TRANSLUCENT));
        if (textured) builder.withBindGroupLayout(BindGroupLayouts.SAMPLER0);
        if (depthWrite) builder.withShaderDefine("DITHER_FADE");
        return builder;
    }

    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath("overhead", path); }

    /** Optional LOD variants are absent from a normal installation's pipeline registry. */
    private static final class LodRenderTypes {
        private static final VertexFormat DEPTH_VERTEX = VertexFormat.builder(0)
                .addAttribute("Position", GpuFormat.RGB32_FLOAT).addAttribute("Color", GpuFormat.RGBA8_UNORM)
                .addAttribute("UV0", GpuFormat.RG32_FLOAT).addAttribute("UV3", GpuFormat.RG32_FLOAT).build();
        private static final BindGroupLayout DEPTH_LAYOUT = BindGroupLayout.builder()
                .withUniform("OverheadLodDepth", UniformType.COMBINED_IMAGE_SAMPLER).build();
        private static final RenderType[] BIRDS = new RenderType[5];
        private static final RenderType[] ATMOSPHERE = new RenderType[5];
        static {
            for (int index = 0; index < 5; index++) {
                BIRDS[index] = create(index, true);
                ATMOSPHERE[index] = create(index, false);
            }
        }
        private static RenderPipeline.Builder builder(String name, int variant, boolean depthWrite) {
            var builder = pipeline(name, depthWrite).withShaderDefine("LOD_SKY");
            if (variant > 0) {
                builder.withShaderDefine("DH_LOD_DEPTH").withVertexBinding(0, DEPTH_VERTEX)
                        .withBindGroupLayout(DEPTH_LAYOUT);
                if (((variant - 1) & 1) != 0) builder.withShaderDefine("DH_REVERSE_Z");
                if (((variant - 1) & 2) != 0) builder.withShaderDefine("DH_ZERO_TO_ONE");
            }
            return builder;
        }
        private static RenderType create(int variant, boolean depthWrite) {
            String name = "lod/" + (depthWrite ? "birds_" : "atmosphere_") + variant;
            var setup = RenderSetup.builder(RenderPipelines.register(builder(name, variant, depthWrite).build()))
                    .withTexture("Sampler0", MATERIALS);
            if (variant > 0) setup.withTexture("OverheadLodDepth", LodCompat.DEPTH_TEXTURE);
            if (!depthWrite) setup.setOitPipelines(RenderPipelines.register(
                    OitPipelineSet.builder("overhead_" + name, builder(name, variant, false).withUnusedColorTargetState(0))
                            .withDepthBoundsModifier(b -> b.withLocation(id("pipeline/" + name + "_depth_bounds")))
                            .withTransmittanceModifier(b -> b.withLocation(id("pipeline/" + name + "_transmittance")))
                            .withAccumulateModifier(b -> b.withLocation(id("pipeline/" + name + "_accumulate")))
                            .build()));
            return RenderType.create("overhead_" + name, setup.createRenderSetup());
        }
        private static void initialize() { }
        private static int variant(LodCompat.Status status) {
            return status.depthPath().equals("dh-blaze-depth")
                    ? 1 + (status.reverseZ() ? 1 : 0) + (status.zeroToOne() ? 2 : 0) : 0;
        }
    }

    /** Registered before the first resource compilation, but loaded only when Iris is installed. */
    private static final class IrisRenderTypes {
        private static final RenderType BIRDS_REVERSE = create("birds_reverse", true, true);
        private static final RenderType BIRDS_FORWARD = create("birds_forward", true, false);
        private static final RenderType ATMOSPHERE_REVERSE = create("atmosphere_reverse", false, true);
        private static final RenderType ATMOSPHERE_FORWARD = create("atmosphere_forward", false, false);
        private static final RenderType KAPPA_BIRDS_REVERSE = create("kappa53_birds_reverse", true, true, true);
        private static final RenderType KAPPA_BIRDS_FORWARD = create("kappa53_birds_forward", true, false, true);
        private static final RenderType KAPPA_ATMOSPHERE_REVERSE = create("kappa53_atmosphere_reverse", false, true, true);
        private static final RenderType KAPPA_ATMOSPHERE_FORWARD = create("kappa53_atmosphere_forward", false, false, true);
        private static final RenderType CORE_REVERSE = create("core_reverse", false, true, false, true);
        private static final RenderType CORE_FORWARD = create("core_forward", false, false, false, true);

        private static RenderType create(String name, boolean depthWrite, boolean reverseZ) {
            return create(name, depthWrite, reverseZ, false);
        }
        private static RenderType create(String name, boolean depthWrite, boolean reverseZ, boolean particles) {
            return create(name, depthWrite, reverseZ, particles, false);
        }
        private static RenderType create(String name, boolean depthWrite, boolean reverseZ, boolean particles, boolean emission) {
            RenderPipeline renderPipeline = RenderPipelines.register(pipeline("iris/" + name, depthWrite, false)
                    .withVertexShader(Identifier.withDefaultNamespace(particles ? "core/particle" : "core/entity"))
                    .withFragmentShader(Identifier.withDefaultNamespace(particles ? "core/particle" : "core/entity"))
                    .withShaderDefine("NO_CARDINAL_LIGHTING")
                    .withBindGroupLayout(particles ? BindGroupLayouts.SAMPLER0_SAMPLER2 : BindGroupLayouts.SAMPLER0_SAMPLER1_SAMPLER2)
                    .withVertexBinding(0, particles ? DefaultVertexFormat.PARTICLE : DefaultVertexFormat.ENTITY)
                    .withDepthStencilState(new DepthStencilState(reverseZ
                            ? CompareOp.GREATER_THAN_OR_EQUAL : CompareOp.LESS_THAN_OR_EQUAL, depthWrite))
                    // The shader pack receives a complete forward translucent-entity vertex layout.
                    // Alpha blending preserves arrival fades when our dither shader is replaced.
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build());
            if (emission) IRIS.assignEmission(renderPipeline);
            else IRIS.assign(renderPipeline, particles);
            var setup = RenderSetup.builder(renderPipeline).useLightmap()
                    .withTexture("Sampler0", MATERIALS);
            if (!particles) setup.useOverlay();
            return RenderType.create("overhead_iris_" + name, setup.createRenderSetup());
        }

        private static void initialize() {
            // TextureManager is not initialized during Fabric client entrypoints. RenderSetup's
            // texture lookup loads this shared resource on first use and owns reload/cleanup.
        }
    }

    public void register() {
        if (registered) return;
        registered = true;
        registerLifecycle();
        if (IRIS != null) IrisRenderTypes.initialize();
        if (LodCompat.installed()) LodRenderTypes.initialize();
        LevelExtractionEvents.END_EXTRACTION.register(context -> {
            if (closed) return;
            if (IRIS != null && IRIS.shadowPass()) return;
            var camera = context.levelState().cameraRenderState;
            if (camera == null || !camera.initialized) return;
            SceneSnapshot snapshot = sceneSupplier.get();
            if (snapshot == null) return;
            FrameState state = currentFrameState();
            if (!RenderRangePolicy.mainPassAllowed(state.iris.shadowPass(), state.iris.available())) return;
            ((FabricRenderState) context.levelState()).setData(frame, null);
            RenderRangePolicy rangePolicy = state.capabilities.rangePolicy();
            FrameMaterialPolicy presentation = FrameMaterialPolicy.resolve(atmosphereOwnerSupplier.get(),
                    state.iris.active(), state.iris.photon14(), state.iris.emissionReady(), state.iris.emissionLimitation());
            // All geometry is camera-relative only after subtracting double-precision world positions.
            AmbientSceneSnapshot ambient = ambientSnapshotSupplier == null ? null : ambientSnapshotSupplier.get();
            SceneGeometry geometry;
            if (ambient == null) {
                geometry = SceneGeometry.extractWithinRange(snapshot, List.copyOf(environmentSupplier.get()),
                        camera, context.levelState().worldPartialTicks, context.levelState().skyRenderState.starBrightness, rangePolicy);
                ambientCounters = AmbientSceneSnapshot.FrameCounters.EMPTY;
            } else {
                var extracted = presentation.retainShaderRoles()
                        ? SceneGeometry.extractSnapshotWithShaderRolesWithinRange(snapshot, ambient, net.minecraft.client.Minecraft.getInstance().level,
                            camera, context.levelState().worldPartialTicks, context.levelState().skyRenderState.starBrightness, rangePolicy)
                        : SceneGeometry.extractSnapshotWithinRange(snapshot, ambient, net.minecraft.client.Minecraft.getInstance().level,
                            camera, context.levelState().worldPartialTicks, context.levelState().skyRenderState.starBrightness, rangePolicy);
                geometry = extracted.geometry(); ambientCounters = extracted.counters();
            }
            materialPolicy = presentation;
            ((FabricRenderState) context.levelState()).setData(frame, new PreparedFrame(geometry, state, presentation));
        });
        LevelRenderEvents.COLLECT_SUBMITS.register(this::submit);
    }

    /** Used by native validation reports; does not change the selected shader pack. */
    public static String activeRenderPath() {
        return switch (capabilities.shaderRoute()) {
            case NONE -> "vanilla-native";
            case KAPPA_53_PARTICLES -> "iris-kappa53-particles-translucent";
            case ENTITIES -> "iris-entities-translucent";
            case UNAVAILABLE -> "iris-api-pending";
        };
    }

    public static LodCompat.Status lodStatus() { return LodCompat.status(); }

    /** Read-only atmosphere ownership query; does not overwrite saved effect preferences. */
    public static boolean shaderPackInUse() { return IRIS != null && IRIS.packInUse(); }

    public static RenderCapabilities renderCapabilities() { return capabilities; }
    /** Last extraction's effective policy; filename recognition is not shader certification. */
    public static FrameMaterialPolicy frameMaterialPolicy() { return materialPolicy; }

    /** Called once per actual game frame, before optional LOD rendering publishes its projection. */
    public static void beginRenderFrame() {
        // Resolve the pass state once before extraction. A failed API probe must still
        // advance the epoch, even if its fail-closed shadow flag is true. Recovery later
        // in this frame cannot reuse the preceding frame's capabilities.
        IrisCompat.State iris = IRIS == null ? IrisCompat.INACTIVE : IRIS.state();
        if (!RenderRangePolicy.beginsMainEpoch(iris.shadowPass(), iris.available())) return;
        LodCompat.beginFrame();
        frameState = null;
        frameIris = iris;
    }

    public static void invalidateRenderState() {
        clearExtractionScratch();
        LodCompat.invalidate();
        frameState = null;
        frameIris = null;
        if (IRIS != null) IRIS.invalidate();
    }

    /** Queue scratch owns no submitted buffers; an active extraction defers its cleanup. */
    public static void clearExtractionScratch() { SceneGeometry.invalidateExtractionScratch(); }

    private static synchronized void registerLifecycle() {
        if (lifecycleRegistered) return;
        lifecycleRegistered = true;
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(id("render_capabilities"), new SimpleReloadListener<Boolean>() {
            @Override protected Boolean prepare(PreparableReloadListener.SharedState state) {
                invalidateRenderState();
                return true;
            }
            @Override protected void apply(Boolean ignored, PreparableReloadListener.SharedState state) { invalidateRenderState(); }
        });
    }

    private static FrameState currentFrameState() {
        RenderFrameStamp stamp = LodCompat.currentFrame();
        FrameState current = frameState;
        if (current != null && current.stamp != null && current.stamp.matches(stamp)) return current;
        IrisCompat.State iris = frameIris;
        if (iris == null) iris = IRIS == null ? IrisCompat.INACTIVE : IRIS.state();
        // A shadow camera can be visited before the main camera in this same frame. Do not let
        // its projection or depth convention become the cached main-camera capabilities.
        if (iris.shadowPass() && iris.available()) return new FrameState(stamp, iris, LodCompat.status(), null, false, capabilities);
        LodCompat.Status lod = LodCompat.inspect(iris.active());
        var depth = !iris.active() && lod.depthPath().equals("dh-blaze-depth") ? LodCompat.depthHandle() : null;
        boolean extended = !iris.active() && lod.nativeExtendedSky()
                && (!lod.depthPath().equals("dh-blaze-depth") || depth != null);
        var client = net.minecraft.client.Minecraft.getInstance();
        RenderCapabilities resolved = RenderCapabilities.from(LodCompat.frameNumber(), RenderSystem.getBackendDescription(),
                iris, lod, extended, LodCompat.installed(), client.options.getEffectiveRenderDistance());
        current = new FrameState(stamp, iris, lod, depth, resolved.extendedDepth(), resolved);
        capabilities = resolved;
        frameState = current;
        return current;
    }

    private record FrameState(RenderFrameStamp stamp, IrisCompat.State iris, LodCompat.Status lod,
                              DepthHandle<com.mojang.renderpearl.api.textures.GpuTexture,
                                      com.mojang.renderpearl.api.textures.GpuTextureView,
                                      com.mojang.renderpearl.api.textures.GpuSampler> depth, boolean extended, RenderCapabilities capabilities) { }

    private record PreparedFrame(SceneGeometry geometry, FrameState state, FrameMaterialPolicy materialPolicy) { }

    private static boolean stillUsable(FrameState state) {
        boolean sameFrame = state.stamp != null && state.stamp.matches(LodCompat.currentFrame());
        return RenderRangePolicy.maySubmit(sameFrame, state.extended,
                state.depth == null || LodCompat.usable(state.depth));
    }

    private void submit(LevelRenderContext context) {
        if (closed) return;
        if (IRIS != null && IRIS.shadowPass()) return;
        PreparedFrame prepared = ((FabricRenderState) context.levelState()).getData(frame);
        if (prepared == null) return;
        FrameState state = prepared.state;
        // Do not turn a distant extraction into ordinary-depth geometry after a resize,
        // reload, world change or invalidated borrowed handle. The next extraction is bounded.
        if (!stillUsable(state)) return;
        IrisCompat.State iris = state.iris;
        // Scenery is camera-relative at this stage and must never enter a shadow camera's pass.
        if (!RenderRangePolicy.mainPassAllowed(iris.shadowPass(), iris.available())) return;
        boolean shaderPack = iris.active();
        LodCompat.Status lod = state.lod;
        var borrowedDepth = state.depth;
        Matrix4f lodTransform = borrowedDepth == null ? null
                : borrowedDepth.transform(context.levelState().cameraRenderState.viewRotationMatrix);
        boolean extendedSky = state.extended && (borrowedDepth == null || LodCompat.usable(borrowedDepth));
        if (!extendedSky) lodTransform = null;
        final Matrix4f depthTransform = lodTransform;
        int lodVariant = extendedSky ? LodRenderTypes.variant(lod) : 0;
        RenderType birds = shaderPack
                ? (iris.particles()
                    ? (iris.reverseZ() ? IrisRenderTypes.KAPPA_BIRDS_REVERSE : IrisRenderTypes.KAPPA_BIRDS_FORWARD)
                    : (iris.reverseZ() ? IrisRenderTypes.BIRDS_REVERSE : IrisRenderTypes.BIRDS_FORWARD))
                : extendedSky ? LodRenderTypes.BIRDS[lodVariant] : BIRDS;
        RenderType atmosphere = shaderPack
                ? (iris.particles()
                    ? (iris.reverseZ() ? IrisRenderTypes.KAPPA_ATMOSPHERE_REVERSE : IrisRenderTypes.KAPPA_ATMOSPHERE_FORWARD)
                    : (iris.reverseZ() ? IrisRenderTypes.ATMOSPHERE_REVERSE : IrisRenderTypes.ATMOSPHERE_FORWARD))
                : extendedSky ? LodRenderTypes.ATMOSPHERE[lodVariant] : ATMOSPHERE;
        SceneGeometry geometry = prepared.geometry;
        if (prepared.materialPolicy.selectedEmission()) {
            submitSelected(context, prepared, birds, atmosphere, shaderPack, iris.particles(), depthTransform);
            return;
        }
        if (geometry.solid().vertexCount() > 0) {
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), birds,
                    (pose, vertices) -> {
                        if (!stillUsable(state)) return;
                        if (shaderPack && iris.particles()) geometry.solid().emitIrisParticle(vertices);
                        else if (shaderPack) geometry.solid().emitIrisEntity(vertices);
                        else if (depthTransform != null) geometry.solid().emitLod(vertices, depthTransform);
                        else geometry.solid().emit(vertices);
                    });
        }
        if (geometry.translucent().vertexCount() > 0) {
            // Custom geometry participates in classic translucent rendering before clouds, and all
            // three native OIT phases when improved transparency is enabled. No framebuffer hacks.
            context.submitNodeCollector().submitCustomGeometry(context.poseStack(), atmosphere,
                    (pose, vertices) -> {
                        if (!stillUsable(state)) return;
                        if (shaderPack && iris.particles()) geometry.translucent().emitIrisParticle(vertices);
                        else if (shaderPack) geometry.translucent().emitIrisEntity(vertices);
                        else if (depthTransform != null) geometry.translucent().emitLod(vertices, depthTransform);
                        else geometry.translucent().emit(vertices);
                    });
        }
        if (geometry.surface().vertexCount() > 0) {
            // Surface foam must composite after translucent water. The native phase also
            // participates in all OIT stages; its depth test still hides solid obstructions.
            net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer draw = (pose, vertices) -> {
                if (!stillUsable(state)) return;
                if (shaderPack && iris.particles()) geometry.surface().emitIrisParticle(vertices);
                else if (shaderPack) geometry.surface().emitIrisEntity(vertices);
                else if (depthTransform != null) geometry.surface().emitLod(vertices, depthTransform);
                else geometry.surface().emit(vertices);
            };
            var collector = context.submitNodeCollector().order(0);
            if (collector instanceof SubmitNodeCollection collection) {
                collection.afterTerrain.submit(new CustomFeatureRenderer.Submit(context.poseStack().last().copy(), atmosphere, draw));
            } else context.submitNodeCollector().submitCustomGeometry(context.poseStack(), atmosphere, draw);
        }
    }

    /** Role partitioning is presentation only. Original source/output budgets and sorting are final. */
    private static void submitSelected(LevelRenderContext context, PreparedFrame prepared, RenderType birds,
                                       RenderType atmosphere, boolean shaders, boolean particles, Matrix4f depthTransform) {
        FrameMaterialPolicy policy = prepared.materialPolicy;
        RenderType emission = policy.emissiveCores()
                ? (prepared.state.iris.reverseZ() ? IrisRenderTypes.CORE_REVERSE : IrisRenderTypes.CORE_FORWARD) : null;
        submitSelectedPhase(context, prepared.geometry.solid(), prepared.state, birds, emission,
                shaders, particles, depthTransform, policy, false);
        submitSelectedPhase(context, prepared.geometry.translucent(), prepared.state, atmosphere, emission,
                shaders, particles, depthTransform, policy, false);
        submitSelectedPhase(context, prepared.geometry.surface(), prepared.state, atmosphere, emission,
                shaders, particles, depthTransform, policy, true);
    }

    private static void submitSelectedPhase(LevelRenderContext context, SceneGeometry.Packed geometry, FrameState state,
                                            RenderType ordinary, RenderType emission, boolean shaders, boolean particles,
                                            Matrix4f depthTransform, FrameMaterialPolicy policy, boolean afterTerrain) {
        if (geometry.selectedVertexCount(policy.ordinaryMask()) > 0) {
            var draw = shaders && !particles && policy.bodyBlockLightFloor() > 0
                    ? selectedBodyDraw(geometry, state, policy.ordinaryMask(), policy.bodyBlockLightFloor())
                    : selectedDraw(geometry, state, shaders, particles, depthTransform, policy.ordinaryMask());
            submitSelectedDraw(context, ordinary, draw, afterTerrain);
        }
        if (emission != null && geometry.selectedVertexCount(policy.emissionMask()) > 0)
            submitSelectedDraw(context, emission, selectedDraw(geometry, state, true, false,
                    null, policy.emissionMask()), afterTerrain);
        // Separate ordinary/core callbacks necessarily change translucent compositing order.
        // Natural-scene visual validation is required; source role routing is not that evidence.
    }

    private static net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer selectedDraw(
            SceneGeometry.Packed geometry, FrameState state, boolean shaders, boolean particles,
            Matrix4f depthTransform, int roleMask) {
        return (pose, vertices) -> {
            if (!stillUsable(state)) return;
            if (shaders && particles) geometry.emitIrisParticleSelected(vertices, roleMask);
            else if (shaders) geometry.emitIrisEntitySelected(vertices, roleMask);
            else if (depthTransform != null) geometry.emitLodSelected(vertices, depthTransform, roleMask);
            else geometry.emitNativeSelected(vertices, roleMask);
        };
    }

    /** The floor and route belong to this extraction; callbacks read no settings or pack state. */
    private static net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer selectedBodyDraw(
            SceneGeometry.Packed geometry, FrameState state, int roleMask, int bodyBlockLightFloor) {
        return (pose, vertices) -> {
            if (!stillUsable(state)) return;
            geometry.emitIrisEntitySelectedBodyLit(vertices, roleMask, bodyBlockLightFloor);
        };
    }

    private static void submitSelectedDraw(LevelRenderContext context, RenderType type,
            net.minecraft.client.renderer.SubmitNodeCollector.CustomGeometryRenderer draw, boolean afterTerrain) {
        if (afterTerrain && context.submitNodeCollector().order(0) instanceof SubmitNodeCollection collection)
            collection.afterTerrain.submit(new CustomFeatureRenderer.Submit(context.poseStack().last().copy(), type, draw));
        else context.submitNodeCollector().submitCustomGeometry(context.poseStack(), type, draw);
    }

    /** Event registrations are global; closed instances deliberately become no-ops. */
    @Override public void close() { closed = true; environmentSupplier = List::of; ambientSnapshotSupplier = null; clearExtractionScratch(); }
}
