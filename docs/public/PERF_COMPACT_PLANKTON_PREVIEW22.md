# Compact plankton performance preview22

Preview22-perf stores each five-face plankton column as immutable scalar data
instead of immediately creating compatibility quad/vector objects. The tick still
calculates and validates the original corners. Rendering retains per-face
ordering, bounds, fades and material roles. Artwork, settings, populations and
read/quad budgets are preserved. Submitted storage remains independently owned.

One ordinary OpenGL allocation pair, without Sodium, Iris, DH or Voxy, measured
**18.92% fewer full-simulation allocated bytes per tick**: 1,058,508.2875 for
preview21 versus 858,259.2125 for preview22-perf. Ocean-core allocation fell
17.73%, from 770,549.35 to 633,924.525 bytes/tick. These are inclusive production
stage measurements, including actual snapshot publication; nested stages overlap
and must not be added together.

Both processes exited cleanly. Each used 140 real warmup ticks and a 640-tick,
512-block underwater route. All 160 complete sampled records match after
excluding only diagnostic raw render-camera interpolation. Actual observations,
scene clocks, settings, device, dependencies, non-production mod-origin hashes,
loaded-terrain readiness and the executed QA harness match.

The new shared V6 observer performs all 640 exact ocean-prefix checks without
requesting compact compatibility objects. Preview22's cumulative face, corner
vector, cache-array and reference-slot expansion counters remain zero throughout
warmup and the route. Preview21 has no such counters; its report marks them
unavailable. V5's historical list-equality observer and all its frozen inputs
remain unchanged. The V6 observer's own cursor/counter work remains in the process
and JFR workload, outside production simulation spans.

**No CPU improvement or performance-gate pass is established.** Full simulation
elapsed mean is effectively unchanged, 1.12657 versus 1.12611 ms/tick; p95 rises
from 1.7751 to **1.7875 ms/tick**, above the 1 ms target. Ocean elapsed mean rises
2.86%, from 0.56264 to 0.57871 ms/tick. These Java elapsed spans include JFR and
observer overhead and are not scheduled-thread CPU measurements. This is one
instrumented run per artifact, not five interleaved benchmark pairs. Frame
measurements are a separate diagnostic; simulation allocation savings do not
satisfy the frame-allocation target.

A separate matched timing pair used 1920 by 1080 rendering, VSync off and
Minecraft's maximum/unlimited limiter setting. Each process ran effects-off and
default-effects surface/underwater phases. All four phases retain matching 160
sampled simulation records, controls, readiness, identities and zero candidate
compatibility expansion. Actual frame cadence is recorded separately from the
configured limiter.

The tick allocation saving comes with higher observed frame costs in this pair.
Complete owned Java work rises from 0.138606 to 0.143742 ms/frame at the surface
(3.71%) and 0.128717 to 0.136409 underwater (5.98%). Mean owned frame allocations
rise from 131,011.95 to 132,799.99 bytes (1.36%) and 117,870.27 to 119,500.95 bytes
(1.38%), respectively. The full extraction callback also becomes slower. These
measurements include compact cursor/indirection costs; they establish neither the
25% extraction reduction nor the 50% frame-allocation reduction.

Candidate full simulation p95 remains above 1 ms in both timing views: 1.6293 ms
surface and 1.4471 ms underwater. Observed complete owned Java p95 is 0.1774 and
0.1682 ms/frame. Whole-world frame-interval p95 changes only from 13.9096 to
13.9091 ms surface and 13.8851 to 13.8796 ms underwater. One pair cannot establish
repeatable frame-time behavior, the final budget or a regression pass.

GPU timestamp brackets cover approximately half of world frames. The preview21
underwater ON-minus-OFF GPU mean is negative (-0.245625 ms); the preview22 estimate
is positive (0.116024 ms). This pair cannot establish incremental GPU cost. A
corrected analyzer marks the paired estimate unusable while retaining its raw
negative value. Its derived review preserves the original comparison report.
Subtracting p95 values also does not measure the p95 of incremental GPU work.
All final performance and compatibility gates remain open.

The candidate passes **340 Java tests**, including 17 new compact-data tests.
An independent oracle against the actual frozen preview21 archive passes 1,260
producer cases and 99 extraction cases across all four emitters, with retained
storage and zero compact-path compatibility expansion. Existing 45 packed-output
and 108 cloud fixtures also pass. The same frozen V6 QA artifact passes 28 packaged
CPU/origin/identity checks across both selected production archives, including
actual compact-cursor access on preview22 and the absent-API path on preview21.
These checks do not replace new visual, shader/LOD, full-route actor/cache, extended
exploration or release validation.

Four separate short native correctness probes also match all **640 complete
ordered actor/cache states**: each phase contains 140 warmup and 20 route ticks,
giving 560 warmup and 80 measured states in total. Ordered pre/post animals,
detail views, visible animals, complete cached cells, read counts and actual
latched simulation inputs match; duplicate animal IDs remain separate records.
Only diagnostic raw/interpolated HEAD `cameraPosition` is excluded, with all
76 differing rows recorded (19 per phase). The 20 short-route aggregate samples
also match. Selected production archives were enumerated dynamically: 188
preview21 and 193 preview22 classes match their respective runtime bytes.
Both processes exit cleanly. Full legacy geometry-prefix validation remains
active in these probes, so their copying/materialization workload establishes
no allocation or performance result. These are four 16-block probes, **not a
640-state private actor/cache trace along the 512-block route**. The separate
512-block allocation route retains its independently matching 160 aggregate
samples. The sanitized JSON records the exact artifact, harness and proof hashes.

Compact owner tables, composite lists/cursors, type indirection and the queue's
sprite-index byte array add costs that subsequent frame measurements must include.
Legacy list callers can still create quad/vector/cache objects; the counters
report that work rather than treating it as free.

The tested candidate is `overhead-0.3.0-preview.22-perf+mc26.3.jar`, SHA-256
`e2888c44b0916f0d771e9eadc7ab1ae4c2f221e4adcda04bed0d1f7722ec0db2`,
from source commit `97e28bf391de2404b9ed243d90ffb6d7b8c2d519`.
The [sanitized aggregate record](PERF_COMPACT_PLANKTON_PREVIEW22.json) identifies
both archives, the shared harness and evidence hashes. Preview22 remains an
experimental allocation optimization; stable 0.3.0 acceptance is incomplete.

A fresh manifest-only Git export of merged source commit
`ac132d4e437c3dd043d4a6d7439e0ec2e8019cb7` independently passes all 340 Java tests,
11 non-golden portable CPU programs, the 45 packed and 108 cloud fixtures,
and 218 Python tests with one expected Windows symlink skip. The profiler
summarizer self-test also passes. It reproduces the 738,629-byte production JAR
byte for byte, with no QA classes in that JAR.

The canonical committed-source archive contains exactly **462 approved files**,
4,391,656 bytes, SHA-256
`20e78ad557dba2762e320587011f4e698886d05ff7587d7bc85547aaade813c0`.
Every archive member matches the clean export, and unpacking and repackaging it
reproduces the archive byte for byte. The canonical sources JAR is 481,716 bytes,
SHA-256 `fe1c71859332f5c6a7997a514e4dcf76b5c20313391c4956a6f4b09d4bb6bac4`.
The aggregate record identifies the checks and artifacts. Runtime directories,
worlds, caches and raw evidence were not copied into the source export. This later
reproduction note is outside the pinned archive. Source reproducibility establishes
no additional visual, performance, shader, LOD or stable-release acceptance.
