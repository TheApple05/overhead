package dev.overhead.arrow;

import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.pack.PackActivationType;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.color.item.ItemTintSources;
import net.minecraft.client.renderer.item.properties.select.SelectItemModelProperties;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;

/**
 * Small client-only adaptation of tobinio's MIT Real Arrow Tip.
 * Upstream e2033a0d81e91a218bb0fce13f2aefc45abe3f6b, copyright (c) 2023.
 * See META-INF/licenses/real-arrow-tip.txt and real-arrow-tip-notice.txt.
 */
public final class ArrowVisuals {
    public static final Identifier PACK_ID = id("arrow_art");
    public static final Identifier BASE_TEXTURE = id("textures/entity/projectiles/tipped_arrow.png");
    public static final Identifier HEAD_TEXTURE = id("textures/entity/projectiles/tipped_arrow_head.png");
    private static volatile boolean active;
    private static final boolean EXTERNAL_ARROW_TIP = FabricLoader.getInstance().isModLoaded("real-arrow-tip");
    private ArrowVisuals() { }

    public static void initialize() {
        SelectItemModelProperties.ID_MAPPER.put(id("arrow_charge_type"), ArrowChargeTypeProperty.TYPE);
        ItemTintSources.ID_MAPPER.put(id("arrow_projectile"), ArrowProjectileTintSource.CODEC);
        FabricLoader.getInstance().getModContainer("overhead").ifPresent(mod ->
                ResourceLoader.registerBuiltinPack(PACK_ID, mod,
                        Component.literal("Overhead: Detailed bows and arrows"), PackActivationType.DEFAULT_ENABLED));
        ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloadListener(id("arrow_art_state"), new SimpleReloadListener<Boolean>() {
            @Override protected Boolean prepare(PreparableReloadListener.SharedState state) {
                return state.resourceManager().getResource(id("arrow_art.marker")).isPresent();
            }
            @Override protected void apply(Boolean enabled, PreparableReloadListener.SharedState state) { active = enabled; }
        });
    }

    public static boolean active() { return active; }
    /** A separately installed Real Arrow Tip owns its entity pass to avoid duplicate overlays. */
    public static boolean renderEntityTips() { return active && !EXTERNAL_ARROW_TIP; }
    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath("overhead", path); }

    public static int colorFromStack(ItemStack stack) {
        var potion = stack.get(DataComponents.POTION_CONTENTS);
        // Keep presence separate from alpha: opaque white is -1 in ARGB, which
        // would collide with the no-potion sentinel and choose the fallback tint.
        return potion == null ? -1 : potion.getColor() & 0xffffff;
    }

    /** Read-only selection: never constructs a projectile entity to guess a mob's arrow. */
    public static ItemStack projectile(ItemStack weapon, LivingEntity user) {
        if (weapon.is(Items.BOW)) return user == null ? ItemStack.EMPTY : user.getProjectile(weapon);
        var charged = weapon.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);
        return charged.itemCopies().findFirst().orElse(ItemStack.EMPTY);
    }

    public static String projectileType(ItemStack stack) {
        if (stack.isEmpty()) return "none";
        if (stack.is(Items.ARROW) && colorFromStack(stack) != -1) return "minecraft:tipped_arrow";
        return stack.getItem().builtInRegistryHolder().getRegisteredName();
    }
}
