# Ocean and performance preview15

This is a playable development preview, not stable 0.3.0. The production JAR is
`overhead-0.3.0-preview.15+mc26.3.jar`, SHA-256
`91dc48435c03ad3a5337eb60cff541399cde9d57a6e3f449b2b0b96aeedda876`.
It passes 290 Java tests and seven CPU QA programs. The
[aggregate measurements](OCEAN_PERFORMANCE_PREVIEW15.json) contain exact artifact,
harness and route identities without raw logs, worlds, machine paths or media.

A clean export of source commit `f39a534` independently passes the 290 tests and
seven CPU programs and reproduces that production JAR byte for byte. Its approved
406-file source archive is 3,577,490 bytes, SHA-256
`3b77ed5ca023777a95e3aedff76059fe935c734b2a1bc0023e7c816acdd42240`.
The source archive is pinned to that commit; this reproduction note is a later
documentation addition. The clean-export sources JAR is also identified in the
aggregate report.

## Changes and output checks

Internal bloom tile edges now meet exactly. The transparent outer rim keeps its
original inset and 25-cell water footprint. An intermediate preview12 expanded
boundary validation and starved currents; it was rejected. In preview13, median
current quads returned from zero to 16 in both views without increased read or
population budgets. The crisp preview11 bloom hairline is not apparent in the
reviewed preview12/13 originals; broader texture bands and straight-bounded current
sheets remain. Earlier private preview12 review wording was clarified accordingly.

Natural cloud sampling now accepts scalar coordinates, avoiding a temporary point
per density probe. Full legacy-density and publication replays preserve ordered
geometry, weather/wind inputs, lighting and the 11/12/14-tick publication cadence.
Wildlife swept-water validation scans the two existing meshes directly in the
same order, removing a temporary concatenated list.

Preview15 replaces ambient extraction's temporary interpolated vectors and face
records with lazy, bounded primitive queues. Generated wildlife and sky geometry
keep their existing path. Stable merging retains generated-first ties and ambient
source order. Packed submission arrays remain independently owned; no submitted
storage is pooled or reused.

The same CPU oracle ran against the actual frozen preview14 JAR and preview15 JAR,
checking the loaded production-class hashes. Its 45 fixtures produce identical
UTF-8 reports, SHA-256
`13dca02a2cda04ec745673056b8fe7bf4b84df132e5125f8b7284431f20efe78`.
They cover all four vertex emitters, raw positions/colors/UVs/light, interpolation,
large coordinates, ties, malformed input, whole-animal limits and retained arrays.
The frozen output is a checked-in gametest resource; `ambientPackingGolden` checks
it in CI. This establishes CPU output equivalence for those fixtures, not shader
or distant-depth compatibility.

## Native measurements

All new runs here use ordinary OpenGL without Sodium, Iris, DH or Voxy. Each timing
phase uses 140 real warmup ticks and640 measured route ticks, fixed1080p, VSync off,
and the existing uncapped QA override. A loaded-only readiness check requires 289
player-anchored native chunks, then render/light readiness and a reset-time recheck.
The production observation uses the actual tick-head player eye. Diagnostic raw
render-camera interpolation remains recorded separately.

The strict comparator rejects differing observations, any retained scene-count
sample, missing owned-work callbacks, changing viewport dimensions or pacing.
The new preview5/9 pair matches every retained sample, including the two underwater
samples that rejected the older setup. This establishes a usable new pair; it does
not retroactively certify the old runs or prove the specific earlier birth-timing
cause. Owned rendering mean CPU fell 30–34%, and mean frame allocation fell 23–25%.

The preview14/15 pair also matches every retained scene/count sample. Owned mean
rendering CPU fell 34.23% on the surface and33.83% underwater. Mean frame allocations
fell 32.15% and32.94%, respectively. Preview15 owned rendering p95 is 0.1710 ms on
the surface and0.1553 ms underwater. Full simulation p95 is 1.6249 ms and1.5385 ms,
still above the 1 ms target. Both versions exited normally.

A separate instrumented underwater allocation diagnostic matches all160 complete
simulation samples between preview11 and14 after excluding only the recorded raw
render interpolation field. Ordinary cloud-sampling allocation falls from 56,472
to 312 bytes/tick median, an exact56,160-byte reduction in both median and mean.
Cloud publication remains 54 calls with 802,552 bytes/call median. Full simulation
p95 remains 1.7663 ms in preview14. JFR instrumentation and a single sequential pair
do not establish a causal whole-simulation CPU gain.

Owned frame measurements cover Overhead's Java setup, extraction, submission and
queued emitters, with nested work counted once. They exclude external dispatch,
native allocations and whole-process cost. CPU-named timing fields measure elapsed
wall-clock duration inside those callbacks, not scheduled-thread CPU counters.
GPU query coverage is partial; effects-off
subtractions can be negative. No GPU budget pass is inferred. Each comparison has
one run/version, not the required five interleaved release runs against 0.2.1.

## Visual evidence remains version-specific

Preview13 recorded one natural 512-block route per view, with 320 original 1920x1080
frames and unedited video each. Independent review recognizes fish bodies/tails or
jellyfish structure in 14/16 predetermined underwater frames; 170 and250 remain
ambiguous. This is preview13 footage, not a new preview15 capture.

At the unchanged cyan-pixel classifier and a run-calibrated 138-pixel floor,
surface light is present in 68.125% of frames, with a 0.8064-second longest empty
interval. Underwater light is present in 100%. Stationary OFF/ON/OFF controls at
three stations per view calibrate background light; they are not synchronized
moving OFF footage. Projected geometry, actual light pixels and recognizable
anatomy are separate measures. Natural phases differ from older captures, so these
percentages do not establish a causal art gain. Raw media remain local.

## Open release gates

The full simulation budget, 50% frame-allocation target, five interleaved
0.2.1/candidate comparisons, actual surface-light coverage, current material quality,
multiple ocean locations, extended exploration/multiplayer, and complete
Sodium/shader/DH/Voxy lifecycle and distant-occlusion checks remain open.
Existing upstream-only controls do not certify Overhead.

Satellites and Starlink-style trains remain queued after the current ocean and
performance work, as requested. They are not implemented in this preview.
