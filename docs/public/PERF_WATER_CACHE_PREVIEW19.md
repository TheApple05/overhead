# Water-cache performance preview19

Preview19-perf reuses one position probe for ocean water-cache lookups. Cache
misses still create immutable positions before world access. Cached unavailable
cells, lookup order, loaded-only reads, read budgets and tick-scoped clearing keep
their existing behavior. Geometry, populations and effect settings are unchanged.

One ordinary OpenGL allocation pair, without Sodium, Iris, DH or Voxy, measured
822,905.3 versus 769,061.2125 ocean-core bytes per tick: **6.54% fewer allocated bytes**,
or about 53,844 bytes per tick. Each build ran 140 real warmup ticks and a
640-tick, 512-block underwater route. All 160 retained complete simulation records
match after excluding only diagnostic raw render-camera interpolation. Actual
simulation observations, clocks, settings, dependencies and readiness match.

A separate comparison of four unchanged 140+20-tick probes matches all 640
ordered records, including pre/post animal state, detail views, visible animals,
read counters and every recorded cached cell. These short probes do not trace
private state across the full 512-block route. Both full runs and both probe runs
exited normally without forced termination.

Full simulation elapsed p95 was **3.4341 ms for preview18 and 1.8522 ms for
preview19-perf**. The first baseline was unusually slow relative to earlier runs;
these raw timings establish no causal CPU improvement. The 1 ms simulation target
remains unmet. This is one allocation-instrumented pair, not five interleaved
release benchmarks. JFR and profiler overhead remain included. No extraction,
GPU, shader, LOD, visual or stable-release gate follows from this result.

The candidate passes 311 unit tests, including seven water-cache tests with real
Vanilla block states and no world or graphics context. Ten portable QA programs
also pass; the original surface-isolation program necessarily uses its pinned
preview15 artifact. The 45 packed-output and 108 cloud fixtures retain their
frozen payloads. See the [sanitized aggregate report](PERF_WATER_CACHE_PREVIEW19.json)
for artifact, harness and evidence hashes.

The tested production JAR is `overhead-0.3.0-preview.19-perf+mc26.3.jar`, SHA-256
`ab31398f72e118c32b1acb50cb29061046bc29af154611e0076e7a4dc4d4fb6c`.
It remains an experimental performance candidate, not stable 0.3.0.
