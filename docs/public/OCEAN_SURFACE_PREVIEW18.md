# Ocean surface preview18

This is a development checkpoint, not stable 0.3.0. The production artifact is
`overhead-0.3.0-preview.18+mc26.3.jar`, SHA-256
`1e74b499c2d08f8211fa928ff43c860033a8dff24d01b79b3087e1bd5c06ec5f`.
It passes 304 Java tests. The [aggregate evidence](OCEAN_SURFACE_PREVIEW18.json)
contains artifact and QA identities, measurements and remaining limits. Raw
worlds, logs, machine paths and unreviewed media remain outside the repository.

A fresh export of source commit `beafb9835d9789887d2327f13222b5778f40e69c`
passes the 304 Java tests and ten portable CPU QA programs and reproduces the
production JAR byte for byte. Its manifest-only 428-file source archive is
3,933,072 bytes, SHA-256
`8508da52c827e113a6dd6cc3ab320cb90d100e008dc5b0698a33235059e6c00c`.
This reproduction note is later documentation; the archive stays pinned to that
source commit. The canonical sources JAR is identified in the aggregate report.

## Surface changes

Surface blooms and currents share the existing smooth AAA halo sprite across
their complete UV fields. The submerged material path, asset files, geometry,
population limits, quad budgets and water-read budgets are unchanged. This reduces
the coarse pattern seen with the older BLOOM surface material.

Surface currents no longer receive the old 1.5 alpha multiplier. When water
validation or the existing budget admits only part of a four-segment current,
each accepted contiguous run maps across the complete halo, reaching transparent
texture edges at its new ends. Existing foam vertices taper at newly broken ends.
Admission and water-query order remain unchanged; complete runs retain their
existing faces. Tests cover all 16 admission masks, shared UV joins, immutable
published output and unchanged verified positions.

## Natural ocean capture

The frozen production JAR completed a natural 512-block route in each view with
default spawning, 320 original 1920x1080 frames and unedited video per view. It
closed the world and exited normally: exit code 0, no forced termination. This
was ordinary OpenGL without Sodium, Iris, DH or Voxy, at the established capture
settings. Recording is excluded from performance measurements.

The unchanged cyan classifier measures light in 95% of surface frames and 100%
underwater. The longest surface interval below its calibrated floor is 0.40075
seconds. All six stationary ON controls exceed the common 136-pixel floor,
calibrated from twelve OFF frames. Before this measurement, replaying every
preview17 original reproduces its frame counts, thresholds and aggregates exactly.
The order-statistic p10 and median use the established indexed-rank convention.

Projected effects occur in every sampled frame. Underwater animal candidates
occur in every sample, with p10 of 6. Independent review recognizes a fish body
and distinct tail or a jellyfish bell and hanging tentacles in 15 of the 16
predetermined underwater originals; frame 170 remains ambiguous. These are three
separate measures: projected candidates, actual light pixels and recognizable
anatomy. This one route does not certify coverage across multiple ocean locations.

The fixed-station straight sheets are much less apparent than preview17. The
long current accent is dimmer but still looks mechanical in reviewed frames.
Broad oval halos, faint repeated water patterns and weaker surface wildlife
readability remain. The captures share a route and cameras but not identical
natural animation phases; they do not establish a causal, phase-matched art gain
or an overall visual acceptance pass. No edited image or diagnostic material
isolation image is treated as ordinary gameplay.

## Cloud output and allocation work

Integral native cloud grids now build bounded primitive face descriptors and
generation-local corner caches. Fractional, signed-zero, large or unsupported
grids retain the original path. Sparse fields use a bounded sparse corner cache.
Only immutable final faces and corners escape; retained published meshes remain
valid. A scalar corner calculation avoids a temporary base point.

The CPU oracle executes against the actual frozen production classes. Its 108
ordered cloud fixtures match preview15 exactly, including raw coordinates,
winding, lighting, corner sharing, cap decisions and coarsening. Their report
SHA-256 is `ffeeedaae45a83728474d0208f12f4eab50b6465101e1bceb70ebeba2a7bb113`.
The 45 packed-output fixtures also retain their frozen preview14 payload,
`13dca02a2cda04ec745673056b8fe7bf4b84df132e5125f8b7284431f20efe78`.
These establish output equivalence for those fixtures, not native compatibility.

Separate ordinary allocation diagnostics used the same frozen QA with 140 real
warmup ticks, 640 measured ticks, 54 cloud publications and 160 matching complete
simulation samples. Only the diagnostic interpolated render-camera value is
excluded from sample comparison; actual observations and simulation clocks match.
Preview15 to16 mean cloud-publication allocation falls 33.78%, from 787,604.74 to
521,531.56 bytes/call. Preview17 records 520,622.52 bytes/call. No native CPU gain
is established: mean publication elapsed time is 0.6640, 0.6835 and 0.7075 ms,
respectively; full simulation p95 is 1.7081, 1.7535 and 1.8013 ms/tick.

A separate warmed CPU-only replay records a 26.24% median mesh-time reduction
and 41.23% fewer allocations for preview16 against15 across five alternating
pairs. That microbenchmark does not explain or waive the native non-improvement.
These are allocation-instrumented single native runs, not the required five
interleaved benchmark pairs. Elapsed Java spans are not scheduled-thread CPU.
Preview18 has no new performance certification; its surface changes must still
be checked within the complete release benchmark protocol.

## Remaining release work

The 1 ms simulation target, full frame-allocation/GPU gates, five interleaved
0.2.1 comparisons, current material quality, multi-ocean exploration, lifecycle,
multiplayer and complete Sodium/shader/separate DH/Voxy certification remain open.
Shader test tools measure actual main-pass Java emission returns separately from
shadow/native/LOD calls; they make no GPU-completion claim. Upstream-only controls
and passing harness tests do not certify Overhead with a shader pack.
The [first actual Photon check](SHADER_PHOTON_PREVIEW17.md), using preview17,
exits cleanly but fails visual recognition at 0/16. It remains a failed shader
row, separate from preview18's no-shader results.

Satellites and Starlink-style trains remain queued after the current ocean and
performance work, as requested. They are not implemented in this checkpoint.
