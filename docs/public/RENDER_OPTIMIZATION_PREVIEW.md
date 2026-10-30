# Rendering work after the ocean detail preview

The latest matched ocean footage remains the [frozen preview.4 pair](OCEAN_DETAIL_PREVIEW.md). Preview.8 now also has a single-candidate native capture, described below. Later builds require matched native measurements and broader in-game checks. Stable 0.3.0 is not accepted.

## Implemented changes

Preview.5 separates aquatic body light inputs from emissive cores and halos on the Iris vertex paths. Fish, jelly bodies and fins receive sky-only light; glow keeps its emissive input. Native packed positions, colors and UVs are unchanged. Full sky exposure is an explicit temporary assumption: water-depth, cave and lamp exposure are not sampled. Birds and aircraft retain their previous prelit inputs. This is a shader-lighting step, not certification of the eight shader packs.

Preview.6 publishes immutable, generation-tagged scenery groups with bounds covering previous and current poses. Whole groups outside the camera frustum are rejected before face interpolation. Cloud groups are reused while their exact immutable source publication is unchanged. Complete animals retain atomic admission at the source/output budget boundaries. Legacy list-based extraction and constructors remain available; stale-world publications are hidden. No submitted arrays are pooled or reused.

Preview.7 caches fixed procedural cloud-bank inputs per density generation, using primitive cell keys and at most 128 entries per layer. The legacy calculation is used outside representable keys or when a missing entry would exceed that bound. Regression coverage compares complete density grids and meshes, including colors, publication cadence, distant coordinates, hash collisions and fallback behavior. The three-plane tick cadence, topology and population budgets are unchanged.

These changes follow measured allocation sites and the repeated per-face work in the renderer. They do not establish an in-game speed gain merely because fewer calculations occur.

## Frozen preview.7 verification

Production commit: `46a5c694e7f05220c99be731feb457d78b3d49dd`.

Production JAR: `overhead-0.3.0-preview.7+mc26.3.jar`, 688,807 bytes, SHA-256 `5e0001aeca5d067fea6a1a1f0e76e2365d923f4fb4397cb31b682dbaf697772b`.

The build, gametest compilation, separate upstream-control JAR and approved source packaging passed. All **244 Java tests** and **64 Python tooling tests** passed locally. These counts describe that frozen verification point, not every later working-tree change. They are not native rendering, compatibility or performance acceptance.

A fresh export of committed source `3cf1edbb4c130e8a07c6ff9dced25958d3ad81f9` independently built and passed the 244 Java tests plus the CPU benchmark-reset regression. Its production JAR is byte-identical to the frozen preview.7 JAR above. The 358-file approved source ZIP is 2,913,555 bytes, SHA-256 `fc4052a0bf567188f5b3fc477bbc756dd4735dc1a23e00281d76ec69998a2853`; unpacking and repacking it with the publication manifest also produces identical bytes. That source commit adds QA/tooling after the production-code commit, without changing the production JAR.

## Reproducible benchmark controls

The timing/allocation fixture now resets the existing renderer-bound scene in place, preserving object and final-collection identities. It uses fixed ambient RNG seeds, 140 real warmup ticks and exactly 640 measured route ticks. It records scene/environment age and population/cloud counts at fixed callback boundaries. Comparisons reject differing controls or content counts. No accelerated simulation, forced animals or production server/networking API is introduced. The footage branch retains its natural capture behavior.

The CPU-only regression replays two 6,000-tick sequences against fresh constructor state and checks reset guards, retained bindings and callback boundaries. It passed against both the frozen preview.7 production JAR and actual compiled development outputs. The portable `benchmarkResetRegression` Gradle task is included in CI. The immutable native QA snapshot contains 22 executed sources, 33 classes and two runtime resources. Its first allocation diagnostic completed and exited cleanly; reset/start/end clocks, 640 measured ticks, 160 count samples and balanced callbacks matched the intended boundaries.

JFR collection includes preparation and warmup. The streaming summarizer accepts paired inclusive-start/exclusive-end UTC bounds to select the recorded route interval. It reports the duration and excluded sample count without exporting absolute bounds. Sample weights remain estimates; they do not replace exact attributed allocations or frame/tick distributions.

Historical measurements without the new RNG/age controls remain preliminary and are not retroactively certified. The [controlled preview.7 diagnostic](SIMULATION_DIAGNOSTIC_PREVIEW7.json) records full client simulation in this ocean route at **2.0724 ms p95**, above the 1 ms target, with mean 1.3072 ms and attributed mean allocation 1,183,846 bytes/tick. Inclusive environment p95 is 1.0932 ms (ocean core 0.9139 ms); cloud tick p95 is 0.9845 ms. Inclusive stage percentiles cannot be added. This is an instrumented diagnostic with JFR enabled, not a paired benchmark or extraction/submission/GPU measurement. Natural ocean population is 56 at the route's start and end; sky wildlife/events happen to be absent in this phase. The full performance gates remain unmet.

## Preview.8 safety and native capture

Preview.8 limits unverified installed LOD routes to a conservative horizontal native radius, derived from effective render distance with a two-chunk margin and 16-block minimum. It also applies when an installed adapter is disabled, starting or retrying and reports provider `none`. Whole animal swept bounds are admitted together; clouds and other geometry cannot bypass the restriction. This distance restriction does not establish actual distant-terrain occlusion.

Frame capabilities are captured from extraction through queued submission. Frame/world/viewport/reload changes invalidate queued geometry on all routes. If extended depth becomes unusable after an unrestricted extraction, that geometry is omitted; a subsequent bounded extraction restores nearby effects. Actual Iris shadows preserve the main frame state, while an unavailable Iris API advances the epoch and fails closed for that frame. No companion resources or settings are changed.

The frozen preview.8 JAR is 695,351 bytes, SHA-256 `fa4892fd43336a0c38185e8f33928111144c10925e7aa85bd8785b6db949d69f`; production commit is `a07d992205709b36ada261ff10b16fc2c9e1f1e2`. All **254 Java tests**, gametest compilation, CPU reset regression and approved source packaging passed. Four initial new unit tests were corrected to use an explicitly absent frustum, matching the existing isolated range-test setup; they had unintentionally used an uninitialized default frustum.

One native OpenGL default-spawning 512-block capture per view completed with clean process exit. Both retain 320 original 1920x1080 frames and unedited MP4s. All 16 predetermined underwater originals were reviewed, with four borderline frames independently checked. **13/16 are recognizable (81.25%); frames 170, 210 and 250 remain ambiguous.** Readable jelly structure and selected fish bodies are present, while many oblique or mid-distance fish still resemble flat diamonds. This narrow still-sample pass has little margin.

The [portable preview.8 evidence](OCEAN_PREVIEW8_EVIDENCE.json) records original frame/video hashes, projected coverage and limits. The 32 sampled PNGs passed structure/CRC/metadata checks; both MP4s retain zero timestamps and the same separately reviewed encoder/container metadata fingerprints. All 34 files remained unchanged. This is a single-candidate run, not a new before/after comparison or evidence of an overall richness/performance gain. Continuous motion, light pixels and shader/LOD paths remain separate checks.

## Remaining validation

The [preview15 report](OCEAN_PERFORMANCE_PREVIEW15.md) now records strict matched
native pairs, the exact cloud-sampling allocation change, and a frozen packed-output
oracle. The five interleaved uncapped comparisons, final 0.2.1 no-regression checks,
complete simulation budget, continuous movement/LOD review, distant occlusion and
reload/resize/world lifecycle checks remain open. Calibrated preview13 light-pixel
measurements cover one route per view and do not establish complete ocean coverage.
Independent upstream controls and shader-pack source candidates do not certify
Overhead compatibility. See the [release gates](0.3-PREVIEW.md).

Six selected Overhead-absent Vanilla/Sodium controls passed their basic native marker and clean-exit checks. The [upstream controls report](UPSTREAM_CONTROLS.md) records their exact scope and identities. All eight Iris shader recipes separately executed Overhead-absent controls with both Sodium versions. Fourteen have readable day/night fixtures; Arc's two nighttime visual prerequisites remain blocked. The [shader controls](UPSTREAM_SHADER_CONTROLS.md) do not certify Overhead. Separate [LOD lifecycle controls](UPSTREAM_LOD_CONTROLS.md) record two clean Voxy exits and the isolated DH shutdown timeout.

Raw recordings, timing logs, worlds, machine paths and runtime configuration remain local. No personal Prism configuration or driver setting was changed by these optimizations.
