package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.NativeImage;
import dev.overhead.OverheadClient;
import dev.overhead.config.ExpandedSettings;
import dev.overhead.environment.EnvironmentEffects;
import dev.overhead.environment.EnchantedBookEffects;
import dev.overhead.environment.ParticleSpriteGeometry;
import dev.overhead.render.AmbientQuad;
import dev.overhead.render.OverheadRenderer;
import dev.overhead.scene.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Native sprite/animation diagnostics in a disposable world; deliberately not natural coverage evidence. */
public final class ParticularVisualFixture {
    private static final SceneSettings BASE = new SceneSettings(false, false, false, false,
            1, 0, 0, 0, 0, SceneSettings.Performance.BALANCED);
    private static final Vec3d WIND = new Vec3d(.7, 0, .25);
    private ParticularVisualFixture() { }

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        Files.createDirectories(output);
        var visible = new AtomicReference<List<AmbientQuad>>(List.of());
        var renderer = new OverheadRenderer(() -> SceneSnapshot.empty(0));
        renderer.setEnvironmentSupplier(visible::get);
        var effects = new EnvironmentEffects();
        var report = new LinkedHashMap<String, Object>();
        var captures = new ArrayList<Map<String, Object>>();
        report.put("status", "running");
        report.put("captures", captures);
        report.put("scope", "Particular's 46 attributed source sprites, production atlas and production effect geometry through the native renderer. Static sprite study plus staged water, leaf and firefly previews in constructed disposable terrain. Accelerated simulation is not natural ocean coverage, performance or real-time animation evidence.");
        report.put("sourceCommit", "1956ec508e0e4829c02703d6ba3cd65a3f7549e1");
        boolean hidden = context.computeOnClient(client -> client.gui.hud.isHidden());
        ChatVisiblity chat = context.computeOnClient(client -> client.options.chatVisibility().get());
        try {
            context.runOnClient(client -> {
                renderer.register();
                if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.options.chatVisibility().set(ChatVisiblity.HIDDEN);
            });
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("clear @p");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("tp @p 400 80 12 180 -17");
            settle(context, world);
            world.getConnection().waitForChunksRender(false);
            world.getServer().runCommand("fill 376 79 -24 424 79 32 minecraft:grass_block");
            world.getServer().runCommand("fill 386 77 -18 414 77 10 minecraft:sand");
            world.getServer().runCommand("fill 386 78 -18 414 79 10 minecraft:water");
            context.runOnClient(client -> {
                client.player.getAbilities().flying = true;
                client.player.onUpdateAbilities();
            });
            // The first teleport loads empty terrain; restore the camera after constructing
            // the platform and enabling flight so gravity cannot leave it below the surface.
            world.getServer().runCommand("tp @p 400 80 12 180 -17");
            settle(context, world);
            context.runOnClient(client -> require(client.player.getY() >= 79.99 && client.player.getY() <= 80.01,
                    "Sprite fixture camera is not standing above its completed platform: " + client.player.getY()));
            List<AmbientQuad> study = study();
            report.put("spriteStudyQuads", study.size());
            require(study.size() == 46, "Static study omitted an imported sprite");
            capture(context, visible, study, output, captures, "particular-sprite-study", true);

            world.getServer().runCommand("tp @p 400 80 12 180 24");
            settle(context, world);
            ExpandedSettings water = only(ExpandedSettings.Effect.WATER_RIPPLES, ExpandedSettings.Effect.BUBBLE_POP);
            context.runOnClient(client -> effects.preview("ripples", client, observed(client), BASE, water));
            var seenFrames = new java.util.TreeSet<Integer>();
            for (int sample = 0; sample < 3; sample++) {
                advance(context, effects, water, sample == 0 ? 2 : 7);
                List<AmbientQuad> quads = context.computeOnClient(client -> effects.snapshot());
                require(quads.stream().anyMatch(q -> q.material() == AmbientQuad.Material.WATER_RIPPLE), "Production preview emitted no loaded-water ripple");
                quads.stream().filter(q -> q.material() == AmbientQuad.Material.WATER_RIPPLE).map(AmbientQuad::frame).forEach(seenFrames::add);
                capture(context, visible, quads, output, captures, "particular-water-frame-" + sample, false);
            }
            require(seenFrames.size() >= 3, "Production ripples did not advance sprite animation frames");
            report.put("productionRippleFrames", seenFrames);
            world.getServer().runCommand("fill 386 78 -18 414 79 10 minecraft:air");
            settle(context, world);
            advance(context, effects, water, 1);
            require(context.computeOnClient(client -> effects.snapshot().stream()
                    .noneMatch(q -> q.material() == AmbientQuad.Material.WATER_RIPPLE)),
                    "Drained water retained a surface ripple on the next effect tick");
            report.put("waterDrainRevalidation", "surface sprites hidden on first effect tick after loaded water removal");
            world.getServer().runCommand("fill 386 78 -18 414 79 10 minecraft:water");
            settle(context, world);
            pops(context, world, effects, water, visible, output, captures, report);

            world.getServer().runCommand("time set 18000");
            world.getServer().runCommand("tp @p 400 80 12 180 0");
            settle(context, world);
            ExpandedSettings flies = only(ExpandedSettings.Effect.FIREFLIES);
            context.runOnClient(client -> {
                effects.clear();
                effects.preview("fireflies", client, observed(client), BASE, flies);
            });
            advance(context, effects, flies, 24);
            List<AmbientQuad> fireflies = context.computeOnClient(client -> effects.snapshot());
            require(fireflies.stream().anyMatch(q -> q.material() == AmbientQuad.Material.FIREFLY), "Production fireflies did not use Particular art");
            capture(context, visible, fireflies, output, captures, "particular-fireflies-night", false);

            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("fill 388 86 0 412 86 24 minecraft:oak_leaves[persistent=true]");
            world.getServer().runCommand("fill 388 86 0 395 86 24 minecraft:birch_leaves[persistent=true]");
            world.getServer().runCommand("fill 406 86 0 412 86 24 minecraft:spruce_leaves[persistent=true]");
            settle(context, world);
            ExpandedSettings leaves = only(ExpandedSettings.Effect.FALLING_LEAVES);
            context.runOnClient(client -> effects.clear());
            for (int attempt = 0; attempt < 8; attempt++) {
                context.runOnClient(client -> effects.preview("leaves", client, observed(client), BASE, leaves));
                advance(context, effects, leaves, 16);
            }
            List<AmbientQuad> foliage = context.computeOnClient(client -> effects.snapshot());
            List<AmbientQuad> importedLeaves = foliage.stream().filter(q -> q.material().name().endsWith("_LEAF")).toList();
            require(!importedLeaves.isEmpty(), "Loaded leaf blocks produced no production sprite leaves");
            Vec3d nearest = context.computeOnClient(client -> importedLeaves.stream()
                    .min(java.util.Comparator.comparingDouble(q -> q.a().distanceTo(observed(client).camera())))
                    .orElseThrow().a());
            aim(context, nearest);
            capture(context, visible, foliage, output, captures, "particular-falling-leaves", false);
            report.put("productionLeafMaterials", importedLeaves.stream().map(q -> q.material().name()).distinct().sorted().toList());
            context.runOnClient(client -> {
                effects.tick(client, observed(client), BASE, only(), WIND);
                require(effects.snapshot().isEmpty() && effects.activeParticles() == 0, "Disabling effects retained sprite geometry");
                effects.clear();
                require(effects.snapshot().isEmpty() && effects.activeParticles() == 0, "Lifecycle cleanup retained sprite geometry");
            });
            report.put("toggleAndLifecycleCleanup", "passed");

            visible.set(List.of());
            world.getServer().runCommand("fill 388 86 0 412 86 24 minecraft:air");
            world.getServer().runCommand("tp @p 400 80 12 180 -17");
            settle(context, world);
            var reload = context.computeOnClient(Minecraft::reloadResourcePacks);
            context.waitFor(client -> reload.isDone(), 1_200);
            reload.join();
            context.waitFor(client -> client.gui.overlay() == null, 200);
            capture(context, visible, study, output, captures, "particular-after-resource-reload", true);
            report.put("resourceReload", "completed; retained sprites reach framebuffer after reload");
            books(context, world, visible, output, captures, report);
            report.put("renderPath", OverheadRenderer.activeRenderPath());
            report.put("status", "native_sprite_animation_and_lifecycle_checks_passed_visual_review_required");
        } catch (Exception | AssertionError failure) {
            report.put("status", "failed"); report.put("failure", failure.toString()); throw failure;
        } finally {
            context.runOnClient(client -> {
                visible.set(List.of()); effects.clear(); renderer.close();
                if (client.gui.hud.isHidden() != hidden) client.gui.hud.toggle();
                client.options.chatVisibility().set(chat);
            });
            Files.writeString(output.resolve("particular-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
        }
    }

    private static void pops(ClientGameTestContext context, TestSingleplayerContext world, EnvironmentEffects effects,
                             ExpandedSettings water, AtomicReference<List<AmbientQuad>> visible, Path output,
                             List<Map<String, Object>> captures, Map<String, Object> report) throws Exception {
        context.runOnClient(client -> {
            effects.clear();
            effects.preview("pops", client, observed(client), BASE, water);
        });
        advance(context, effects, water, 2);
        List<AmbientQuad> initial = context.computeOnClient(client -> effects.snapshot());
        require(initial.stream().anyMatch(q -> q.material() == AmbientQuad.Material.WATER_SPLASH)
                        && initial.stream().anyMatch(q -> q.material() == AmbientQuad.Material.SPLASH_FOAM),
                "Production bubble pop emitted no splash/foam over valid source water");
        capture(context, visible, initial, output, captures, "particular-bubble-pop-above-surface", false);
        world.getServer().runCommand("gamemode spectator @p");
        world.getServer().runCommand("tp @p 400 78.7 12 180 2");
        settle(context, world);
        context.runOnClient(client -> effects.refreshFrozen(client, observed(client), BASE, water, WIND));
        List<AmbientQuad> side = context.computeOnClient(client -> effects.snapshot());
        require(side.stream().anyMatch(q -> q.material() == AmbientQuad.Material.WATER_SPLASH)
                        && side.stream().anyMatch(q -> q.material() == AmbientQuad.Material.SPLASH_FOAM),
                "Surface-side view hid splash/foam whose bounds are above water");
        capture(context, visible, side, output, captures, "particular-bubble-pop-surface-side", false);
        AmbientQuad target = side.stream().filter(q -> q.material() == AmbientQuad.Material.WATER_SPLASH).findFirst().orElseThrow();
        Vec3d center = target.a().add(target.c()).multiply(.5);
        int obstacleX = (int) Math.floor(center.x()), obstacleZ = (int) Math.floor(center.z());
        world.getServer().runCommand("setblock " + obstacleX + " 79 " + obstacleZ + " minecraft:stone");
        settle(context, world);
        context.runOnClient(client -> effects.refreshFrozen(client, observed(client), BASE, water, WIND));
        List<AmbientQuad> blocked = context.computeOnClient(client -> effects.snapshot());
        for (AmbientQuad quad : blocked) if (quad.material() == AmbientQuad.Material.WATER_RIPPLE
                || quad.material() == AmbientQuad.Material.WATER_SPLASH || quad.material() == AmbientQuad.Material.SPLASH_FOAM) {
            double minX = Math.min(Math.min(quad.a().x(), quad.b().x()), Math.min(quad.c().x(), quad.d().x()));
            double maxX = Math.max(Math.max(quad.a().x(), quad.b().x()), Math.max(quad.c().x(), quad.d().x()));
            double minZ = Math.min(Math.min(quad.a().z(), quad.b().z()), Math.min(quad.c().z(), quad.d().z()));
            double maxZ = Math.max(Math.max(quad.a().z(), quad.b().z()), Math.max(quad.c().z(), quad.d().z()));
            require(!(maxX > obstacleX && minX < obstacleX + 1 && maxZ > obstacleZ && minZ < obstacleZ + 1),
                    "Surface sprite survived replacement of an occupied source-water cell");
        }
        require(blocked.stream().anyMatch(q -> q.material() == AmbientQuad.Material.WATER_SPLASH),
                "Obstacle diagnostic lost all unaffected splashes");
        report.put("surfacePopChecks", Map.of("aboveAndSideViews", "splash and foam present", "obstacleRevalidation",
                "occupied source-water cell replacement hides every overlapping surface sprite on first frozen refresh",
                "initialSplashQuads", initial.stream().filter(q -> q.material() == AmbientQuad.Material.WATER_SPLASH).count(),
                "remainingSplashQuads", blocked.stream().filter(q -> q.material() == AmbientQuad.Material.WATER_SPLASH).count()));
        world.getServer().runCommand("setblock " + obstacleX + " 79 " + obstacleZ + " minecraft:water");
        world.getServer().runCommand("gamemode creative @p");
        world.getServer().runCommand("tp @p 400 80 12 180 24");
        settle(context, world);
        context.runOnClient(client -> { effects.clear(); client.player.getAbilities().flying = true; client.player.onUpdateAbilities(); });
    }

    private static void books(ClientGameTestContext context, TestSingleplayerContext world,
                              AtomicReference<List<AmbientQuad>> visible, Path output,
                              List<Map<String, Object>> captures, Map<String, Object> report) throws Exception {
        EnchantedBookEffects books = new EnchantedBookEffects();
        ExpandedSettings enabled = only(ExpandedSettings.Effect.BIOME_MOTES);
        world.getServer().runCommand("tp @p 400 80 12 180 10");
        context.runOnClient(client -> { if (client.gui.hud.isHidden()) client.gui.hud.toggle(); });
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            player.setItemSlot(EquipmentSlot.MAINHAND, book(server, Enchantments.MENDING,
                    Enchantments.FEATHER_FALLING, Enchantments.FROST_WALKER));
        });
        settle(context, world);
        context.waitFor(client -> EnchantedBookEffects.materialsFor(client.player.getMainHandItem()).size() == 3, 100);
        context.runOnClient(client -> {
            for (int tick = 0; tick < 24; tick++) books.tick(client, BASE, enabled);
            require(books.sources().stream().anyMatch(EnchantedBookEffects.Source::held), "Matching held book was not tracked");
            require(books.snapshot().stream().map(AmbientQuad::material).filter(material -> material.name().startsWith("BOOK_")).distinct().count() == 3,
                    "Held book did not emit all three matching glyphs");
            books.refreshFrozen(client, BASE, enabled);
            long animation = books.animationTicks();
            List<AmbientQuad> frozen = books.snapshot();
            for (int refresh = 0; refresh < 24; refresh++) books.refreshFrozen(client, BASE, enabled);
            require(animation == books.animationTicks() && frozen.equals(books.snapshot()), "Frozen book refresh advanced glyph animation");
        });
        capture(context, visible, context.computeOnClient(client -> books.snapshot()), output, captures,
                "enchanted-book-held-three-glyphs", false);
        context.runOnClient(client -> {
            client.gui.hud.toggle();
            books.tick(client, BASE, enabled);
            require(books.snapshot().isEmpty(), "Hidden first-person hand retained held-book glyphs");
            client.gui.hud.toggle();
        });
        world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                .setItemSlot(EquipmentSlot.MAINHAND, book(server, Enchantments.SHARPNESS)));
        settle(context, world);
        context.waitFor(client -> EnchantedBookEffects.materialsFor(client.player.getMainHandItem()).isEmpty(), 100);
        context.runOnClient(client -> {
            books.tick(client, BASE, enabled);
            require(books.snapshot().isEmpty(), "Unrelated stored enchantment received a matching-book aura");
            require(EnchantedBookEffects.materialsFor(new ItemStack(Items.BOOK)).isEmpty(), "Ordinary book received an enchanted glyph");
        });
        // Keep the fixed entity-scan diagnostic reproducible within this disposable world.
        world.getServer().runCommand("kill @e[type=!minecraft:player]");
        settle(context, world);
        var crowdIds = new ArrayList<java.util.UUID>();
        world.getServer().runOnServer(server -> {
            // Insert unrelated candidates first. The old all-entity scan exhausted its
            // limit before reaching the three matching books later in the same loaded area.
            for (int i = 0; i < 64; i++) {
                var junk = new ItemEntity(server.overworld(), 392 + (i % 8) * .9, 80.4, 2 + (i / 8) * .9,
                        new ItemStack(Items.DIRT));
                junk.addTag("overhead_book_junk_qa"); junk.addTag("overhead_book_qa");
                junk.setNoGravity(true); junk.setNeverPickUp(); junk.setDeltaMovement(0, 0, 0);
                server.overworld().addFreshEntity(junk);
                crowdIds.add(junk.getUUID());
            }
            for (int i = 0; i < 16; i++) {
                var mob = new Pig(EntityTypes.PIG, server.overworld());
                mob.setPos(392 + (i % 4) * 2.5, 80.4, 2 + (i / 4) * 2.5);
                mob.setNoAi(true); mob.setNoGravity(true); mob.setSilent(true);
                mob.addTag("overhead_book_junk_qa");
                server.overworld().addFreshEntity(mob);
                crowdIds.add(mob.getUUID());
            }
            var keys = List.of(Enchantments.MENDING, Enchantments.FEATHER_FALLING, Enchantments.FROST_WALKER);
            for (int i = 0; i < keys.size(); i++) {
                var entity = new ItemEntity(server.overworld(), 398.7 + i * 1.3, 81.1, 8,
                        book(server, keys.get(i)));
                entity.addTag("overhead_book_qa");
                entity.setNoGravity(true); entity.setNeverPickUp();
                entity.setDeltaMovement(0, 0, 0);
                server.overworld().addFreshEntity(entity);
            }
        });
        settle(context, world);
        context.waitFor(client -> {
            int junk = 0, mobs = 0;
            for (var entity : client.level.entitiesForRendering()) {
                if (entity instanceof ItemEntity item && item.getItem().is(Items.DIRT)) junk++;
                if (entity instanceof Pig) mobs++;
            }
            return junk >= 64 && mobs >= 16;
        }, 100);
        context.runOnClient(client -> {
            if (!client.gui.hud.isHidden()) client.gui.hud.toggle();
            for (int tick = 0; tick < 24; tick++) books.tick(client, BASE, enabled);
        });
        context.waitFor(client -> {
            books.refreshFrozen(client, BASE, enabled);
            var drops = new ArrayList<Map<String, Object>>();
            int entities = 0;
            for (var entity : client.level.entitiesForRendering()) {
                entities++;
                if (entity instanceof ItemEntity item) drops.add(Map.of("id", item.getId(),
                        "position", item.position().toString(), "invisible", item.isInvisible(),
                        "materials", EnchantedBookEffects.materialsFor(item.getItem()).stream().map(Enum::name).toList()));
            }
            report.put("lastDroppedBookProbe", Map.of("loadedEntities", entities, "scanned", books.scannedEntities(),
                    "sources", books.sources(), "items", drops));
            return books.sources().stream().filter(source -> !source.held()).count() == 3;
        }, 100);
        require(context.computeOnClient(client -> books.snapshot().stream().map(AmbientQuad::material)
                        .filter(material -> material.name().startsWith("BOOK_")).distinct().count()) == 3,
                "Dropped books did not emit their three selected glyphs");
        require(context.computeOnClient(client -> books.scannedEntities()) == 3,
                "Unrelated items consumed matching-book candidate slots");
        report.put("crowdedBookSelection", Map.of("unrelatedItemsInsertedFirst", 64, "unrelatedMobsInsertedFirst", 16,
                "matchingBooksFound", 3, "matchingCandidatesReturned", 3,
                "assertion", "Unrelated nearby entities do not consume the matching-book candidate cap"));
        world.getServer().runOnServer(server -> {
            for (var id : crowdIds) {
                var entity = server.overworld().getEntityInAnyDimension(id);
                if (entity != null) entity.discard();
            }
        });
        settle(context, world);
        context.runOnClient(client -> books.refreshFrozen(client, BASE, enabled));
        capture(context, visible, context.computeOnClient(client -> books.snapshot()), output, captures,
                "enchanted-book-dropped-glyphs", false);
        context.runOnClient(client -> {
            require(books.scannedEntities() <= 64 && books.snapshot().size() <= 12, "Book effect exceeded Balanced caps");
            books.tick(client, BASE, only());
            require(books.snapshot().isEmpty() && books.trackedSources() == 0, "Disabling ambient motes retained book glyphs");
            books.tick(client, new SceneSettings(false, false, false, false, 0, 0, 0, 0, 0,
                    SceneSettings.Performance.BALANCED), enabled);
            require(books.snapshot().isEmpty(), "Activity zero retained book glyphs");
            books.clear();
            require(books.snapshot().isEmpty(), "Book lifecycle clear retained geometry");
        });
        world.getServer().runCommand("kill @e[type=minecraft:item,tag=overhead_book_qa]");
        world.getServer().runCommand("clear @p");
        settle(context, world);
        report.put("enchantedBooks", Map.of("heldThreeMatchingGlyphs", "passed", "unrelatedAndOrdinaryBooks", "zero glyphs",
                "droppedMatchingBooks", 3, "hiddenHeldHand", "zero glyphs", "frozenAnimation", "stable across 24 refreshes",
                "ambientMotesOffAndActivityZero", "zero glyphs", "lifecycleCleanup", "passed",
                "scope", "Only this disposable test world's held/dropped items were constructed; production effect only reads stacks"));
    }

    @SafeVarargs
    private static ItemStack book(MinecraftServer server, ResourceKey<Enchantment>... keys) {
        ItemStack stack = new ItemStack(Items.ENCHANTED_BOOK);
        var enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        for (var key : keys) enchantments.set(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), 1);
        stack.set(DataComponents.STORED_ENCHANTMENTS, enchantments.toImmutable());
        return stack;
    }

    private static List<AmbientQuad> study() {
        var faces = new ArrayList<AmbientQuad>();
        int index = 0;
        for (var material : AmbientQuad.Material.values()) {
            if (material.firstTile() < 15 || material.firstTile() >= 61) continue;
            for (int frame = 0; frame < material.frames(); frame++) {
                Vec3d center = new Vec3d(395.1 + (index % 8) * 1.4, 91.0 - (index / 8) * 1.35, -8);
                int tint = material.name().endsWith("_LEAF") ? 0xff9ace5b : material == AmbientQuad.Material.FIREFLY ? 0xfff5ffac : 0xffc8f2f2;
                faces.add(ParticleSpriteGeometry.billboard(center, new Vec3d(400, center.y(), 12), .5, .5, tint, material, frame));
                index++;
            }
        }
        return List.copyOf(faces);
    }

    private static void advance(ClientGameTestContext context, EnvironmentEffects effects, ExpandedSettings settings, int ticks) {
        context.runOnClient(client -> {
            for (int tick = 0; tick < ticks; tick++) {
                effects.tick(client, observed(client), BASE, settings, WIND);
                require(effects.lastBlockReads() <= EnvironmentEffects.maxBlockReads(BASE.performance()), "Sprite effects exceeded read cap");
                require(effects.snapshot().size() <= EnvironmentEffects.MAX_QUADS
                        && effects.activeParticles() <= 32 + BASE.performance().ordinal() * 48,
                        "Sprite effects exceeded geometry or particle cap");
            }
        });
    }

    private static void capture(ClientGameTestContext context, AtomicReference<List<AmbientQuad>> visible,
                                List<AmbientQuad> snapshot, Path output, List<Map<String, Object>> captures,
                                String name, boolean assertStableSky) throws Exception {
        Vec3d camera = context.computeOnClient(client -> observed(client).camera());
        visible.set(List.of()); context.waitTicks(4);
        Path before = screenshot(context, output, name + "-control-before");
        visible.set(snapshot); context.waitTicks(4);
        Path result = screenshot(context, output, name);
        visible.set(List.of()); context.waitTicks(4);
        Path after = screenshot(context, output, name + "-control-after");
        require(context.computeOnClient(client -> observed(client).camera().distanceTo(camera)) < .0001,
                "Camera moved between paired controls: " + name);
        var capture = new LinkedHashMap<String, Object>();
        capture.put("name", name); capture.put("screenshot", result.toString());
        capture.put("controlBefore", before.toString()); capture.put("controlAfter", after.toString());
        capture.put("quads", snapshot.size());
        capture.put("materials", snapshot.stream().map(q -> q.material().name()).distinct().sorted().toList());
        if (assertStableSky) {
            long changed = changedSkyPixels(before, result, after);
            capture.put("changedUpperFramePixelsAgainstBothControls", changed);
            require(changed >= 200, "Imported sprites did not reach the native framebuffer: " + changed);
        } else capture.put("pixelAssertion", "not asserted: world water animation or close foliage requires visual review");
        captures.add(capture);
    }

    private static long changedSkyPixels(Path before, Path result, Path after) throws Exception {
        try (NativeImage a = NativeImage.read(Files.newInputStream(before));
             NativeImage b = NativeImage.read(Files.newInputStream(result));
             NativeImage c = NativeImage.read(Files.newInputStream(after))) {
            long changed = 0;
            for (int y = 0; y < b.getHeight() * 3 / 4; y++) for (int x = 0; x < b.getWidth(); x++) {
                int color = b.getPixel(x, y);
                if (difference(color, a.getPixel(x, y)) > 24 && difference(color, c.getPixel(x, y)) > 24) changed++;
            }
            return changed;
        }
    }

    private static int difference(int a, int b) {
        return Math.abs((a & 255) - (b & 255)) + Math.abs(((a >>> 8) & 255) - ((b >>> 8) & 255))
                + Math.abs(((a >>> 16) & 255) - ((b >>> 16) & 255));
    }
    private static ExpandedSettings only(ExpandedSettings.Effect... enabled) {
        ExpandedSettings settings = ExpandedSettings.defaults();
        for (var effect : ExpandedSettings.Effect.values()) settings = settings.with(effect, false);
        for (var effect : enabled) settings = settings.with(effect, true);
        return settings;
    }
    private static Observation observed(Minecraft client) {
        Observation observation = OverheadClient.observe(client);
        if (observation == null) throw new AssertionError("No loaded observation for sprite fixture");
        return observation;
    }
    private static void settle(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("tick step 4"); context.waitTicks(10);
    }
    private static void aim(ClientGameTestContext context, Vec3d target) {
        context.runOnClient(client -> {
            var eye = client.player.getEyePosition();
            double dx = target.x() - eye.x, dy = target.y() - eye.y, dz = target.z() - eye.z;
            client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
            client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        }); context.waitTicks(4);
    }
    private static Path screenshot(ClientGameTestContext context, Path output, String name) {
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix()
                .withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
