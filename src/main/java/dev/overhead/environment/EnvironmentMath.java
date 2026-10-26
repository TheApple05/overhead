package dev.overhead.environment;

import dev.overhead.scene.Vec3d;
import java.util.function.IntBinaryOperator;

/** Small simulation rules kept independent of the game for deterministic verification. */
public final class EnvironmentMath {
    private EnvironmentMath() { }

    public static final int WAVE_BODY_SAMPLES = 48;
    public static final int WAVE_MIN_FETCH = 28;
    public static final int WAVE_MIN_WIDTH = 24;

    /** Local X points offshore; local Z runs along the coast. */
    public static Vec3d waveBodySample(int index) {
        if (index < 0 || index >= WAVE_BODY_SAMPLES) throw new IndexOutOfBoundsException(index);
        // Trace every offshore cell first, so a dam cannot be skipped between grid samples.
        if (index < WAVE_MIN_FETCH) return new Vec3d(index + 1, 0, 0);
        int grid = index - WAVE_MIN_FETCH;
        int lateral = switch (grid % 4) { case 0 -> -12; case 1 -> -6; case 2 -> 6; default -> 12; };
        return new Vec3d(4 + (grid / 4) * 6, 0, lateral);
    }

    /** Returns 1 for broad open water, 0 for a failed sample, -1 for unavailable client data. */
    public static int probeWaveBody(IntBinaryOperator sourceSurface) {
        for (int index = 0; index < WAVE_BODY_SAMPLES; index++) {
            Vec3d offset = waveBodySample(index);
            int result = sourceSurface.applyAsInt((int) offset.x(), (int) offset.z());
            if (result <= 0) return result < 0 ? -1 : 0;
        }
        return 1;
    }

    /** Shared wind can bend the fixed route slightly, but cannot turn surf away from its coast. */
    public static Vec3d waveDirection(Vec3d shoreNormal, Vec3d wind) {
        Vec3d side = new Vec3d(-shoreNormal.z(), 0, shoreNormal.x());
        double crosswind = Math.clamp(wind.x() * side.x() + wind.z() * side.z(), -1, 1);
        return shoreNormal.add(side.multiply(crosswind * .18)).normalized();
    }

    /**
     * Adapted from PigCart/cosy-critters MothParticle.tick at
     * 1403312ea3092f1583668b954c00e621afae9dba (MIT; bundled license).
     * Preserve its attraction outside the orbit, repulsion inside it, bounded speed,
     * and random steering. Use an explicit zero-speed guard and gentler acceleration.
     */
    public static Vec3d flutterVelocity(Vec3d position, Vec3d anchor, Vec3d velocity, Vec3d jitter) {
        Vec3d offset = anchor.subtract(position);
        double distance = offset.length();
        Vec3d next = velocity;
        if (distance > 1.4) next = next.add(offset.multiply(.009));
        else if (distance < .5) next = next.subtract(offset.multiply(.016));
        next = next.add(jitter.multiply(.007));
        double speed = next.length();
        if (speed < 1e-9) return new Vec3d(.025, 0, 0);
        return next.multiply(Math.clamp(speed, .018, .065) / speed);
    }

    /** A small wandering orbit shared by visible firefly cores and their local halos. */
    public static Vec3d glowPosition(Vec3d anchor, double phase, int age) {
        return anchor.add(Math.sin(age * .025 + phase) * .75,
                Math.sin(age * .017 + phase * 1.3) * .3,
                Math.cos(age * .021 + phase) * .65);
    }

    /**
     * Adapted from Superkat32/Tidal Wave.tick washing slowdown/bounce, and
     * particles/old/AbstractWaveParticle.tick return wash, at
     * d6434aa19ad4ddf31dbc0eec2f7f898ec305d785 (MIT; bundled license).
     * The return direction is explicit, so bounded cosmetic foam returns to the water.
     */
    public static double washSpeed(double previousSpeed, int washingAge) {
        if (washingAge <= 10) return Math.max(0, previousSpeed) * .875;
        if (washingAge >= 12 && washingAge <= 17) return Math.max(0, previousSpeed) * 1.2;
        if (washingAge >= 32) return -.018 * Math.min(1, (washingAge - 31) / 18.0);
        return Math.max(0, previousSpeed) * .9;
    }

    public static double envelope(int age, int lifetime, int fadeTicks) {
        if (age < 0 || age >= lifetime) return 0;
        return Math.min(1, Math.min((age + 1.0) / Math.max(1, fadeTicks), (lifetime - age) / (double) Math.max(1, fadeTicks)));
    }

    public static Vec3d cross(Vec3d a, Vec3d b) {
        return new Vec3d(a.y() * b.z() - a.z() * b.y(), a.z() * b.x() - a.x() * b.z(), a.x() * b.y() - a.y() * b.x());
    }
}
