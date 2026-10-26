package dev.overhead.qa;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.overhead.arrow.ArrowChargeTypeProperty;
import dev.overhead.arrow.ArrowProjectileTintSource;
import dev.overhead.arrow.ArrowTipState;
import dev.overhead.arrow.ArrowVisuals;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.TippableArrowRenderer;
import net.minecraft.client.renderer.entity.state.TippableArrowRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;

/** Real game item-model/renderer and reload checks, confined to a disposable QA world. */
public final class ArrowVisualFixture {
    private ArrowVisualFixture() { }
    private record Case(String name, boolean bow, String ammo, int tint, boolean multishot) { }
    private static final List<Case> CASES = List.of(
            new Case("bow-regular", true, "regular", -1, false),
            new Case("bow-spectral", true, "spectral", -1, false),
            new Case("bow-tipped-black", true, "tipped", 0, false),
            new Case("bow-tipped-white", true, "tipped", 0xFFFFFF, false),
            new Case("bow-legacy-white", true, "legacy", 0xFFFFFF, false),
            new Case("crossbow-regular", false, "regular", -1, false),
            new Case("crossbow-spectral", false, "spectral", -1, false),
            new Case("crossbow-tipped", false, "tipped", 0x36CD78, false),
            new Case("crossbow-tipped-black", false, "tipped", 0, false),
            new Case("crossbow-tipped-white", false, "tipped", 0xFFFFFF, false),
            new Case("crossbow-legacy-white", false, "legacy", 0xFFFFFF, false),
            new Case("crossbow-multishot-regular", false, "regular", -1, true),
            new Case("crossbow-multishot-spectral", false, "spectral", -1, true),
            new Case("crossbow-multishot-tipped", false, "tipped", 0x36CD78, true));

    public static void run(ClientGameTestContext context, TestSingleplayerContext world, Path output) throws Exception {
        Files.createDirectories(output);
        long started = System.nanoTime();
        var report = new LinkedHashMap<String, Object>();
        var captures = new ArrayList<Map<String, Object>>();
        var originalPacks = context.computeOnClient(client -> client.getResourcePackRepository().getSelectedPacks()
                .stream().map(pack -> pack.getId()).toList());
        boolean hidden = context.computeOnClient(client -> client.gui.hud.isHidden());
        Path log = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("logs/latest.log"));
        long logOffset = Files.exists(log) ? Files.size(log) : 0;
        report.put("scope", "Actual selected-ammunition bow/crossbow states, including Multishot and black/white custom-color regressions; native on/off images and baked quad/tint submission probes. Constructed client-game-test items and projectiles are confined to this disposable world. No firing, damage, performance or natural spawning claim.");
        report.put("itemStateCount", CASES.size());
        report.put("captures", captures);
        var versions = new LinkedHashMap<String, String>();
        for (String id : List.of("minecraft", "fabricloader", "fabric-api", "sodium", "iris", "real-arrow-tip", "overhead"))
            versions.put(id, FabricLoader.getInstance().getModContainer(id).map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("absent"));
        report.put("modVersions", versions);
        report.put("status", "running");
        report.put("defaultSelectedPacks", originalPacks);
        var signatures = new LinkedHashMap<String, String>();
        var entityIds = new AtomicReference<List<Integer>>(List.of());
        try {
            require(originalPacks.contains(ArrowVisuals.PACK_ID.toString()) && context.computeOnClient(client -> ArrowVisuals.active()),
                    "Detailed bow/arrow pack was not active by default");
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("gamemode creative @p");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("time set 6000");
            world.getServer().runCommand("tp @p 600 80 12 180 0");
            settle(context, world);
            world.getConnection().waitForChunksRender(false);
            world.getServer().runCommand("fill 584 79 -8 616 79 24 minecraft:smooth_stone");
            world.getServer().runCommand("fill 594 80 7 606 85 7 minecraft:white_concrete");
            world.getServer().runCommand("tp @p 600 80 12 180 0");
            context.runOnClient(client -> {
                if (client.gui.hud.isHidden()) client.gui.hud.toggle();
                client.player.getAbilities().flying = true;
                client.player.onUpdateAbilities();
            });
            settle(context, world);
            stageArrows(world, entityIds);
            settle(context, world);
            context.waitFor(client -> entityIds.get().stream().allMatch(id -> client.level.getEntity(id) instanceof Arrow), 100);
            for (boolean enabled : List.of(true, false)) {
                if (!enabled) setPack(context, false);
                require(context.computeOnClient(client -> ArrowVisuals.active()) == enabled, "Pack marker disagrees after reload");
                for (Case example : CASES) {
                    equip(context, world, example);
                    Map<String, Object> probe = context.computeOnClient(client -> inspectItem(client, example));
                    String signature = (String) probe.get("signature");
                    if (enabled) signatures.put(example.name, signature);
                    else require(!signature.equals(signatures.get(example.name)), "Disabling the pack did not restore a different baked model: " + example.name);
                    var entry = new LinkedHashMap<String, Object>(probe);
                    entry.put("name", example.name); entry.put("packEnabled", enabled);
                    entry.put("screenshot", screenshot(context, output, example.name + (enabled ? "-pack-on" : "-pack-off")).toString());
                    captures.add(entry);
                }
                if (enabled) {
                    require(!signatures.get("bow-regular").equals(signatures.get("bow-spectral")), "Drawn bow ignored spectral ammunition");
                    require(!signatures.get("bow-regular").equals(signatures.get("bow-tipped-black")), "Drawn bow ignored tipped ammunition");
                    for (String ammo : List.of("regular", "spectral", "tipped"))
                        require(!signatures.get("crossbow-" + ammo).equals(signatures.get("crossbow-multishot-" + ammo)),
                                "Multishot did not select its distinct baked geometry: " + ammo);
                }
                clearHands(context, world);
                var entities = context.computeOnClient(client -> inspectArrows(client, entityIds.get(), enabled));
                captures.add(Map.of("name", "projectile-tips", "packEnabled", enabled, "probes", entities,
                        "screenshot", screenshot(context, output, "projectile-tips" + (enabled ? "-pack-on" : "-pack-off")).toString()));
            }
            setPack(context, true);
            require(context.computeOnClient(client -> ArrowVisuals.active() && ArrowVisuals.renderEntityTips()), "Restoring the pack did not restore the entity overlay");
            report.put("restoredArrowProbes", context.computeOnClient(client -> inspectArrows(client, entityIds.get(), true)));
            report.put("reloadRestore", "passed; original selected pack and overlay returned");
            if (Files.exists(log)) {
                byte[] bytes = Files.readAllBytes(log);
                String added = new String(bytes, (int) Math.min(logOffset, bytes.length),
                        bytes.length - (int) Math.min(logOffset, bytes.length), java.nio.charset.StandardCharsets.UTF_8);
                var errors = added.lines().filter(line -> line.matches("(?i).*(bow|arrow|bray|overhead:arrow).*"))
                        .filter(line -> line.matches("(?i).*(failed to load|unable to load|missing model|missing texture|couldn.t parse|error).*"))
                        .limit(30).toList();
                report.put("arrowResourceErrorsSinceFixtureStart", errors);
                require(errors.isEmpty(), "Arrow model/reload errors: " + errors);
            }
            report.put("status", "native_models_tints_overlay_and_pack_reload_passed_visual_review_required");
        } catch (Exception | AssertionError failure) {
            report.put("status", "failed"); report.put("failure", failure.toString()); throw failure;
        } finally {
            try {
                boolean selectionChanged = context.computeOnClient(client -> !client.getResourcePackRepository().getSelectedPacks()
                        .stream().map(pack -> pack.getId()).toList().equals(originalPacks));
                if (selectionChanged) {
                    context.runOnClient(client -> client.getResourcePackRepository().setSelected(originalPacks));
                    reload(context);
                }
                context.runOnClient(client -> { if (client.gui.hud.isHidden() != hidden) client.gui.hud.toggle(); });
                world.getServer().runCommand("kill @e[tag=overhead_arrow_qa]");
                world.getServer().runCommand("clear @p");
            } finally {
                report.put("fixtureWallSeconds", (System.nanoTime() - started) / 1_000_000_000.0);
                Files.writeString(output.resolve("arrow-visual-report.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
            }
        }
    }

    private static Map<String, Object> inspectItem(Minecraft client, Case example) {
        ItemStack weapon = client.player.getMainHandItem();
        if (example.bow && !client.player.isUsingItem()) client.player.startUsingItem(InteractionHand.MAIN_HAND);
        String expected = "minecraft:" + (example.ammo.equals("regular") ? "arrow" : example.ammo.equals("spectral") ? "spectral_arrow" : "tipped_arrow");
        String selected = new ArrowChargeTypeProperty().get(weapon, client.level, client.player, 0, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND);
        require(expected.equals(selected), "Actual ammunition selection differs for " + example.name + ": " + selected);
        int tint = new ArrowProjectileTintSource(0xFFFFFF).calculate(weapon, client.level, client.player);
        require(tint == (example.tint == -1 ? 0xFFFFFFFF : 0xFF000000 | example.tint), "Projectile tint differs for " + example.name);
        String definitionSource = client.getResourceManager().getResource(Identifier.withDefaultNamespace(
                "items/" + (example.bow ? "bow" : "crossbow") + ".json")).orElseThrow().sourcePackId();
        require(definitionSource.contains("arrow_art") == ArrowVisuals.active(), "The active item definition came from the wrong resource pack: " + definitionSource);
        var state = new ItemStackRenderState();
        client.getItemModelResolver().updateForLiving(state, weapon, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, client.player);
        require(!state.isEmpty(), "Native item model resolved to empty state: " + example.name);
        Probe probe = new Probe();
        state.submit(new PoseStack(), probe.collector(), 15728880, OverlayTexture.NO_OVERLAY, 0);
        require(probe.quads > 0 && probe.sprites.stream().noneMatch(sprite -> sprite.contains("missingno")), "Missing baked geometry/texture: " + example.name);
        if (ArrowVisuals.active() && example.tint != -1) require(probe.tints.contains(tint), "Selected model omitted actual projectile tint: " + example.name);
        return Map.of("selectedProjectile", selected, "tintArgb", Integer.toHexString(tint), "quadCount", probe.quads,
                "sprites", probe.sprites, "tintLayers", probe.tints, "signature", probe.signature(), "usingItem", client.player.isUsingItem(),
                "itemDefinitionSource", definitionSource);
    }

    private static List<Map<String, Object>> inspectArrows(Minecraft client, List<Integer> ids, boolean enabled) {
        var result = new ArrayList<Map<String, Object>>();
        for (int index = 0; index < ids.size(); index++) {
            Arrow arrow = (Arrow) client.level.getEntity(ids.get(index));
            var renderer = (TippableArrowRenderer) client.getEntityRenderDispatcher().getRenderer(arrow);
            TippableArrowRenderState state = renderer.createRenderState();
            renderer.extractRenderState(arrow, state, 0);
            require(state instanceof ArrowTipState, "Arrow render-state mixin was not applied");
            require(((ArrowTipState) state).overhead$arrowTipColor() == arrow.getColor(), "Server-provided arrow color was lost");
            if (enabled && index == 1) require(state.isTipped && arrow.getColor() == 0, "Black custom tip was treated as untipped");
            Probe probe = new Probe();
            renderer.submit(state, new PoseStack(), probe.collector(), new CameraRenderState());
            int expected = enabled && arrow.getColor() != -1 ? 2 : 1;
            require(probe.modelTints.size() == expected, "Wrong number of projectile model/overlay passes: " + probe.modelTints);
            if (expected == 2) require(probe.modelTints.contains(0xFF000000 | arrow.getColor()), "Submitted overlay lost its tint, including black");
            result.add(Map.of("entityId", arrow.getId(), "serverColor", arrow.getColor(), "isTipped", state.isTipped,
                    "modelPasses", probe.modelTints.size(), "modelTints", probe.modelTints));
        }
        return result;
    }

    private static void equip(ClientGameTestContext context, TestSingleplayerContext world, Case example) {
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            player.stopUsingItem();
            ItemStack ammo = ammo(example.ammo, example.tint);
            ItemStack weapon = new ItemStack(example.bow ? Items.BOW : Items.CROSSBOW);
            if (!example.bow) weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.ofNonEmpty(
                    example.multishot ? List.of(ammo.copy(), ammo.copy(), ammo.copy()) : List.of(ammo.copy())));
            if (example.multishot) {
                var enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
                enchantments.set(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MULTISHOT), 1);
                weapon.set(DataComponents.ENCHANTMENTS, enchantments.toImmutable());
            }
            player.setItemSlot(EquipmentSlot.MAINHAND, weapon); player.setItemSlot(EquipmentSlot.OFFHAND, ammo);
            if (example.bow) player.startUsingItem(InteractionHand.MAIN_HAND);
        });
        settle(context, world);
        context.runOnClient(client -> {
            client.player.stopUsingItem();
            if (example.bow) client.player.startUsingItem(InteractionHand.MAIN_HAND);
        });
        context.waitTicks(3);
    }

    private static ItemStack ammo(String kind, int color) {
        ItemStack result = new ItemStack(kind.equals("regular") || kind.equals("legacy") ? Items.ARROW : kind.equals("spectral") ? Items.SPECTRAL_ARROW : Items.TIPPED_ARROW);
        if (color != -1) result.set(DataComponents.POTION_CONTENTS, new PotionContents(Optional.empty(), Optional.of(color), List.of(), Optional.empty()));
        return result;
    }

    private static void stageArrows(TestSingleplayerContext world, AtomicReference<List<Integer>> ids) {
        world.getServer().runOnServer(server -> {
            var created = new ArrayList<Integer>();
            for (int index = 0; index < 4; index++) {
                Arrow arrow = new Arrow(server.overworld(), 598.8 + index * .8, 81.4, 9,
                        ammo(index == 0 ? "regular" : "tipped", index == 0 ? -1 : index == 1 ? 0 : index == 2 ? 0x36CD78 : 0xFFFFFF), null);
                arrow.setNoGravity(true); arrow.setDeltaMovement(0, 0, 0); arrow.setYRot(45); arrow.setXRot(-15);
                arrow.addTag("overhead_arrow_qa"); server.overworld().addFreshEntity(arrow); created.add(arrow.getId());
            }
            ids.set(List.copyOf(created));
        });
    }

    private static void clearHands(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst(); player.stopUsingItem();
            player.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY); player.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
        });
        settle(context, world);
    }

    private static void setPack(ClientGameTestContext context, boolean enabled) {
        context.runOnClient(client -> {
            var selected = new ArrayList<>(client.getResourcePackRepository().getSelectedPacks().stream().map(pack -> pack.getId()).toList());
            selected.remove(ArrowVisuals.PACK_ID.toString()); if (enabled) selected.add(ArrowVisuals.PACK_ID.toString());
            client.getResourcePackRepository().setSelected(selected);
        });
        reload(context);
    }

    private static void reload(ClientGameTestContext context) {
        var future = context.computeOnClient(Minecraft::reloadResourcePacks);
        context.waitFor(client -> future.isDone(), 600); future.join();
        context.waitFor(client -> client.gui.overlay() == null, 200); context.waitTicks(2);
    }
    private static void settle(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("tick step 2"); context.waitTicks(5);
    }
    private static Path screenshot(ClientGameTestContext context, Path output, String name) {
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withDestinationDir(output).withSize(1920, 1080).withDeltaTicks(0));
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    /** Observes actual baked quad and entity-model submissions; never changes production rendering. */
    private static final class Probe {
        int quads;
        final TreeSet<String> sprites = new TreeSet<>();
        final List<Integer> tints = new ArrayList<>(), modelTints = new ArrayList<>();
        final StringBuilder geometry = new StringBuilder();
        SubmitNodeCollector collector() {
            return (SubmitNodeCollector) Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(), new Class<?>[]{SubmitNodeCollector.class}, (proxy, method, args) -> {
                if (method.getName().equals("order")) return proxy;
                if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
                if (method.getName().equals("submitItem")) {
                    for (int tint : (int[]) args[5]) tints.add(tint);
                    for (var quad : ((ItemQuads) args[6]).all()) {
                        quads++; String sprite = quad.materialInfo().sprite().contents().name().toString(); sprites.add(sprite);
                        geometry.append(sprite).append(quad.materialInfo().tintIndex());
                        for (int vertex = 0; vertex < 4; vertex++) geometry.append(quad.position(vertex)).append(quad.packedUV(vertex));
                    }
                } else if (method.getName().equals("submitModel")) modelTints.add((Integer) args[6]);
                return null;
            });
        }
        String signature() {
            try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((geometry + tints.toString()).getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
            catch (Exception impossible) { throw new IllegalStateException(impossible); }
        }
    }
}
