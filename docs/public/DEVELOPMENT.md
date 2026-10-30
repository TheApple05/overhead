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
