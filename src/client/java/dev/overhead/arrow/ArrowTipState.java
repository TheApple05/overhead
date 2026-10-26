package dev.overhead.arrow;

/** Client render-state color carrier, adapted from tobinio/Real Arrow Tip (MIT),
 * e2033a0, copyright (c) 2023; see META-INF/licenses/real-arrow-tip.txt. */
public interface ArrowTipState {
    int overhead$arrowTipColor();
    void overhead$setArrowTipColor(int color);
}
