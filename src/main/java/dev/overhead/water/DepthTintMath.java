package dev.overhead.water;

import java.util.function.IntPredicate;

/** Original, bounded depth-to-shade rules. Independent of Minecraft and upstream Bathymetry code. */
public final class DepthTintMath {
    public static final int MAX_DEPTH = 12;
    public static final double DEFAULT_STRENGTH = .35;

    private DepthTintMath() { }

    /** The predicate receives a nonnegative distance below the surface, never beyond the world bottom. */
    public static int columnDepth(int surfaceY, int minimumY, IntPredicate waterAtDepth) {
        long available = (long) surfaceY - minimumY + 1;
        int limit = (int) Math.clamp(available, 0L, (long) MAX_DEPTH);
        int depth = 0;
        while (depth < limit && waterAtDepth.test(depth)) depth++;
        return depth;
    }

    /** A small fixed stencil softens depth cliffs while keeping the current column dominant. */
    public static double smoothDepth(double center, double north, double east, double south, double west) {
        return (boundedDepth(center) * 4 + boundedDepth(north) + boundedDepth(east)
                + boundedDepth(south) + boundedDepth(west)) / 8;
    }

    /** Scale every RGB component equally and preserve the existing alpha byte and biome/resource-pack hue. */
    public static int tint(int original, double depth, double strength) {
        double fraction = Math.clamp((boundedDepth(depth) - 2) / (MAX_DEPTH - 2), 0, 1);
        double ramp = fraction * fraction * (3 - 2 * fraction);
        double brightness = 1 - normalizeStrength(strength) * ramp;
        int red = (int) Math.round(((original >>> 16) & 255) * brightness);
        int green = (int) Math.round(((original >>> 8) & 255) * brightness);
        int blue = (int) Math.round((original & 255) * brightness);
        return (original & 0xFF000000) | (red << 16) | (green << 8) | blue;
    }

    public static double normalizeStrength(double strength) {
        return Double.isFinite(strength) ? Math.clamp(strength, 0, 1) : DEFAULT_STRENGTH;
    }

    private static double boundedDepth(double depth) {
        return Double.isFinite(depth) ? Math.clamp(depth, 0, MAX_DEPTH) : 0;
    }
}
