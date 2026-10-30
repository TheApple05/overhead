package dev.overhead.qa;

import java.util.List;
import java.util.Map;

/** CPU-only ordering/ownership regression plus exact real-baseline/current ABI inventory. */
public final class RenderWorkProfilerRegression {
    private RenderWorkProfilerRegression() { }
    private static final class Clock {
        long time, allocated, thread = 1;
        boolean missing;
        void advance(long ns, long bytes) { time += ns; allocated += bytes; }
        RenderWorkProfiler.Collector collector(boolean setup, int warmup, int capacity) {
            return new RenderWorkProfiler.Collector(() -> time, () -> missing ? -1 : allocated, () -> thread, true, setup, warmup, capacity);
        }
    }
    private static void span(RenderWorkProfiler.Collector c, Clock clock, RenderWorkProfiler.Stage stage, long ns, long bytes) {
        c.enter(stage); clock.advance(ns, bytes); c.exit(stage);
    }
    private static void extraction(RenderWorkProfiler.Collector c, Clock clock, long ns, long bytes) {
        c.beginFrame(); c.verifyExtractionStart();
        if (c.setupRequired) span(c, clock, RenderWorkProfiler.Stage.FRAME_SETUP, 2, 2);
        span(c, clock, RenderWorkProfiler.Stage.EXTRACTION, ns, bytes); c.finishExtraction(); c.beginWorld();
    }
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Clock clock = new Clock(); var c = clock.collector(true, 1, 8);
        // Disabled hooks cannot create a frame, report or attributed interval.
        c.beginFrame(); c.enter(RenderWorkProfiler.Stage.EMIT_NATIVE); c.exit(RenderWorkProfiler.Stage.EMIT_NATIVE);
        require(c.completedWorldFrames == 0 && c.violations == 0, "Inactive callbacks changed evidence");
        c.start();
        extraction(c, clock, 999, 9999); span(c, clock, RenderWorkProfiler.Stage.SUBMISSION, 99, 999); c.finishWorld();
        // Extraction precedes world start. Queued callback prefixes and nested Packed work share that frame.
        extraction(c, clock, 10, 100); span(c, clock, RenderWorkProfiler.Stage.SUBMISSION, 3, 30);
        c.enter(RenderWorkProfiler.Stage.EMISSION); clock.advance(2, 20);
        span(c, clock, RenderWorkProfiler.Stage.EMIT_NATIVE, 5, 50); clock.advance(1, 10); c.exit(RenderWorkProfiler.Stage.EMISSION);
        c.finishWorld(); c.finishPresentation();
        extraction(c, clock, 1000, 10000); span(c, clock, RenderWorkProfiler.Stage.SUBMISSION, 4, 40);
        c.finishWorld(); // Zero-emission world frame must remain in every component's denominator.
        // Immediate submission implementations may run callback + Packed inside submit: count the union once.
        extraction(c, clock, 7, 70); c.enter(RenderWorkProfiler.Stage.SUBMISSION); clock.advance(1, 10);
        c.enter(RenderWorkProfiler.Stage.EMISSION); clock.advance(2, 20);
        span(c, clock, RenderWorkProfiler.Stage.EMIT_LOD, 3, 30); c.exit(RenderWorkProfiler.Stage.EMISSION);
        clock.advance(4, 40); c.exit(RenderWorkProfiler.Stage.SUBMISSION); c.finishWorld(); c.stop();
        Map<String, Object> result = c.result();
        var rows = (List<List<Long>>) result.get("frameRows"); var columns = (List<String>) result.get("frameColumns");
        require(rows.size() == 3 && ((Number) result.get("completedWorldFrames")).intValue() == 4, "Completed-frame warmup/cohort drift");
        require(value(rows, columns, 0, "worldFrame") == 2 && value(rows, columns, 2, "worldFrame") == 4, "Frame indices shifted");
        require(value(rows, columns, 0, "combinedCpuNs") == 23 && value(rows, columns, 0, "combinedAllocatedBytes") == 212, "Nested spans counted twice");
        require(value(rows, columns, 0, "emissionCpuNs") == 8 && value(rows, columns, 0, "emissionExclusiveCpuNs") == 3, "Outer emission prefixes were lost");
        require(value(rows, columns, 1, "extractionCpuNs") == 1000 && value(rows, columns, 1, "emissionCalls") == 0, "Pre-world or zero-work frame association shifted");
        require(value(rows, columns, 2, "combinedCpuNs") == 19 && value(rows, columns, 2, "submissionExclusiveCpuNs") == 5, "Immediate submission union failed");
        for (List<Long> row : rows) {
            long ns = 0, bytes = 0;
            for (var stage : RenderWorkProfiler.STAGES) {
                ns += row.get(columns.indexOf(stage.key + "ExclusiveCpuNs"));
                bytes += row.get(columns.indexOf(stage.key + "ExclusiveAllocatedBytes"));
            }
            require(ns == row.get(1) && bytes == row.get(2), "Per-frame exclusive/combined invariant failed");
        }
        // Returned evidence must survive accumulator mutation, subsequent preparation and inactive tail calls.
        long saved = value(rows, columns, 0, "combinedCpuNs"); c.rows[1][0] = 99999;
        clock.advance(200, 200); c.beginFrame(); c.enter(RenderWorkProfiler.Stage.SUBMISSION); c.finishWorld();
        var next = clock.collector(false, 0, 2); next.start(); extraction(next, clock, 0, 0);
        span(next, clock, RenderWorkProfiler.Stage.SUBMISSION, 0, 0); next.finishWorld(); next.stop(); next.result();
        require(value(rows, columns, 0, "combinedCpuNs") == saved && c.samples == 3, "Retained result aliases next-phase/tail storage");
        // Non-world extraction is explicitly discarded, never carried into a later world row.
        Clock guiClock = new Clock(); var gui = guiClock.collector(false, 0, 2); gui.start();
        gui.beginFrame(); gui.verifyExtractionStart(); span(gui, guiClock, RenderWorkProfiler.Stage.EXTRACTION, 500, 500);
        gui.finishExtraction(); gui.finishPresentation(); extraction(gui, guiClock, 5, 5);
        span(gui, guiClock, RenderWorkProfiler.Stage.SUBMISSION, 2, 2); gui.finishWorld(); gui.stop();
        require(gui.discardedNonWorldFrames == 1 && gui.discardedNonWorldCpuNs == 500 && gui.rows[1][0] == 7, "GUI work leaked into next world");
        // The outer wrapper opens before all original HEADs, in either legal injector order.
        Clock headClock = new Clock(); var head = headClock.collector(true, 0, 2); head.start(); head.beginFrame();
        span(head, headClock, RenderWorkProfiler.Stage.FRAME_SETUP, 2, 2); head.verifyExtractionStart();
        span(head, headClock, RenderWorkProfiler.Stage.EXTRACTION, 3, 3); head.finishExtraction(); head.beginWorld();
        span(head, headClock, RenderWorkProfiler.Stage.SUBMISSION, 4, 4); head.finishWorld(); head.stop(); head.result();
        require(head.rows[1][0] == 9, "Production setup preceding the QA HEAD guard lost its frame");
        Clock oldClock = new Clock(); var old = oldClock.collector(true, 0, 2); old.start(); old.beginFrame(); old.verifyExtractionStart();
        span(old, oldClock, RenderWorkProfiler.Stage.EXTRACTION, 3, 3); old.finishExtraction();
        span(old, oldClock, RenderWorkProfiler.Stage.FRAME_SETUP, 2, 2); old.beginWorld();
        span(old, oldClock, RenderWorkProfiler.Stage.SUBMISSION, 4, 4); old.finishWorld(); old.stop(); old.result();
        require(old.rows[1][0] == 9, "Legacy setup at render HEAD was omitted");
        // A transient missing byte counter cannot inherit another component's availability flag.
        Clock missingClock = new Clock(); var missing = missingClock.collector(false, 0, 2); missing.start();
        extraction(missing, missingClock, 5, 5); missing.enter(RenderWorkProfiler.Stage.SUBMISSION);
        missingClock.missing = true; missing.exit(RenderWorkProfiler.Stage.SUBMISSION); missing.finishWorld(); missing.stop();
        var missingResult = missing.result();
        require(Boolean.FALSE.equals(((Map<?, ?>) missingResult.get("combined")).get("allocationComplete")), "Incomplete byte attribution passed");
        var components = (Map<?, ?>) missingResult.get("components");
        require(Boolean.TRUE.equals(((Map<?, ?>) components.get("extraction")).get("allocationComplete"))
                && Boolean.FALSE.equals(((Map<?, ?>) components.get("submission")).get("allocationComplete")), "Per-source allocation completeness collapsed");
        reject((bad, fake) -> bad.beginWorld());
        reject((bad, fake) -> { bad.beginFrame(); bad.verifyExtractionStart(); bad.verifyExtractionStart(); });
        reject((bad, fake) -> { bad.beginFrame(); bad.enter(RenderWorkProfiler.Stage.FRAME_SETUP); bad.enter(RenderWorkProfiler.Stage.FRAME_SETUP); });
        reject((bad, fake) -> { bad.beginFrame(); bad.verifyExtractionStart(); bad.enter(RenderWorkProfiler.Stage.SUBMISSION); });
        reject((bad, fake) -> {
            bad.beginFrame(); bad.verifyExtractionStart(); span(bad, fake, RenderWorkProfiler.Stage.EXTRACTION, 1, 1);
            bad.finishExtraction(); bad.enter(RenderWorkProfiler.Stage.EXTRACTION);
        });
        reject((bad, fake) -> { extraction(bad, fake, 1, 1); bad.enter(RenderWorkProfiler.Stage.EXTRACTION); });
        reject((bad, fake) -> { extraction(bad, fake, 1, 1); bad.enter(RenderWorkProfiler.Stage.EMIT_NATIVE); });
        reject((bad, fake) -> { extraction(bad, fake, 1, 1); bad.enter(RenderWorkProfiler.Stage.SUBMISSION); bad.exit(RenderWorkProfiler.Stage.EMISSION); });
        reject((bad, fake) -> { bad.beginFrame(); bad.stop(); });
        reject((bad, fake) -> { fake.thread = 2; bad.beginFrame(); });
        reject((bad, fake) -> { extraction(bad, fake, 1, 1); bad.finishWorld(); }); // Missing submission hook.
        RenderWorkProfiler.validateQueuedCallbackNames(List.of("lambda$submit$0", "lambda$submit$1", "lambda$submit$2"));
        try {
            RenderWorkProfiler.validateQueuedCallbackNames(List.of("lambda$submit$0", "lambda$submit$1", "lambda$submit$2", "lambda$submit$3"));
            throw new AssertionError("Unmeasured future queued callback accepted");
        } catch (IllegalStateException expected) { /* Any new owned callback needs an explicit profiling scope update. */ }
        Map<String, Object> abi = RenderWorkProfiler.prevalidateAbi();
        require(Boolean.TRUE.equals(abi.get("verifiedComplete")) && ((List<?>) abi.get("packedMethods")).size() == 4,
                "Actual production ABI is incomplete");
        System.out.println("Render-work regression passed: aligned warmed/zero-work frames, nested union, missing-counter and callback guards, retained reports, exact real production ABI; setup=" + abi.get("frameSetupState"));
    }
    private interface InvalidOrder { void run(RenderWorkProfiler.Collector collector, Clock clock); }
    private static void reject(InvalidOrder order) {
        Clock clock = new Clock(); var bad = clock.collector(false, 0, 2); bad.start();
        try { order.run(bad, clock); throw new AssertionError("Invalid callback sequence was accepted"); }
        catch (IllegalStateException expected) {
            require(bad.violations == 1, "Invalid callback was not counted exactly once");
            try { bad.result(); throw new AssertionError("Invalid evidence was accepted"); }
            catch (IllegalStateException rejected) { /* Required fail-closed report guard. */ }
        }
    }
    private static long value(List<List<Long>> rows, List<String> columns, int frame, String column) { return rows.get(frame).get(columns.indexOf(column)); }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
