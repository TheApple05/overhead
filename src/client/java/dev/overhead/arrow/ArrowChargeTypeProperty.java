package dev.overhead.arrow;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.select.SelectItemModelProperty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Adapted from tobinio/Real Arrow Tip (MIT), e2033a0; copyright (c) 2023.
 * See META-INF/licenses/real-arrow-tip.txt. No gameplay/projectile construction. */
public record ArrowChargeTypeProperty() implements SelectItemModelProperty<String> {
    public static final SelectItemModelProperty.Type<ArrowChargeTypeProperty, String> TYPE =
            SelectItemModelProperty.Type.create(MapCodec.unit(new ArrowChargeTypeProperty()), Codec.STRING);

    @Override public String get(ItemStack stack, @Nullable ClientLevel world, @Nullable LivingEntity user,
                                 int seed, ItemDisplayContext context) {
        return ArrowVisuals.projectileType(ArrowVisuals.projectile(stack, user));
    }
    @Override public Codec<String> valueCodec() { return Codec.STRING; }
    @Override public SelectItemModelProperty.Type<ArrowChargeTypeProperty, String> type() { return TYPE; }
}
