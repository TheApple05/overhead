# Development

Use a Java 25 JDK. The Gradle wrapper pins its distribution and verifies its
checksum. Production code is split into common pure logic and client rendering;
native test code belongs to the separate `gametest` source set and is excluded
from release JARs. Keep simulation/world reads on the client tick and publish
immutable rendering data.

Run `bash ./gradlew build` or `tools/build.ps1 build`. Use
`tools/build.ps1 runClient` for the isolated project development runtime. This does
not launch or alter a personal launcher instance.

Java unit tests are part of `build`. Publication checks use Python's standard
library; `python -m unittest discover -s tools -p 'test_*.py'` runs publication and
controlled-launch regressions. Run `python tools/check_publish.py --tree` before an export.
`tools/export_public_source.py --out build/public-source-export` requires a new
destination and never deletes an existing tree. Verify the exported project with
the same build command.

Native QA requires the Minecraft assets and optional, explicitly selected
companion JARs. Tests run in disposable project runtime directories, never the
user's saves or account files. Optional preparation scripts accept an instance
path supplied locally; do not commit that argument, generated manifests, personal
configuration or authentication data. Source imports require only the pinned
originals described in [ASSETS.md](ASSETS.md); committed images build offline once
Java dependencies are cached.

Native GPU validation is not run on GitHub's CPU-only workflow. A successful CI
build must not be described as shader, LOD, in-game or performance certification.

`compatControlClasses` prepares a separate, mixin-free companion control mod.
`runCompatControl -PcompatControlProfile=<fresh-profile>` opens a disposable world
with Overhead absent and checks native day/night screenshots and normal world
cleanup. The process must also exit cleanly. This is a startup/world-render
positive control; it does not prove distant terrain or effect occlusion.
Optional `compatControlModsDir`, `compatControlShaderPack`, `compatControlBackend`
and `compatControlOit` properties select explicitly staged companion JARs and
expected render settings. The shader must first be copied unchanged and enabled
inside that profile by the preparation helpers. Use their selected input stage
with `runCompatControl`, replacing their suggested production QA task/properties.
DH plus Iris requires the isolated DH `OPEN_GL` setting. Production and dependent
QA outputs are excluded from this source set and rejected before launch.

`tools/run_controlled_ocean_qa.py` accepts an explicit `--reference-project`, local
Loom `--launch-spec`, `--jar`, `--expected-jar-sha256`, unique `--profile`, and
`--mode footage|allocation|timing|pixels`. Prepare the reference with `gametestClasses`;
`compileGametestJava` alone does not refresh QA resources. The driver rejects
source/runtime QA metadata or mixin mismatches, substitutes only the four
production outputs and their DLI group, and preserves the remaining Minecraft,
dependency and QA classpath. Select Java 25 with `--java` or PATH; footage also
requires an explicit `--video-encoder`. `--dry-run` prepares files without Java.

The opt-in `pixels` mode uses the ordinary two natural footage routes and adds
stationary mesh OFF/ON/OFF controls at three fixed terrain-route stations per
view. Overhead scene animation is frozen for each pair; its existing freeze path
clears Overhead-owned native particles equally for ON and OFF. The hide switch
changes only submitted mesh; vanilla/background particles, water tint and fog
keep their settings. The new mode requires all twelve OFF
and six nonempty ON captures, matching QA/runtime/route identity, restored state
and continuous source-frame ledgers. Analyze it with
`python tools/measure_early_ocean_frames.py <evidence-directory> --output <fresh.json>`.
This tool reads original images and reports actual cyan pixels using the same
bottom-75-percent crop and RGB rule as the existing living-ocean measurement.
Stationary controls are not synchronized moving OFF footage, and light pixels
do not establish recognizable wildlife anatomy. Existing modes are unchanged.

Timing-only runs additionally record `allWorldFrameOverheadWork`: frame setup,
the full extraction callback, submission, queued geometry callbacks and every
Packed vertex-emission route. A bounded ledger covers each completed world frame
after 120 warmup frames, including zero-work frames and deferred GPU queries.
Combined CPU-side elapsed time and Java thread allocations use the union of
nested spans; inclusive and exclusive component measurements remain available.
The scope covers Overhead-owned Java entry points. External dispatcher setup,
native/GPU allocations and whole-process memory require separate measurements.
Historical extract-only reports retain their original scope. The CPU-only
`dev.overhead.qa.RenderWorkProfilerRegression` main verifies ordering, ownership,
callback balance and exact production ABI without creating a graphics context.

For compact-data profiling, `--logical-prefix-observation` explicitly selects the
shared V6 observer in `allocation` or `timing` mode. It cannot share a component
probe, footage, pixel controls or the passive actor/cache probe. The default
controller adds no new property or helper requirement to historical launches;
old V5 sources, classes, resources, specs and evidence remain frozen separately.
Prepare V6 in a new reference directory, retaining the ordinary native dependency
order and file hashes. Shader-specific references are separate inputs.

Before starting Java, the controller checks the complete new helper family,
its source inventory, executed Driver and identity collector, including exact
method descriptors. It records their hashes and rechecks them before launch.
The same frozen QA must run both the baseline and candidate. Cached optional
scalar-cursor linkage is initialized before reset/warmup/measurement; absent
compact classes retain ordinary record equality. Unknown compact APIs fail.

During the controlled route, all 640 reserved-prefix checks compare complete
logical faces. Shared immutable column/sprite identity avoids requesting the
legacy object view; other cases compare the original record or scalar contents.
Footage and separate correctness/detail runs retain their existing checks.
Actual production simulation and publication work stays inside its existing
inclusive profiler spans. All observations, count samples, camera, reset and
loaded-terrain prerequisites retain their existing meaning.

The receipt includes cumulative compatibility face/vector/cache-array/reference
slot counters before reset, after warmup and at route end, with independently
checked deltas. These observe expansion anywhere in the process. An older build
without counters reports them unavailable, never as measured zeros. Nonzero
expansion remains reported and requires review. QA cursor/counter overhead stays
in whole-process JFR and cadence outside production spans; neither this observer
nor a clean exit establishes the performance targets. Run
`benchmarkLogicalFacesRegression` for portable scalar/equality, ownership,
lifetime and actual selected-archive ABI checks.

For a separate allocation diagnosis, `--cloud-publication-stages` enables the
optional `cloud-publication-outer-call-stages-p15-v1` observer. It accepts only
the exact verified P15 JAR and allocation mode. The controller writes an explicit
`overhead.qa.cloudPublicationStages=true|false` property for every run and records
the selection in its private launch audit. Ordinary runs, including older JARs,
keep this observer disabled and require no new cloud ABI. An unexpected observer
record, or a requested record that is missing or inactive, fails validation.

The observer covers the 640 live route ticks using bounded arrays for five outer
stages: publication, shaped mesh, diagonal contacts, unit faces and column depth.
It verifies the selected class hashes and call sites, balances inclusive and
exclusive integer totals, records counter availability, and installs no corner,
face or voxel hooks. The report contains summaries rather than per-call rows.
Clock and allocation-counter overhead remains in this instrumented run; its
results are a diagnostic and do not establish the release performance gates.

`tools/compare_ocean_performance.py` defaults to `--comparison-kind pure-optimization`,
which retains exact content-count checks. Use `--comparison-kind full-production-regression`
for revised artwork: it reports both complete count series and distributions while
requiring matching seeded clocks, routes, runtime, QA, settings and timing windows.
Its only settings migration is the reviewed 19-to-21 constructor contract: missing
`bookGlyphs` inherits that report's `biomeMotes`, and missing `atmosphereOwner` becomes
`AUTO`; actual maps and applied normalizations remain in the comparison. This mode
does not assess the appearance-preserving 25% CPU or 50% allocation targets.
Those targets require controlled pure comparisons with matching, complete owned-work
instrumentation. Historical extraction-only metrics remain diagnostics; mixed or
partial scopes are rejected, and neither mode completes the final five-run gates.

GPU mean estimates retain their raw ON-minus-OFF values. Each artifact has an
explicit usability flag and reason: every required input must be finite and
nonnegative, and a negative difference is unusable. A negative baseline estimate
prevents the paired GPU budget observation from passing even when the candidate
estimate is positive. Percentile subtraction is not an incremental-cost
distribution, and partial GPU timestamp coverage cannot certify every frame.
Derived analyses use a new output file; original reports retain their hashes.

Controlled timing comparisons require the v3 scene-readiness mode and the
unchanged v2 simulation-camera policy. Before resetting RNG or scene clocks, QA
anchors the player at the route origin and verifies a full 17-by-17 native chunk
window with render distance fixed to 12. Every required chunk uses `FULL` and
`create=false`; the recorded ABI proof rejects loading/height/block query paths.
The native view-mask formula, complete sorted chunk set and its CSV hash are
checked independently. Two distinct ready client ticks and render/light drain
must complete within 400 client ticks, followed by another full no-create check
immediately before reset. The actual ready foot, required set and query proof
must match across releases. Poll counts and elapsed/wait time are preserved as
diagnostics and excluded from scene identity. This controls initial loadedness;
it does not make all later Minecraft world behavior deterministic.

At the
production tick boundary, QA latches the actual local player's eye position and
uses it only as the camera input to production `observe`; production still
calculates biome, sky, terrain and weather fields. Every sampled full Observation
and pose must match in both comparison modes. The driver's post-step eye is
reported separately because it advances after the production tick; the raw
interpolated render-camera position remains a finite diagnostic and is excluded
from matching. Exact call-site inventory and one substitution/returned
Observation per live tick are required. This hook does not mutate the game camera
or change normal footage/pixel modes. Version 1 allowed FPS-dependent camera
inputs; version 2 controlled that camera but did not establish this loaded-terrain
barrier. Both remain scoped diagnostics and cannot be upgraded by selecting the
full-production comparison mode. The passive detail probe likewise uses its new
loaded v2 protocol; earlier unready probes keep their original diagnostic scope.

Every profile gets a new private game/evidence/launch directory under
`build/controlled-ocean`. Existing profiles, original launch specs and original
DLI files are preserved. Only Player0, token0 and the zero development UUID are
permitted; account inputs, personal game directories, external JVM agents and
Java environment option injection are rejected. Commands, environment values and
launch-spec contents are never printed. Windows Job Objects and isolated Unix
process groups own the launched Java process and encoder descendants. Timeouts,
interrupts and leftover-descendant cleanup remain failures even if a report
exists; no unrelated process is selected by name or enumeration. A valid mode
report is evidence, not automatic release
or comparative performance acceptance. Run launcher regressions with
`python -m unittest discover -s tools -p test_controlled_ocean_qa.py`.

The optional `--surface-material-probe` flag is restricted to `--mode pixels`
with the exact pinned preview15 JAR. It cannot run with cloud publication,
allocation, timing or detail diagnostics. Default footage and ordinary mesh
OFF/ON/OFF records retain their existing behavior. After each surface station's
normal records, while its scene is still frozen, the flag captures four extra
original PNGs: ALL, FIFTH_ONLY, QUARTER_ONLY and ALL_BLOOM_CENTER_UV. There are
12 extra images across three stations. Solid and translucent submissions and
original extraction counters are preserved; only fresh submitted surface arrays
are selected or have their BLOOM UVs collapsed to the same material's center.

The probe pins the production archive and five original class resources. It
accepts only complete six-vertex quads with known atlas layouts: BLOOM fifth-grid
rectangles and quarter-grid current-band rectangles. FOAM and other materials
are counted separately; UV labels do not establish effect ownership. Unknown
BLOOM layouts abort the diagnostic. Each selection needs three observed
transformed extractions, stable source-surface hashes, scene time, camera,
player pose and settings. Original PNG hashes and native1080p dimensions are
checked without changing pixels. Water textures and vanilla particles continue
animating, so these are scoped isolation observations, without automatic visual,
causal, compatibility, performance or publication acceptance. The strict guard
is `tools/early_surface_material_probe.py`; CPU regressions cover the real P15
Packed ABI, exact25/12 UV grids, immutable whole-quad copies and malformed input,
plus synthetic report and launcher selection failures.

## Actual Overhead shader checks

`tools/run_shader_compatibility_qa.py` is a separate opt-in controller for an
explicit, hash-pinned production JAR, frozen QA JAR, shader ZIP and reviewed
upstream dependency recipe. Recipes contain machine-local paths and remain
outside source exports. The controller preserves the ordered upstream dependency
prefix, appends the two selected Overhead JARs, rejects duplicate/extra mods and
authentication inputs, and uses a fresh offline game directory. It never changes
a personal launcher instance. A dry run prepares inputs without launching Java;
use a new profile name for every real run to preserve previous evidence.

This mode leaves Iris's animation clock running. It records six ordered
checkpoints around natural surface and underwater routes, then the existing
constructed wildlife pool. Every checkpoint must confirm the exact active pack,
no shader fallback or stored error, and effective shader atmosphere ownership
without changing saved Overhead preferences. Natural phases retain production
defaults. The constructed pool is an explicit accelerated diagnostic, not natural
population evidence. Its live-clock pixel differences are diagnostic; the old
default fixed-clock assertions retain their original behavior.

The frozen QA observes completed main-pass Iris entity/particle Java emitter
returns and positive vertex totals during each natural phase. Native, LOD and
shadow emissions are counted separately and cannot satisfy that requirement.
Exceptions, unmatched callbacks, invalid triangles, counter overflow or changed
thread ownership invalidate the phase. These are Java submission observations,
not proof that GPU execution completed or that wildlife was recognizable.
Original captures still require visual review. Normal world close and clean
process exit are separate mandatory checks; screenshots do not establish either.

`shaderCompatibilityRegression` runs the pure ledger and callback tests without
Iris or graphics and is included in CI. Python guards and controller isolation
tests run with the other tooling suites. Passing these tests, upstream-only
controls or one successful capture is never a broad shader/LOD compatibility
certification. The two Arc night prerequisite blocks remain explicit until
independently resolved.

## Constructed shader material diagnostic

`tools/run_shader_material_diagnostic.py` is a separate, explicitly pinned
diagnostic for the semantic-material preview. It is not a natural population,
visual acceptance or benchmark mode. It reuses the disposable source-water pool
and retains only complete, already-admitted original wildlife meshes. The
production source and whole-animal budgets apply before selection. Bodies,
anatomical glow and broad soft halos have explicit immutable producer roles;
reused textures do not identify a role. Luminous jelly strands follow the core
role, while the bell/body remains on the entity route.

Preparation requires actual detailed and reduced fish and jellyfish with complete
nonempty roles. A bounded search selects the first qualifying input topology,
without consulting rendered pixels. The initial constructed preview and its
subsequent Low population cap are recorded separately. Missing cases fail setup.
This deliberate fixture never establishes that exploring players see wildlife.

The diagnostic freezes one validated source snapshot and actual camera, packs
the current pose once, then compares core routes Entity, Particle and Emissive
with halos on/off. Bodies stay on Entity. The entity/halo-on reference replays
the original full sorted stream in one callback. Other cases record their role
partition and draw order, which can change translucent compositing. A complete
triangle gate preserves every forwarded attribute and fluent consumer sink.
Successful Java returns count actually forwarded vertices by role and route;
they make no GPU-completion claim.

All six originals must retain identical source payload, roles, camera,
projection, controls, preferences and fresh loaded-only water validation.
Diagnostic validation counts are separate from production simulation budgets.
Iris's clock remains live, so water animation and temporal processing can differ;
the images are qualitative routing/compositing evidence, not pixel-equal controls.
The ordinary renderer is suppressed only during this guarded mode and restored
on close. Generation checks reject callbacks queued before bind/select/close.

Original images, normal world close and clean process exit require separate
checks. A completed diagnostic still needs actual image review and new natural
ocean footage before any compatibility pass. Failed setup runs are preserved
with their original outcome and cannot be relabeled as rendering passes.

The isolated diagnostic explicitly sets vanilla clouds to Fancy before collecting
evidence and restores the original option in a finally block. Each capture must
retain Fancy while Auto yields overlapping atmosphere to the active shader pack.
This setup changes only the disposable test instance.

The current satellite-aware benchmark reset is a separate v4 protocol. Use
`--scene-reset-v4` only with timing, allocation or detail-probe mode and a freshly
compiled current QA reference. Its preflight checks the complete reset helper
family, exact salted RNG constant and selected production's known eight- or
ten-final field shape. The default v3 route and frozen V6 references remain
unchanged; old evidence is never relabeled. Both comparison inputs must use the
same reset mode and executed harness.

V4 records explicit reset mode/variant and satellite counter availability at
reset, warmup, end and every four-tick route sample. A legacy production archive
reports satellite counts unavailable, rather than zero. Modern counts come from
cached read-only snapshot getters, outside measured production SIM spans.
`full-production-regression` preserves known shape changes and only the reviewed
ConfigStore aircraft/contrails-to-satellite preference migration; pure optimization
requires identical variants and content. No native v4 benchmark is certified by
these source and portable guard checks.

`./gradlew satelliteQaRegression` runs current satellite CPU guards without a
private binary. Add `-PsatelliteLegacyJar=<selected-preview21.jar>` for the separate
actual preview21 inactive-loading proof. A no-argument run explicitly prints
`actualLegacyProof=not_requested` and does not claim legacy certification.
