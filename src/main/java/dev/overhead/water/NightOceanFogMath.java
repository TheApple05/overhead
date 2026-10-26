package dev.overhead.water;

/** Pure color/distance shaping applied after vanilla underwater vision normalization. */
public final class NightOceanFogMath {
    private NightOceanFogMath() { }
    public record Color(double red, double green, double blue) { }

    /** Minecraft clock fraction: noon .25, sunset .5, midnight .75 and dawn 1/0. */
    public static double nightWeight(double dayFraction) {
        if (!Double.isFinite(dayFraction)) return 0;
        double day = dayFraction - Math.floor(dayFraction);
        return smooth((day - .5) / .10) * (1 - smooth((day - .93) / .07));
    }

    public static Color color(Color original, double dayFraction, double depth, double strength, double rain, double thunder) {
        if (original == null || !Double.isFinite(original.red) || !Double.isFinite(original.green)
                || !Double.isFinite(original.blue)) return original;
        double activity = nightWeight(dayFraction) * strengthWeight(strength);
        if (activity <= 0) return original;
        double deep = smooth(finiteClamp(depth / 32));
        double weather = 1 - .14 * finiteClamp(rain) - .10 * finiteClamp(thunder);
        // A readable teal water body leaves luminous cyan/violet silhouettes room to contrast.
        // These are final fog values: changing the biome base color alone would be normalized
        // back toward saturated brightness by vanilla's fully adapted underwater vision.
        double red = (.014 - .005 * deep) * weather;
        double green = (.145 - .062 * deep) * weather;
        double blue = (.183 - .063 * deep) * weather;
        double amount = activity * (.97 + .02 * deep);
        return new Color(mix(original.red, red, amount), mix(original.green, green, amount), mix(original.blue, blue, amount));
    }

    /** Keep adaptation and any longer companion range; a short range grows by at most 35%. */
    public static double distanceEnd(double original, double dayFraction, double strength) {
        if (!Double.isFinite(original) || original <= 0 || original >= 64) return original;
        double target = Math.min(64, original * 1.35);
        return mix(original, target, nightWeight(dayFraction) * strengthWeight(strength));
    }

    private static double strengthWeight(double strength) { return finiteClamp(strength / .35); }
    private static double finiteClamp(double value) { return Double.isFinite(value) ? Math.clamp(value, 0, 1) : 0; }
    private static double smooth(double value) { double t = finiteClamp(value); return t * t * (3 - 2 * t); }
    private static double mix(double original, double target, double amount) { return original + (target - original) * amount; }
}
