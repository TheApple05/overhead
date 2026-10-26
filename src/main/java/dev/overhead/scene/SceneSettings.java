package dev.overhead.scene;

public record SceneSettings(boolean birds, boolean contrails, boolean aircraft, boolean meteors,
                            double activity, double birdDensity, double contrailFrequency,
                            double rareFrequency, double soundVolume, Performance performance) {
    public enum Performance {
        LOW(1, 12, 1, 64), BALANCED(3, 32, 2, 128), HIGH(3, 48, 2, 192);
        private final int groups, birds, trails, segments;
        Performance(int groups, int birds, int trails, int segments) {
            this.groups = groups; this.birds = birds; this.trails = trails; this.segments = segments;
        }
        public int maxGroups() { return groups; }
        public int maxBirds() { return birds; }
        public int maxTrails() { return trails; }
        public int maxSegments() { return segments; }
    }
    public static SceneSettings defaults() {
        return new SceneSettings(true, true, true, true, 1, 1, 1, 1, .12, Performance.BALANCED);
    }
    public SceneSettings sanitized() {
        return new SceneSettings(birds, contrails, aircraft, meteors, bounded(activity, 2, 1),
                bounded(birdDensity, 2, 1), bounded(contrailFrequency, 2, 1),
                bounded(rareFrequency, 2, 1), bounded(soundVolume, 1, .12),
                performance == null ? Performance.BALANCED : performance);
    }
    private static double bounded(double value, double maximum, double fallback) {
        return Double.isFinite(value) ? Math.clamp(value, 0, maximum) : fallback;
    }
}
