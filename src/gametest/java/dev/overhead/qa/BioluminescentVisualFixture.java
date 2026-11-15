package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.environment.BioluminescentSwarm;
import dev.overhead.environment.EnvironmentEffects;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.Observation;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.SceneSnapshot;
import dev.overhead.scene.Vec3d;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Loaded-water wildlife tests. All terrain mutation is confined to the disposable QA world. */
public final class BioluminescentVisualFixture {
    private static final SceneSettings BASE = new SceneSettings(false, false, false, false,
            2, 0, 0, 0, 0, SceneSettings.Performance.HIGH);
    private static final SceneSettings PRESENTATION = new SceneSettings(false, false, false, false,
            2, 0, 0, 0, 0, SceneSettings.Performance.LOW);
    private static final Vec3d WIND = new Vec3d(.7, 0, .25);

    private BioluminescentVisualFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        BioluminescentSwarm swarm = new BioluminescentSwarm();
        OverheadRenderer renderer = new OverheadRenderer(() -> SceneSnapshot.empty(0));
        AtomicBoolean draw = new AtomicBoolean(true);
        renderer.setEnvironmentSupplier(() -> draw.get() ? swarm.snapshot() : List.of());
        if (PhotonPresentationEvidence.requested()) {
            Object capturedWorld = context.computeOnClient(client -> client.level);
            PhotonPoolPublication.configure(renderer, swarm, draw, capturedWorld);
        }
        boolean originalHudHidden = context.computeOnClient(client -> client.gui.hud.isHidden());
        var report = new LinkedHashMap<String, Object>();
        var stages = new ArrayList<Map<String, Object>>();
        var captures = new ArrayList<Map<String, Object>>();
        report.put("status", "running");
        report.put("stages", stages);
        report.put("captures", captures);
        report.put("lake", "32 x 32 source-water lake, x180..211, z-16..15, depth 5 at y75..79");
        report.put("method", "Unassisted natural spawning with default Balanced activity, followed by preview stress and production ticks in loaded disposable terrain. Every vertex and quad bounding volume must be source water. High96 stress view is followed by Low24 presentation views; effects-off/on/off captures check GPU visibility within the projected school bounds. Accelerated ticks are not a performance measurement.");
        if (ShaderCompatibilityEvidence.requested()) {
            report.put("testScope", "constructed_pool_accelerated_and_preview_diagnostic_after_natural_ocean");
            report.put("temporalPixelAssertion", "diagnostic_only_live_shader_history_requires_visual_review");
            if (PhotonPresentationEvidence.requested()) report.put("materialPublication",
                    "cached_exact_existing_source_and_producer_ranges_no_geometry_or_simulation_changes");
        }
        Files.createDirectories(output);
        try {
            context.runOnClient(client -> { renderer.register(); if (!client.gui.hud.isHidden()) client.gui.hud.toggle(); });
            prepareLake(context, world);

            // A glass enclosure keeps water out of this small submerged room. Every point in
            // the preview's bounded search is in the dry interior, despite surrounding water.
            world.getServer().runCommand("fill 182 74 -8 194 82 4 minecraft:glass");
            world.getServer().runCommand("fill 183 75 -7 193 81 3 minecraft:air");
            world.getServer().runCommand("tp @p 188.5 76 -2.5 0 0");
            settle(context, world, 6);
            context.waitFor(client -> client.level != null && client.level.getBlockState(new BlockPos(188, 77, -2)).isAir(), 80);
            Stats dry = new Stats("dry underwater enclosure");
            stages.add(dry.values);
            preview(context, swarm, dry);
            advance(context, swarm, 2, dry);
            context.runOnClient(client -> require(swarm.activeAnimals() == 0 && swarm.snapshot().isEmpty(),
                    "Dry room incorrectly spawned water wildlife"));
            dry.values.put("assertion", "zero animals and zero geometry in the dry enclosure");
            capture(context, swarm, draw, output, captures, "bioluminescence-dry-enclosure");

            // Restore the lake, then use the same public preview path a developer would use.
            world.getServer().runCommand("fill 182 75 -8 194 79 4 minecraft:water");
            world.getServer().runCommand("fill 182 80 -8 194 82 4 minecraft:air");
            world.getServer().runCommand("tp @p 196.5 80 -14 0 40");
            settle(context, world, 6);
            world.getConnection().waitForChunksRender(false);
            Stats natural = new Stats("natural spawn from an empty state at Everyday Balanced defaults; no preview");
            stages.add(natural.values);
            context.runOnClient(client -> {
                swarm.clear();
                for (int tick = 0; tick < 240; tick++) {
                    swarm.tick(client, observed(client), SceneSettings.defaults(), true, WIND);
                    verify(client, swarm, natural);
                }
                require(swarm.activeAnimals() >= 14 && !swarm.snapshot().isEmpty(),
                        "Natural night-water discovery failed to create a visible school within 12 seconds at default activity");
                require(swarm.activeAnimals() <= 56, "Natural default Balanced population exceeded its cap");
            });
            natural.values.put("assertion", "visible source-water wildlife within 240 production ticks with default activity and no preview command; Balanced population and read caps enforced");
            aimAtSchool(context, swarm);
            capture(context, swarm, draw, output, captures, "bioluminescence-natural-balanced-night");
            Stats lake = new Stats("source-water lake at night");
            stages.add(lake.values);
            preview(context, swarm, lake);
            advance(context, swarm, 80, lake);
            context.runOnClient(client -> require(swarm.activeAnimals() > 0 && !swarm.snapshot().isEmpty(),
                    "Deep source water produced no bioluminescent wildlife"));
            lake.values.put("assertion", "nonzero animals and native render geometry; every vertex and occupied cell remains source water");
            aimAtSchool(context, swarm);
            capture(context, swarm, draw, output, captures, "bioluminescence-high96-surface-stress");
            context.runOnClient(client -> { swarm.tick(client, observed(client), PRESENTATION, true, WIND); verify(client, swarm, lake); });
            aimAtSchool(context, swarm);
            capture(context, swarm, draw, output, captures, "bioluminescence-low24-surface-night");

            world.getServer().runCommand("tp @p 196.5 76.7 -5.5 180 -4");
            settle(context, world, 4);
            Stats underwater = new Stats("underwater view of the same anchored school");
            stages.add(underwater.values);
            advance(context, swarm, 10, underwater);
            context.runOnClient(client -> {
                require(!swarm.snapshot().isEmpty(), "Moving underwater removed the existing school");
                var eye = client.player.getEyePosition();
                requireSourceWater(client, BlockPos.containing(eye.x, eye.y, eye.z), "Underwater camera");
            });
            aimAtSchool(context, swarm);
            capture(context, swarm, draw, output, captures, "bioluminescence-low24-underwater-night");

            // Select a cell occupied by actual currently rendered wildlife, rather than placing
            // a distant obstacle and inferring that collision handling has been exercised.
            BlockPos obstruction = context.computeOnClient(client -> occupiedCell(swarm));
            report.put("obstruction", obstruction.toShortString());
            world.getServer().runCommand("setblock " + coordinates(obstruction) + " minecraft:stone");
            settle(context, world, 4);
            context.waitFor(client -> client.level != null && client.level.getBlockState(obstruction).is(Blocks.STONE), 80);
            Stats blocked = new Stats("stone inserted into a visible animal's cell");
            stages.add(blocked.values);
            advance(context, swarm, 1, blocked);
            context.runOnClient(client -> require(!swarm.snapshot().isEmpty(), "Obstruction check had no remaining visible geometry to inspect"));
            advance(context, swarm, 90, blocked);
            require(blocked.checkedVertices > 0, "Obstruction test checked no vertices");
            blocked.values.put("assertion", "after one production tick no emitted vertex or quad bounding volume occupies stone; checked for another 90 ticks");
            capture(context, swarm, draw, output, captures, "bioluminescence-obstruction");

            world.getServer().runCommand("fill 180 75 -16 211 79 15 minecraft:air");
            settle(context, world, 4);
            context.waitFor(client -> client.level != null && client.level.getBlockState(obstruction).isAir(), 80);
            Stats drained = new Stats("all lake water removed");
            stages.add(drained.values);
            advance(context, swarm, 1, drained);
            context.runOnClient(client -> require(swarm.snapshot().isEmpty(), "Drained lake retained geometry after the next production tick"));
            drained.values.put("assertion", "no visible geometry on the first production tick after water removal reaches the client");
            capture(context, swarm, draw, output, captures, "bioluminescence-drained");

            context.runOnClient(client -> {
                swarm.tick(client, observed(client), BASE, false, WIND);
                require(swarm.activeAnimals() == 0 && swarm.snapshot().isEmpty() && swarm.lastBlockReads() == 0,
                        "Disabling bioluminescence retained animals, geometry, or read work");
            });
            report.put("disabledCleanup", "zero animals, quads and reads");

            fillLake(world);
            world.getServer().runCommand("tp @p 196.5 80 -14 0 40");
            settle(context, world, 6);
            context.waitFor(client -> client.level != null && client.level.getBlockState(new BlockPos(196, 78, -15)).is(Blocks.WATER), 80);
            Stats restored = new Stats("re-enabled after lake restoration");
            stages.add(restored.values);
            preview(context, swarm, restored);
            advance(context, swarm, 10, restored);
            verifyFrozenEnvironment(context, world, report);
            context.runOnClient(client -> {
                require(swarm.activeAnimals() > 0 && !swarm.snapshot().isEmpty(), "Restored water failed to recreate the swarm");
                swarm.clear();
                require(swarm.activeAnimals() == 0 && swarm.snapshot().isEmpty() && swarm.lastBlockReads() == 0,
                        "Lifecycle clear retained wildlife state");
            });
            report.put("lifecycleClear", "zero animals, geometry and reads");
            report.put("status", "passed");
        } catch (Exception | AssertionError failure) {
            report.put("status", "failed");
            report.put("failure", failure.toString());
            throw failure;
        } finally {
            try { context.runOnClient(client -> {
                swarm.clear(); renderer.close();
                if (client.gui.hud.isHidden() != originalHudHidden) client.gui.hud.toggle();
            }); }
            finally { Files.writeString(output.resolve("bioluminescence-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report)); }
        }
    }

    /** Shared unchanged disposable-pool commands, also used by the standalone material station. */
    static void prepareLake(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("tick freeze");
        world.getServer().runCommand("gamemode creative @p");
        world.getServer().runCommand("clear @p");
        world.getServer().runCommand("time set 18000");
        world.getServer().runCommand("weather clear");
        // Load the remote fixture before fill commands; it can lie outside the previous
        // fixture's view distance when this check is launched on its own.
        world.getServer().runCommand("tp @p 196.5 80 -18 0 40");
        settle(context, world, 8);
        world.getConnection().waitForChunksRender(false);
        world.getServer().runCommand("fill 176 74 -20 215 79 19 minecraft:stone");
        world.getServer().runCommand("fill 176 80 -20 215 88 19 minecraft:air");
        fillLake(world);
        world.getServer().runCommand("tp @p 196.5 80 -18 0 40");
        settle(context, world, 8);
        world.getConnection().waitForChunksRender(false);
        context.runOnClient(client -> {
            client.player.getAbilities().flying = true;
            client.player.onUpdateAbilities();
            for (BlockPos corner : List.of(new BlockPos(180, 79, -16), new BlockPos(211, 75, 15)))
                requireSourceWater(client, corner, "Lake corner");
        });

    }

    /** One constructed station. No swarm call occurs after this method returns. */
    record MaterialStation(BioluminescentSwarm swarm,int prepTickCount) { }
    static MaterialStation prepareMaterialAnimals(ClientGameTestContext context, TestSingleplayerContext world) {
        prepareLake(context, world);
        world.getServer().runCommand("tp @p 196.5 76.7 -5.5 0 -4");
        settle(context, world, 8);
        world.getConnection().waitForChunksRender(false);
        BioluminescentSwarm swarm = new BioluminescentSwarm();
        int preparationTicks=context.computeOnClient(client -> {
            swarm.preview(client, observed(client), BASE);
            Stats stats = new Stats("constructed material station; original source-water validation and budgets");
            int selected=ShaderMaterialDiagnosticEvidence.selectPreparation(tick->{
                swarm.tick(client, observed(client), PRESENTATION, true, WIND);
                require(swarm.coverageStats().readBudget()==256 && swarm.lastBlockReads()<=swarm.coverageStats().readBudget(),
                        "LOW material preparation exceeded its actual256 read budget");
                verify(client, swarm, stats);
            },()->ShaderMaterialDiagnosticFixture.preparationQualified(swarm),()->ShaderMaterialDiagnosticFixture.preparationFailure(swarm));
            require(swarm.activeAnimals()>0 && swarm.activeAnimals()<=24 && !swarm.snapshot().isEmpty(), "Material station has no bounded animals");
            return selected;
        });
        aimAtSchool(context, swarm);
        return new MaterialStation(swarm,preparationTicks);
    }

    /** Fresh loaded-only validation of the retained ORIGINAL current-pose quad bounds. */
    static Map<String,Object> validateMaterialSource(Minecraft client, List<AmbientQuad> faces) {
        require(client.level!=null && client.player!=null && !faces.isEmpty(), "Material source/world missing");
        var eye=client.player.getEyePosition();
        requireSourceWater(client,BlockPos.containing(eye.x,eye.y,eye.z),"Material camera");
        int vertices=0,cells=0;
        for(AmbientQuad quad:faces) {
            double minX=Double.POSITIVE_INFINITY,minY=minX,minZ=minX,maxX=Double.NEGATIVE_INFINITY,maxY=maxX,maxZ=maxX;
            for(Vec3d p:List.of(quad.a(),quad.b(),quad.c(),quad.d())) {
                require(p.isFinite(),"Non-finite material source vertex");requireSourceWater(client,BlockPos.containing(p.x(),p.y(),p.z()),"Material source vertex");
                vertices++;minX=Math.min(minX,p.x());minY=Math.min(minY,p.y());minZ=Math.min(minZ,p.z());maxX=Math.max(maxX,p.x());maxY=Math.max(maxY,p.y());maxZ=Math.max(maxZ,p.z());
            }
            require(maxX-minX<=16 && maxY-minY<=16 && maxZ-minZ<=16,"Material source bound exceeds diagnostic read bound");
            for(int x=(int)Math.floor(minX);x<=(int)Math.floor(maxX);x++)
                for(int y=(int)Math.floor(minY);y<=(int)Math.floor(maxY);y++)
                    for(int z=(int)Math.floor(minZ);z<=(int)Math.floor(maxZ);z++) {
                        require(++cells<=1_000_000,"Material validation read bound exceeded");
                        requireSourceWater(client,new BlockPos(x,y,z),"Material source bound");
                    }
        }
        return Map.of("sourceWater",true,"checkedVertices",vertices,"checkedCells",cells);
    }

    private static void fillLake(TestSingleplayerContext world) {
        world.getServer().runCommand("fill 180 75 -16 211 79 15 minecraft:water");
    }

    private static void verifyFrozenEnvironment(ClientGameTestContext context, TestSingleplayerContext world,
                                                Map<String, Object> report) throws Exception {
        EnvironmentEffects effects = new EnvironmentEffects();
        ExpandedSettings selected = ExpandedSettings.defaults();
        for (ExpandedSettings.Effect effect : ExpandedSettings.Effect.values()) selected = selected.with(effect, false);
        ExpandedSettings enabled = selected.with(ExpandedSettings.Effect.BIOLUMINESCENCE, true);
        ExpandedSettings disabled = selected;
        try {
            context.runOnClient(client -> {
                Observation observation = observed(client);
                effects.preview("bioluminescence", client, observation, BASE, enabled);
                effects.refreshFrozen(client, observation, BASE, enabled, WIND);
                List<AmbientQuad> original = effects.snapshot();
                require(!original.isEmpty(), "Frozen environment positive control had no wildlife");
                int population = effects.activeGlowingAnimals();
                for (int i = 0; i < 120; i++) {
                    effects.refreshFrozen(client, observation, BASE, enabled, WIND);
                    require(original.equals(effects.snapshot()), "Frozen refresh advanced a position, animation phase or fade");
                    require(effects.activeGlowingAnimals() == population && effects.activeParticles() == 0,
                            "Frozen refresh spawned or removed unblocked wildlife");
                    require(effects.lastBlockReads() <= EnvironmentEffects.maxBlockReads(BASE.performance()) && effects.snapshot().size() <= EnvironmentEffects.MAX_QUADS,
                            "Frozen environment exceeded its shared read or geometry budget");
                }
                effects.refreshFrozen(client, observation, BASE, disabled, WIND);
                require(effects.activeGlowingAnimals() == 0 && effects.snapshot().isEmpty(), "Frozen setting disable retained wildlife");
                effects.preview("bioluminescence", client, observation, BASE, enabled);
                effects.refreshFrozen(client, observation, BASE, enabled, WIND);
                require(!effects.snapshot().isEmpty(), "Frozen re-enable preview did not restore positive control");
            });
            world.getServer().runCommand("fill 180 75 -16 211 79 15 minecraft:air");
            settle(context, world, 4);
            context.waitFor(client -> client.level != null && client.level.getBlockState(new BlockPos(196, 78, -13)).isAir(), 80);
            context.runOnClient(client -> {
                effects.refreshFrozen(client, observed(client), BASE, enabled, WIND);
                require(effects.snapshot().isEmpty(), "Draining water while frozen retained animal geometry");
                require(effects.lastBlockReads() <= EnvironmentEffects.maxBlockReads(BASE.performance()), "Frozen drain validation exceeded the shared read cap");
                SceneSettings inactive = new SceneSettings(false, false, false, false, 0, 0, 0, 0, 0, SceneSettings.Performance.HIGH);
                effects.refreshFrozen(client, observed(client), inactive, enabled, WIND);
                require(effects.activeGlowingAnimals() == 0 && effects.snapshot().isEmpty() && effects.lastBlockReads() == 0,
                        "Zero activity while frozen did not clear lifecycle state");
            });
            report.put("frozenEnvironment", "120 identical refreshes, no new particles, shared caps enforced; toggle disable and activity zero clear animals; drained water hides geometry on first frozen refresh");
        } finally {
            context.runOnClient(client -> effects.clear());
            fillLake(world);
            settle(context, world, 4);
        }
    }

    private static void preview(ClientGameTestContext context, BioluminescentSwarm swarm, Stats stats) {
        context.runOnClient(client -> { swarm.preview(client, observed(client), BASE); verify(client, swarm, stats); });
    }

    private static void advance(ClientGameTestContext context, BioluminescentSwarm swarm, int count, Stats stats) {
        context.runOnClient(client -> {
            for (int tick = 0; tick < count; tick++) {
                swarm.tick(client, observed(client), BASE, true, WIND);
                verify(client, swarm, stats);
            }
        });
        context.waitTicks(3);
    }

    private static void verify(Minecraft client, BioluminescentSwarm swarm, Stats stats) {
        stats.ticks++;
        stats.peakAnimals = Math.max(stats.peakAnimals, swarm.activeAnimals());
        stats.peakQuads = Math.max(stats.peakQuads, swarm.snapshot().size());
        stats.peakReads = Math.max(stats.peakReads, swarm.lastBlockReads());
        require(swarm.activeAnimals() <= 96 && swarm.snapshot().size() <= BioluminescentSwarm.MAX_QUADS
                && swarm.lastBlockReads() <= BioluminescentSwarm.MAX_BLOCK_READS, "Wildlife exceeded a hard budget");
        for (AmbientQuad quad : swarm.snapshot()) {
            double minX = Double.POSITIVE_INFINITY, minY = minX, minZ = minX;
            double maxX = Double.NEGATIVE_INFINITY, maxY = maxX, maxZ = maxX;
            for (Vec3d point : List.of(quad.a(), quad.b(), quad.c(), quad.d())) {
                require(point.isFinite(), "Wildlife contains a non-finite vertex");
                requireSourceWater(client, BlockPos.containing(point.x(), point.y(), point.z()), "Wildlife vertex");
                stats.checkedVertices++;
                minX = Math.min(minX, point.x()); minY = Math.min(minY, point.y()); minZ = Math.min(minZ, point.z());
                maxX = Math.max(maxX, point.x()); maxY = Math.max(maxY, point.y()); maxZ = Math.max(maxZ, point.z());
            }
            for (int x = (int) Math.floor(minX); x <= (int) Math.floor(maxX); x++)
                for (int y = (int) Math.floor(minY); y <= (int) Math.floor(maxY); y++)
                    for (int z = (int) Math.floor(minZ); z <= (int) Math.floor(maxZ); z++) {
                        requireSourceWater(client, new BlockPos(x, y, z), "Wildlife quad bounding volume");
                        stats.checkedCells++;
                    }
        }
        stats.publish();
    }

    static void requireSourceWater(Minecraft client, BlockPos position, String description) {
        require(client.level.hasChunkAt(position), description + " is not loaded: " + position);
        var state = client.level.getBlockState(position);
        require(state.is(Blocks.WATER) && state.getFluidState().isSource(), description + " is not source water: " + position + " = " + state);
    }

    private static BlockPos occupiedCell(BioluminescentSwarm swarm) {
        require(!swarm.snapshot().isEmpty(), "No visible animal available for obstacle placement");
        AmbientQuad quad = swarm.snapshot().getFirst();
        Vec3d center = quad.a().add(quad.b()).add(quad.c()).add(quad.d()).multiply(.25);
        return BlockPos.containing(center.x(), center.y(), center.z());
    }

    private static void aimAtSchool(ClientGameTestContext context, BioluminescentSwarm swarm) {
        context.runOnClient(client -> {
            require(!swarm.snapshot().isEmpty(), "Cannot aim at an empty school");
            Vec3d target = Vec3d.ZERO;
            for (AmbientQuad quad : swarm.snapshot()) target = target.add(quad.a());
            target = target.multiply(1.0 / swarm.snapshot().size());
            var eye = client.player.getEyePosition();
            double dx = target.x() - eye.x, dy = target.y() - eye.y, dz = target.z() - eye.z;
            client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        });
        context.waitTicks(4);
    }

    private static Observation observed(Minecraft client) {
        Observation observation = OverheadClient.observe(client);
        require(observation != null, "Water wildlife fixture has no loaded-world observation");
        return observation;
    }

    private static String coordinates(BlockPos position) {
        return position.getX() + " " + position.getY() + " " + position.getZ();
    }

    private static void settle(ClientGameTestContext context, TestSingleplayerContext world, int ticks) {
        world.getServer().runCommand("tick step " + ticks);
        context.waitTicks(ticks + 6);
    }

    private static void capture(ClientGameTestContext context, BioluminescentSwarm swarm, AtomicBoolean draw,
                                Path output, List<Map<String, Object>> captures, String name) throws Exception {
        context.runOnClient(client -> client.gui.toastManager().clear());
        var capture = new LinkedHashMap<String, Object>();
        capture.put("name", name);
        context.runOnClient(client -> {
            capture.put("animals", swarm.activeAnimals()); capture.put("quads", swarm.snapshot().size());
            capture.put("blockReads", swarm.lastBlockReads());
        });
        captures.add(capture);
        if (context.computeOnClient(client -> swarm.snapshot().isEmpty())) {
            context.waitTicks(6);
            capture.put("screenshot", screenshot(context, output, name).toString());
            capture.put("visibilityControl", "not applicable to empty geometry");
            return;
        }
        try {
            draw.set(false); context.waitTicks(6);
            Path before = screenshot(context, output, name + "-effects-off-before");
            draw.set(true); context.waitTicks(6);
            int[] region = context.computeOnClient(client -> screenBounds(client, swarm));
            Path shown = screenshot(context, output, name);
            draw.set(false); context.waitTicks(6);
            Path after = screenshot(context, output, name + "-effects-off-after");
            long visiblePixels = stableChangedPixels(before, shown, after, region);
            capture.put("screenshot", shown.toString()); capture.put("effectsOffBefore", before.toString());
            capture.put("effectsOffAfter", after.toString()); capture.put("projectedSchoolBounds", region);
            capture.put("nativeChangedPixelsAgainstBothControls", visiblePixels);
            if (ShaderCompatibilityEvidence.requested())
                capture.put("visibilityControl", "diagnostic_only_live_shader_history_requires_visual_review");
            else require(visiblePixels >= 8, "Bioluminescent geometry did not produce a stable native image difference: " + name + " (" + visiblePixels + " pixels)");
        } finally { draw.set(true); context.waitTicks(6); }
    }

    private static Path screenshot(ClientGameTestContext context, Path output, String name) {
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
    }

    private static int[] screenBounds(Minecraft client, BioluminescentSwarm swarm) {
        double minX = 1919, minY = 1079, maxX = 0, maxY = 0;
        for (AmbientQuad quad : swarm.snapshot()) for (Vec3d p : List.of(quad.a(), quad.b(), quad.c(), quad.d())) {
            Vec3 projected = client.gameRenderer.projectPointToScreen(new Vec3(p.x(), p.y(), p.z()));
            double x = (projected.x + 1) * 960, y = (1 - projected.y) * 540;
            minX = Math.min(minX, x); minY = Math.min(minY, y); maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
        }
        return new int[]{Math.clamp((int) Math.floor(minX) - 8, 0, 1919), Math.clamp((int) Math.floor(minY) - 8, 0, 1079),
                Math.clamp((int) Math.ceil(maxX) + 8, 0, 1919), Math.clamp((int) Math.ceil(maxY) + 8, 0, 1079)};
    }

    private static long stableChangedPixels(Path before, Path shown, Path after, int[] region) throws Exception {
        try (NativeImage a = NativeImage.read(Files.newInputStream(before)); NativeImage b = NativeImage.read(Files.newInputStream(shown));
             NativeImage c = NativeImage.read(Files.newInputStream(after))) {
            long changed = 0;
            for (int y = region[1]; y <= region[3]; y++) for (int x = region[0]; x <= region[2]; x++) {
                int offA = a.getPixel(x, y), on = b.getPixel(x, y), offB = c.getPixel(x, y);
                if (pixelDelta(on, offA) > 24 && pixelDelta(on, offB) > 24 && pixelDelta(offA, offB) <= 24) changed++;
            }
            return changed;
        }
    }

    private static int pixelDelta(int a, int b) {
        return Math.abs((a & 255) - (b & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
                + Math.abs(((a >> 16) & 255) - ((b >> 16) & 255));
    }

    private static final class Stats {
        final Map<String, Object> values = new LinkedHashMap<>();
        int ticks, peakAnimals, peakQuads, peakReads;
        long checkedVertices, checkedCells;
        Stats(String name) { values.put("name", name); }
        void publish() {
            values.put("productionSteps", ticks); values.put("peakAnimals", peakAnimals);
            values.put("peakQuads", peakQuads); values.put("peakBlockReads", peakReads);
            values.put("checkedVertices", checkedVertices); values.put("checkedBoundingCells", checkedCells);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
