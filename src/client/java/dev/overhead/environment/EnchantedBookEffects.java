package dev.overhead.environment;

import dev.overhead.config.ExpandedSettings;
import dev.overhead.render.AmbientQuad;
import dev.overhead.scene.SceneSettings;
import dev.overhead.scene.Vec3d;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Read-only decoration of already visible client item data. These original orbits use
 * three attributed book glyphs, without changing an item, inventory, entity or world.
 */
public final class EnchantedBookEffects {
    /** Maximum matching candidates returned by the loaded spatial query. The engine's
     * internal spatial/type visits are not separately instrumented or claimed here. */
    public static final int MAX_SCANNED_ENTITIES = 64;
    public static final double RADIUS = 16;
    public record Source(long key, Vec3d anchor, List<AmbientQuad.Material> materials, boolean held) {
        public Source { materials = List.copyOf(materials); }
    }
    private record GlyphKey(long source, int index) { }
    private ClientLevel level;
    private Vec3d previousCamera;
    private long ticks;
    private int scanned;
    private List<AmbientQuad> snapshot = List.of();
    private List<Source> sources = List.of();
    private Map<GlyphKey, AmbientQuad> previousFaces = Map.of();

    public static int maxQuads(SceneSettings.Performance performance) { return 8 + performance.ordinal() * 4; }
    public List<AmbientQuad> snapshot() { return snapshot; }
    public List<Source> sources() { return sources; }
    /** Matching nearby item candidates returned this tick, bounded by MAX_SCANNED_ENTITIES. */
    public int scannedEntities() { return scanned; }
    public int trackedSources() { return sources.size(); }
    public long animationTicks() { return ticks; }

    /** Only these three exact, positive stored enchantments have imported matching art. */
    public static List<AmbientQuad.Material> materialsFor(ItemStack item) {
        if (item == null || !item.is(Items.ENCHANTED_BOOK)) return List.of();
        var enchantments = item.get(DataComponents.STORED_ENCHANTMENTS);
        if (enchantments == null || enchantments.isEmpty()) return List.of();
        boolean mending = false, feather = false, frost = false;
        for (var enchantment : enchantments.keySet()) {
            if (enchantments.getLevel(enchantment) <= 0) continue;
            if (enchantment.is(Enchantments.MENDING)) mending = true;
            else if (enchantment.is(Enchantments.FEATHER_FALLING)) feather = true;
            else if (enchantment.is(Enchantments.FROST_WALKER)) frost = true;
        }
        var result = new ArrayList<AmbientQuad.Material>(3);
        if (mending) result.add(AmbientQuad.Material.BOOK_MENDING);
        if (feather) result.add(AmbientQuad.Material.BOOK_FEATHER_FALLING);
        if (frost) result.add(AmbientQuad.Material.BOOK_FROST_WALKER);
        return List.copyOf(result);
    }

    public void tick(Minecraft client, SceneSettings base, ExpandedSettings options) {
        if (!prepare(client, base, options)) return;
        ticks++;
        rebuild(client, base);
    }

    /** Rebuilds camera-facing quads and item membership without advancing their orbit clock. */
    public void refreshFrozen(Minecraft client, SceneSettings base, ExpandedSettings options) {
        if (prepare(client, base, options)) rebuild(client, base);
    }

    private boolean prepare(Minecraft client, SceneSettings base, ExpandedSettings options) {
        if (client.level == null || client.player == null || base.activity() <= 0 || !options.biomeMotes()) {
            clear(); return false;
        }
        Vec3d camera = from(client.gameRenderer.mainCamera().position());
        if (!camera.isFinite()) { clear(); return false; }
        if (level != client.level || (previousCamera != null && previousCamera.distanceTo(camera) > 128)) clear();
        level = client.level; previousCamera = camera;
        return true;
    }

    private void rebuild(Minecraft client, SceneSettings base) {
        Vec3d camera = from(client.gameRenderer.mainCamera().position());
        var selected = new ArrayList<Source>();
        if (!client.player.isSpectator() && client.getCameraEntity() == client.player
                && (!client.options.getCameraType().isFirstPerson() || !client.gui.hud.isHidden())) {
            addHeld(selected, client, true);
            addHeld(selected, client, false);
        }
        var dropped = new ArrayList<Source>();
        scanned = 0;
        var nearbyItems = new ArrayList<ItemEntity>();
        level.getEntities(EntityTypeTest.forClass(ItemEntity.class),
                AABB.ofSize(new Vec3(camera.x(), camera.y(), camera.z()), RADIUS * 2, RADIUS * 2, RADIUS * 2),
                item -> !item.isRemoved() && !item.isInvisible() && item.getItem().is(Items.ENCHANTED_BOOK)
                        && from(item.position()).distanceTo(camera) <= RADIUS && !materialsFor(item.getItem()).isEmpty(),
                nearbyItems, MAX_SCANNED_ENTITIES);
        for (var item : nearbyItems) {
            scanned++;
            if (item.isRemoved() || item.isInvisible()) continue;
            Vec3d position = from(item.position());
            if (!position.isFinite() || position.distanceTo(camera) > RADIUS) continue;
            var materials = materialsFor(item.getItem());
            if (!materials.isEmpty()) dropped.add(new Source(((long) item.getId() << 2) | 2,
                    position.add(0, .24, 0), materials, false));
        }
        dropped.sort(Comparator.comparingDouble(source -> source.anchor.distanceTo(camera)));
        selected.addAll(dropped);
        var quads = new ArrayList<AmbientQuad>();
        var raw = new HashMap<GlyphKey, AmbientQuad>();
        var emitted = new ArrayList<Source>();
        int cap = maxQuads(base.performance());
        for (Source source : selected) {
            if (quads.size() >= cap) break;
            emitted.add(source);
            double phase = phase(source.key);
            for (int glyph = 0; glyph < 3 && quads.size() < cap; glyph++) {
                var material = source.materials.get(glyph % source.materials.size());
                double angle = ticks * .035 + phase + glyph * Math.PI * 2 / 3;
                double orbit = source.held ? .10 : .20;
                Vec3d center = source.anchor.add(Math.cos(angle) * orbit,
                        .04 + Math.sin(angle * 1.4 + phase) * (source.held ? .025 : .055), Math.sin(angle) * orbit);
                double fade = Math.clamp((RADIUS - center.distanceTo(camera)) / 3, 0, 1);
                int alpha = (int) ((145 + 35 * Math.sin(angle + phase)) * fade);
                double radius = source.held ? .04 : .075;
                var face = ParticleSpriteGeometry.billboard(center, camera, radius, radius,
                        (alpha << 24) | 0xffffff, material, 0);
                var key = new GlyphKey(source.key, glyph);
                var old = previousFaces.get(key);
                raw.put(key, face);
                // Item replacement and teleports cannot stretch an old glyph through the world.
                if (old != null && old.material() == material && old.a().distanceTo(face.a()) < .75)
                    face = face.withPrevious(old);
                quads.add(face);
            }
        }
        snapshot = List.copyOf(quads);
        sources = List.copyOf(emitted);
        previousFaces = Map.copyOf(raw);
    }

    private static void addHeld(List<Source> selected, Minecraft client, boolean mainHand) {
        var stack = mainHand ? client.player.getMainHandItem() : client.player.getOffhandItem();
        var materials = materialsFor(stack);
        if (materials.isEmpty()) return;
        int hand = (client.player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1) * (mainHand ? 1 : -1);
        Vec3d forward = from(client.player.getViewVector(1));
        double yaw = Math.toRadians(client.player.getYRot());
        Vec3d right = new Vec3d(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3d anchor;
        if (client.options.getCameraType().isFirstPerson()) {
            Vec3d camera = from(client.gameRenderer.mainCamera().position());
            // This stays by the held book rather than orbiting the player's face. Vanilla
            // continues to own equip/swing animation and draws the actual unchanged item.
            Vec3d up = new Vec3d(right.y() * forward.z() - right.z() * forward.y(),
                    right.z() * forward.x() - right.x() * forward.z(),
                    right.x() * forward.y() - right.y() * forward.x()).normalized();
            anchor = camera.add(forward.multiply(.56)).add(right.multiply(hand * .27)).add(up.multiply(-.29));
        } else {
            anchor = from(client.player.position()).add(right.multiply(hand * .34)).add(0, 1.03, 0);
        }
        selected.add(new Source(((long) client.player.getId() << 2) | (mainHand ? 0 : 1), anchor, materials, true));
    }

    public void clear() {
        level = null; previousCamera = null; ticks = 0; scanned = 0;
        snapshot = List.of(); sources = List.of(); previousFaces = Map.of();
    }

    private static double phase(long id) {
        long value = id * 0x9e3779b97f4a7c15L;
        value ^= value >>> 33;
        return (value >>> 11) * 0x1.0p-53 * Math.PI * 2;
    }
    private static Vec3d from(Vec3 point) { return new Vec3d(point.x, point.y, point.z); }
}
