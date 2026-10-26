package dev.overhead.environment;

import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class NaturalSchoolFormationTest {
    @Test void naturalMembersStayInsideTheOriginalSchoolEnvelope() {
        for (long id : new long[]{0, 1, -1, Long.MIN_VALUE, Long.MAX_VALUE, 0x70656c61676963L}) {
            for (int index = 0; index < 96; index++) {
                var member = NaturalSchoolFormation.member(id, index);
                double oldRadius = (.15 + .35 * Math.sqrt((index % 24 + .5) / 24.0)) * 2.8;
                assertTrue(Double.isFinite(member.phase()));
                assertTrue(member.radialOffset() >= oldRadius * .8 && member.radialOffset() <= oldRadius,
                        "Spacing contracts the prior radial envelope instead of expanding water validation bounds");
                assertTrue(member.depth() >= -5.5 && member.depth() <= 0,
                        "Jitter must remain inside the original three-plane depth envelope");
                int slice = (int) Math.floor(-member.depth() / (5.5 / 3));
                assertEquals(index % 3, slice, "A stratified school keeps members distributed through its depth");
            }
        }
    }

    @Test void schoolsKeepStableDistinctFormationsWithoutRepeatedDepthPlanes() {
        var formations = new HashSet<NaturalSchoolFormation.Member>();
        var depths = new HashSet<Double>();
        for (long id = 0; id < 64; id++) for (int index = 0; index < 10; index++) {
            var member = NaturalSchoolFormation.member(id, index);
            assertEquals(member, NaturalSchoolFormation.member(id, index));
            formations.add(member);
            depths.add(member.depth());
        }
        assertEquals(640, formations.size(), "Schools must not repeat the same member angles and radii");
        assertTrue(depths.size() > 600, "Depths vary across members instead of forming three repeated flat ranks");
        assertThrows(IllegalArgumentException.class, () -> NaturalSchoolFormation.member(0, -1));
    }
}
