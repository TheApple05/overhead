package dev.overhead.arrow;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.ARGB;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/** Adapted from tobinio/Real Arrow Tip (MIT), e2033a0; copyright (c) 2023.
 * See META-INF/licenses/real-arrow-tip.txt. Reads the same projectile as model selection. */
public record ArrowProjectileTintSource(int defaultColor) implements ItemTintSource {
    public static final MapCodec<ArrowProjectileTintSource> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            ExtraCodecs.RGB_COLOR_CODEC.fieldOf("default").forGetter(ArrowProjectileTintSource::defaultColor))
            .apply(instance, ArrowProjectileTintSource::new));

    @Override public int calculate(ItemStack stack, @Nullable ClientLevel world, @Nullable LivingEntity user) {
        int color = ArrowVisuals.colorFromStack(ArrowVisuals.projectile(stack, user));
        return ARGB.opaque(color == -1 ? defaultColor : color);
    }
    @Override public MapCodec<ArrowProjectileTintSource> type() { return CODEC; }
}
