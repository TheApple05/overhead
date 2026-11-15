package dev.overhead.render;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class OptionalPipelineAssignmentsTest {
    @Test void bothDepthConventionsMustSucceedBeforeEmissionIsReady() {
        var assignments = new OptionalPipelineAssignments<String>();
        assignments.register("forward"); assignments.register("reverse");
        List<String> calls = new ArrayList<>();
        assertFalse(assignments.ready());
        assertTrue(assignments.attempt(0, calls::add));
        assertEquals(List.of("forward", "reverse"), calls); assertEquals("", assignments.limitation());
        assertTrue(assignments.attempt(1, ignored -> fail("Already assigned")));
    }
    @Test void aMissingOptionalProgramRetriesWithoutDiscardingCompletedAssignments() {
        var assignments = new OptionalPipelineAssignments<String>();
        assignments.register("forward"); assignments.register("reverse");
        List<String> calls = new ArrayList<>();
        assertFalse(assignments.attempt(0, value -> {
            calls.add(value); if (value.equals("reverse")) throw new NoSuchFieldException("optional");
        }));
        assertFalse(assignments.ready()); assertFalse(assignments.limitation().isBlank());
        assertFalse(assignments.attempt(OptionalPipelineAssignments.RETRY_NANOS - 1, ignored -> fail("Retry too early")));
        assertTrue(assignments.attempt(OptionalPipelineAssignments.RETRY_NANOS, calls::add));
        assertEquals(List.of("forward", "reverse", "reverse"), calls);
    }
    @Test void worldResourceAndResizeInvalidationNeverReplaySuccessfulOneShotBindings() {
        var assignments = new OptionalPipelineAssignments<String>();
        assignments.register("forward"); assignments.register("reverse");
        var bound = new java.util.HashSet<String>(); List<String> calls = new ArrayList<>();
        OptionalPipelineAssignments.Assignment<String> once = value -> {
            if (!bound.add(value)) throw new IllegalStateException("Shader already assigned");
            calls.add(value);
        };
        assertTrue(assignments.attempt(0, once));
        for (int lifecycle = 0; lifecycle < 3; lifecycle++) {
            assignments.queueInvalidation(); assignments.queueInvalidation();
            assertFalse(assignments.ready(), "New frame must re-evaluate readiness");
            assertTrue(assignments.attempt(lifecycle + 1, once));
        }
        assertEquals(List.of("forward", "reverse"), calls);
    }
    @Test void invalidationDuringAssignmentCannotBeLostOrPromoteTheOldGeneration() {
        var assignments = new OptionalPipelineAssignments<String>(); assignments.register("core");
        assertFalse(assignments.attempt(0, ignored -> assignments.queueInvalidation()));
        assertFalse(assignments.ready());
        assertTrue(assignments.attempt(1, ignored -> fail("Successful assignment replayed after concurrent invalidation")));
    }
    @Test void lifecycleRecoveryRetriesOnlyTheFailedHalfOfAPartialOneShotAssignment() {
        var assignments = new OptionalPipelineAssignments<String>();
        assignments.register("forward"); assignments.register("reverse");
        var bound = new java.util.HashSet<String>(); List<String> calls = new ArrayList<>();
        assertFalse(assignments.attempt(0, value -> {
            calls.add(value);
            if (value.equals("reverse")) throw new NoSuchFieldException("temporarily unavailable");
            assertTrue(bound.add(value));
        }));
        assignments.queueInvalidation();
        assertTrue(assignments.attempt(1, value -> {
            assertTrue(bound.add(value), "A completed mapping must never be registered twice"); calls.add(value);
        }));
        assertEquals(List.of("forward", "reverse", "reverse"), calls);
        assignments.queueInvalidation(); assertTrue(assignments.attempt(2, ignored -> fail("Recovery replayed a completed binding")));
    }
    @Test void linkageOrRuntimeFailuresStayOptionalAndReloadBypassesThePreviousBackoff() {
        var assignments = new OptionalPipelineAssignments<String>(); assignments.register("core");
        assertFalse(assignments.attempt(5, ignored -> { throw new NoClassDefFoundError("optional"); }));
        assignments.queueInvalidation();
        assertFalse(assignments.attempt(6, ignored -> { throw new IllegalStateException("optional"); }));
        assignments.queueInvalidation(); assertTrue(assignments.attempt(7, ignored -> { }));
        assertFalse(new OptionalPipelineAssignments<String>().attempt(0, ignored -> fail()));
    }
}
