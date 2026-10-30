package dev.overhead.scene;

import java.util.List;

/** Immutable extraction data, safe to retain across subsequent simulation ticks. All angles are radians. */
public record SceneSnapshot(double timeSeconds, List<Bird> birds, List<Trail> trails,
                            List<Aircraft> aircraft, List<Meteor> meteors, List<SoundCue> sounds,
                            List<Rainbow> rainbows, List<Aurora> auroras, List<Satellite> satellites) {
    public SceneSnapshot {
        birds = List.copyOf(birds); trails = List.copyOf(trails); aircraft = List.copyOf(aircraft);
        meteors = List.copyOf(meteors); sounds = List.copyOf(sounds); rainbows = List.copyOf(rainbows);
        auroras = List.copyOf(auroras); satellites = List.copyOf(satellites);
    }
    /** Historical snapshots do not opt into modern sky scenery. */
    public SceneSnapshot(double timeSeconds, List<Bird> birds, List<Trail> trails,
                         List<Aircraft> aircraft, List<Meteor> meteors, List<SoundCue> sounds,
                         List<Rainbow> rainbows, List<Aurora> auroras) {
        this(timeSeconds, birds, trails, aircraft, meteors, sounds, rainbows, auroras, List.of());
    }
    public static SceneSnapshot empty(double time) {
        return new SceneSnapshot(time, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
    }
    public record Bird(long id, BirdType type, Vec3d previous, Vec3d position, float yaw, float pitch,
                       float bank, float wingAngle, float scale, float alpha) { }
    public record Trail(long id, List<Segment> segments) {
        public Trail { segments = List.copyOf(segments); }
    }
    public record Segment(Vec3d previous, Vec3d position, float width, float alpha, float warmth) { }
    public record Aircraft(long id, Vec3d previous, Vec3d position, float yaw, float alpha) { }
    public record Meteor(long id, Vec3d previous, Vec3d position, Vec3d tail, float alpha) { }
    public record SoundCue(BirdType type, Vec3d position, float volume) { }
    public record Rainbow(Vec3d center, float radius, float yaw, float alpha) { }
    public record Aurora(Vec3d center, float radius, float yaw, float alpha, float phase) { }
    /** One independently owned pass; a train is admitted to geometry as a whole. */
    public record Satellite(long id, boolean train, List<SatelliteLight> lights) {
        public Satellite { lights = List.copyOf(lights); }
    }
    public record SatelliteLight(Vec3d previous, Vec3d position, float alpha) { }
}
