package dev.overhead.environment;

/** Stable member spacing inside the original natural school's horizontal and depth envelope. */
public final class NaturalSchoolFormation {
    private static final double GOLDEN_ANGLE = 2.399963229728653;
    private static final double TAU = Math.PI * 2;
    private NaturalSchoolFormation() { }

    public record Member(double depth, double phase, double radialOffset) { }

    /** No camera or arrival-order input: a world-positioned school keeps its own loose formation. */
    public static Member member(long schoolId, int index) {
        if (index < 0) throw new IllegalArgumentException("Member index must be nonnegative");
        long hash = OceanHabitatLayout.mix(schoolId ^ OceanHabitatLayout.mix(index + 0x666f726d6174696fL));
        double rotation = OceanHabitatLayout.unit(OceanHabitatLayout.mix(schoolId ^ 0x7363686f6f6cL)) * TAU;
        double phase = index * GOLDEN_ANGLE + rotation + (OceanHabitatLayout.unit(hash) - .5) * .5;
        double originalRadius = (.15 + .35 * Math.sqrt((index % 24 + .5) / 24.0)) * 2.8;
        double radius = originalRadius * (.8 + .2 * OceanHabitatLayout.unit(OceanHabitatLayout.mix(hash + 1)));
        // Three jittered slices replace three exact planes, without going above/below the old envelope.
        double slice = .1 + .8 * OceanHabitatLayout.unit(OceanHabitatLayout.mix(hash + 2));
        double depth = -5.5 * (index % 3 + slice) / 3;
        return new Member(depth, phase, radius);
    }
}
