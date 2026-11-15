package dev.overhead;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.overhead.config.ConfigStore;
import dev.overhead.config.OverheadSettingsScreen;
import dev.overhead.cloud.CloudControl;
import dev.overhead.cloud.CloudLayers;
import dev.overhead.environment.EnvironmentEffects;
import dev.overhead.environment.EnchantedBookEffects;
import dev.overhead.arrow.ArrowVisuals;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.render.KappaParticleCompat;
import dev.overhead.scene.*;
import dev.overhead.water.DepthWaterTint;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.AmbientSceneSnapshot;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.*;

/** Client-only orchestration. All scene objects and sound playback remain local. */
public final class OverheadClient implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("Overhead");
    private static ConfigStore config;
    private static OverheadClient instance;
    private final SceneManager scene = new SceneManager(System.nanoTime());
    private final EnvironmentEffects environment = new EnvironmentEffects();
    private final CloudLayers clouds = new CloudLayers();
    private final EnchantedBookEffects books = new EnchantedBookEffects();
    private volatile List<AmbientQuad> scenery = List.of();
    private volatile AmbientSceneSnapshot ambientSnapshot = AmbientSceneSnapshot.empty(0);
    private final AmbientSceneSnapshot.CloudCache cloudGroups = new AmbientSceneSnapshot.CloudCache();
    private long sceneryGeneration;
    private ClientLevel lastLevel;
    private Vec3d lastCamera;
    private long ticks, tickNanos;
    private long lastTickNanos;
    private boolean openSettings;

    public static ConfigStore config() { return config; }
    /** Client-tick diagnostics for the running scene, including natural ocean coverage. */
    public static EnvironmentEffects currentEnvironment() { return instance == null ? null : instance.environment; }
    public static EnchantedBookEffects currentBooks() { return instance == null ? null : instance.books; }
    public static List<AmbientQuad> currentScenery() { return instance == null ? List.of() : instance.scenery; }
    public static AmbientSceneSnapshot currentAmbientSnapshot() { return instance == null ? null : instance.ambientSnapshot; }
    public static long lastSimulationNanos() { return instance == null ? 0 : instance.lastTickNanos; }

    @Override public void onInitializeClient() {
        instance = this;
        config = new ConfigStore(FabricLoader.getInstance().getConfigDir().resolve("overhead.json"));
        config.load();
        DepthWaterTint.configure(config.expanded().depthWaterTint() && !externalAtmosphere(config.expanded()), config.expanded().depthWaterStrength());
        if (config.lastError() != null) LOGGER.warn(config.lastError());
        KappaParticleCompat.initialize();
        ArrowVisuals.initialize();
        OverheadRenderer renderer = new OverheadRenderer(scene::snapshot, () -> config.expanded().atmosphereOwner());
        renderer.setEnvironmentSupplier(() -> scenery);
        renderer.setAmbientSnapshotSupplier(() -> ambientSnapshot);
        renderer.register();
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> renderer.close());
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        registerCommands();
        LOGGER.info("Overhead initialized: local ambient sky, water, weather and wildlife scenery");
    }

    private void tick(Minecraft mc) {
        var waterOptions = config.expanded();
        if (DepthWaterTint.configure(waterOptions.depthWaterTint() && !externalAtmosphere(waterOptions), waterOptions.depthWaterStrength()) && mc.level != null) {
            mc.levelExtractor.allChanged();
        }
        if (openSettings) {
            openSettings = false;
            mc.gui.setScreen(new OverheadSettingsScreen(mc.gui.screen(), config));
        }
        if (mc.level != lastLevel) {
            clearScenery(); lastCamera = null; lastLevel = mc.level;
        }
        if (mc.level == null || mc.player == null) return;
        var cameraPosition = mc.gameRenderer.mainCamera().position();
        Vec3d camera = new Vec3d(cameraPosition.x, cameraPosition.y, cameraPosition.z);
        if (!camera.isFinite()) { clearScenery(); lastCamera = null; return; }
        if (lastCamera != null && lastCamera.distanceTo(camera) > 256) clearScenery();
        lastCamera = camera;
        if (mc.isPaused()) return;
        Observation observation = observe(mc);
        if (observation == null) {
            // The camera's chunk is unavailable. Drop stale surfaces and release vanilla
            // cloud ownership while waiting; never request a chunk to keep scenery alive.
            clearScenery();
            return;
        }
        long start = System.nanoTime();
        var expanded = config.expanded();
        scene.setAtmosphere(expanded.rainbows(), expanded.meteorShowers(), expanded.auroras());
        scene.setSatellites(expanded.satellites(), expanded.satelliteTrains());
        scene.tick(observation, config.get());
        boolean cloudEnabled = expanded.layeredClouds() && config.get().activity() > 0
                && !CloudControl.externalClouds() && !externalAtmosphere(expanded);
        if (!scene.isFrozen()) {
            environment.tick(mc, observation, config.get(), expanded, scene.sharedWind());
            clouds.tick(observation, config.get(), cloudEnabled, scene.sharedWind());
            books.tick(mc, config.get(), expanded);
            for (var cue : scene.snapshot().sounds()) {
                String path = switch (cue.type()) {
                    case GULL -> "gull_call";
                    case RAPTOR -> "raptor_call";
                    default -> "small_call";
                };
                var p = cue.position();
                mc.level.playLocalSound(p.x(), p.y(), p.z(), SoundEvent.createVariableRangeEvent(
                        Identifier.fromNamespaceAndPath("overhead", path)), SoundSource.AMBIENT, cue.volume(), 1, false);
            }
        } else {
            environment.refreshFrozen(mc, observation, config.get(), expanded, scene.sharedWind());
            clouds.refreshFrozen(observation, config.get(), cloudEnabled);
            books.refreshFrozen(mc, config.get(), expanded);
        }
        publishScenery();
        lastTickNanos = System.nanoTime() - start;
        tickNanos += lastTickNanos;
        ticks++;
    }

    private void publishScenery() {
        var ocean = environment.ocean();
        List<AmbientSceneSnapshot.Range> ranges = new ArrayList<>(ocean.visibleEffects().size() + ocean.visibleAnimals().size());
        for (var effect : ocean.visibleEffects())
            ranges.add(new AmbientSceneSnapshot.Range(effect.firstQuad(), effect.quadCount(), false, effect.shaderRoles()));
        for (var animal : ocean.visibleAnimals())
            ranges.add(new AmbientSceneSnapshot.Range(animal.firstQuad(), animal.quadCount(), true, animal.shaderRoles()));
        // EnvironmentEffects reserves this exact Swarm prefix before incidental geometry.
        var environmentBatch = AmbientSceneSnapshot.Batch.boundedPrefix(environment.snapshot(), ocean.snapshot().size(), ranges);
        long previousCloudBuilds = cloudGroups.builds();
        var cloudBatch = cloudGroups.get(clouds.snapshot());
        boolean rebuiltClouds = cloudGroups.builds() != previousCloudBuilds;
        var next = AmbientSceneSnapshot.compose(++sceneryGeneration, lastLevel,
                List.of(environmentBatch, cloudBatch, AmbientSceneSnapshot.Batch.raw(books.snapshot())),
                new AmbientSceneSnapshot.PublicationWork(environmentBatch.boundsEndpointVisits()
                        + (rebuiltClouds ? cloudBatch.boundsEndpointVisits() : 0), rebuiltClouds ? 1 : 0));
        scenery = next.rawFaces();
        ambientSnapshot = next;
        CloudControl.setReplacingVanilla(clouds.replacingVanilla());
    }

    /** Effective ownership is derived without changing the user's saved effect selections. */
    private static boolean externalAtmosphere(dev.overhead.config.ExpandedSettings options) {
        return options.atmosphereOwner().usesExternalAtmosphere(OverheadRenderer.shaderPackInUse());
    }

    private void clearScenery() {
        OverheadRenderer.clearExtractionScratch();
        scene.clear(); environment.clear(); clouds.clear(); books.clear(); scenery = List.of();
        cloudGroups.clear(); ambientSnapshot = AmbientSceneSnapshot.empty(++sceneryGeneration);
        CloudControl.setReplacingVanilla(false);
    }

    public static Observation observe(Minecraft mc) {
        if (mc.level == null || mc.player == null) return null;
        var camera = mc.gameRenderer.mainCamera().position();
        BlockPos pos = BlockPos.containing(camera);
        if (!mc.level.hasChunkAt(pos)) return null;
        var biome = mc.level.getBiome(pos);
        String name = biome.unwrapKey().map(key -> key.identifier().getPath()).orElse("");
        BiomeKind kind;
        if (biome.value().getBaseTemperature() < .15) kind = BiomeKind.COLD;
        else if (name.contains("ocean") || name.contains("beach") || name.contains("shore")) kind = BiomeKind.COAST;
        else if (name.contains("peak") || name.contains("mountain") || name.contains("hill")) kind = BiomeKind.MOUNTAIN;
        else if (name.contains("forest") || name.contains("taiga") || name.contains("jungle")) kind = BiomeKind.FOREST;
        else if (name.contains("plain") || name.contains("savanna") || name.contains("meadow")) kind = BiomeKind.PLAINS;
        else kind = BiomeKind.OTHER;
        double height = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
        return new Observation(new Vec3d(camera.x, camera.y, camera.z), kind,
                Math.floorMod(mc.level.getOverworldClockTime(), 24000) / 24000.0,
                mc.level.getRainLevel(1), mc.level.getThunderLevel(1), mc.level.dimension().equals(Level.OVERWORLD),
                mc.level.canSeeSky(pos) && !mc.player.isUnderWater(), height,
                mc.options.getEffectiveRenderDistance() * 16.0);
    }

    private void registerCommands() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            var root = literal("overhead").requires(FabricClientCommandSource::attended)
                    .executes(ctx -> { openSettings = true; return 1; })
                    .then(literal("settings").executes(ctx -> { openSettings = true; return 1; }))
                    .then(literal("status").executes(ctx -> {
                        var snapshot = scene.snapshot();
                        ctx.getSource().sendFeedback(Component.literal(String.format(Locale.ROOT,
                                "Overhead: %d birds, %d trails, %d meteors, %d environment quads. Average simulation %.3f ms/tick (CPU only).",
                                snapshot.birds().size(), snapshot.trails().size(), snapshot.meteors().size(),
                                environment.snapshot().size(), ticks == 0 ? 0 : tickNanos / (double) ticks / 1_000_000)));
                        var ocean = environment.ocean().coverageStats();
                        ctx.getSource().sendFeedback(Component.literal(String.format(Locale.ROOT,
                                "Ocean: %d habitats, %d emitted animals, %d plankton / %d current / %d surface quads; %d/%d loaded-world reads this tick.",
                                ocean.habitatCells(), ocean.visibleAnimals(), ocean.planktonQuads(), ocean.currentQuads(),
                                ocean.surfaceQuads(), ocean.blockReads(), ocean.readBudget())));
                        ctx.getSource().sendFeedback(Component.literal(String.format(Locale.ROOT,
                                "Enchanted books: %d matching sources, %d glyph quads, %d/%d nearby matching item candidates.",
                                books.trackedSources(), books.snapshot().size(), books.scannedEntities(), EnchantedBookEffects.MAX_SCANNED_ENTITIES)));
                        return 1;
                    }));
            if (FabricLoader.getInstance().isDevelopmentEnvironment() || Boolean.getBoolean("overhead.debug")) {
                var preview = literal("preview");
                for (PreviewType type : PreviewType.values()) {
                    preview.then(literal(type.name().toLowerCase(Locale.ROOT)).executes(ctx -> {
                        Observation observation = observe(ctx.getSource().getClient());
                        if (observation == null) return 0;
                        scene.preview(type, observation, config.get());
                        ctx.getSource().sendFeedback(Component.literal("Preview: " + type.name().toLowerCase(Locale.ROOT)
                                + ". Clear existing events if a budget or cooldown blocks the preview."));
                        return 1;
                    }));
                }
                for (String effect : new String[]{"butterflies", "moths", "gusts", "footprints", "water", "waves", "puddles", "environment", "fireflies", "bubbles", "ripples", "leaves", "bioluminescence", "glowfish", "clouds"}) {
                    preview.then(literal(effect).executes(ctx -> {
                        Minecraft client = ctx.getSource().getClient();
                        Observation observation = observe(client);
                        if (observation == null) return 0;
                        if (effect.equals("clouds")) {
                            if (config.expanded().layeredClouds() && !CloudControl.externalClouds()) clouds.preview(observation, config.get());
                        } else environment.preview(effect, client, observation, config.get(), config.expanded());
                        publishScenery();
                        ctx.getSource().sendFeedback(Component.literal("Preview: " + effect + ". Surface effects require nearby loaded water, sand or snow."));
                        return 1;
                    }));
                }
                root.then(preview)
                        .then(literal("look").executes(ctx -> {
                            var view = scene.snapshot();
                            Vec3d target = !view.birds().isEmpty() ? view.birds().getFirst().position()
                                    : !view.aircraft().isEmpty() ? view.aircraft().getFirst().position()
                                    : !view.rainbows().isEmpty() ? view.rainbows().getFirst().center().add(0, view.rainbows().getFirst().radius() * .65, 0)
                                    : !view.auroras().isEmpty() ? view.auroras().getFirst().center().add(0, 15, 0)
                                    : !view.meteors().isEmpty() ? view.meteors().getFirst().position() : null;
                            var player = ctx.getSource().getPlayer();
                            if (target == null || player == null) return 0;
                            var eye = player.getEyePosition();
                            double dx = target.x() - eye.x, dy = target.y() - eye.y, dz = target.z() - eye.z;
                            player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
                            player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
                            return 1;
                        }))
                        .then(literal("clear").executes(ctx -> { clearScenery(); return 1; }))
                        .then(literal("freeze").executes(ctx -> {
                            scene.setFrozen(!scene.isFrozen());
                            ctx.getSource().sendFeedback(Component.literal(scene.isFrozen() ? "Scene frozen" : "Scene running"));
                            return 1;
                        }))
                        .then(literal("advance").then(argument("ticks", IntegerArgumentType.integer(1, 1200)).executes(ctx -> {
                            Observation observation = observe(ctx.getSource().getClient());
                            if (observation == null) return 0;
                            boolean frozen = scene.isFrozen();
                            scene.setFrozen(false);
                            try {
                                for (int i = 0; i < IntegerArgumentType.getInteger(ctx, "ticks"); i++) {
                                    scene.tick(observation, config.get());
                                    environment.tick(ctx.getSource().getClient(), observation, config.get(), config.expanded(), scene.sharedWind());
                                    clouds.tick(observation, config.get(), config.expanded().layeredClouds()
                                            && config.get().activity() > 0 && !CloudControl.externalClouds(), scene.sharedWind());
                                    books.tick(ctx.getSource().getClient(), config.get(), config.expanded());
                                }
                                publishScenery();
                            } finally { scene.setFrozen(frozen); }
                            return 1;
                        })));
            }
            dispatcher.register(root);
        });
    }
}
