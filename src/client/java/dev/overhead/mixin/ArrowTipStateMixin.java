package dev.overhead.mixin;

import dev.overhead.arrow.ArrowTipState;
import net.minecraft.client.renderer.entity.state.TippableArrowRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Adapted from tobinio/Real Arrow Tip (MIT), e2033a0, copyright (c) 2023.
 * See META-INF/licenses/real-arrow-tip.txt. The carrier never changes an entity. */
@Mixin(TippableArrowRenderState.class)
public class ArrowTipStateMixin implements ArrowTipState {
    @Unique private int overhead$tipColor = -1;
    @Override public int overhead$arrowTipColor() { return overhead$tipColor; }
    @Override public void overhead$setArrowTipColor(int color) { overhead$tipColor = color; }
}
