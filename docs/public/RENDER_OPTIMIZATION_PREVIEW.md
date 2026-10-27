# Rendering work after the ocean detail preview

The latest reviewed ocean footage remains the [frozen preview.4 pair](OCEAN_DETAIL_PREVIEW.md). Later builds contain rendering changes that still require matched native measurements and in-game checks. Stable 0.3.0 is not accepted.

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

The CPU-only regression replays two 6,000-tick sequences against fresh constructor state and checks reset guards, retained bindings and callback boundaries. It passed against both the frozen preview.7 production JAR and actual compiled development outputs. The portable `benchmarkResetRegression` Gradle task is included in CI. The prepared immutable native QA snapshot contains 22 executed sources, 33 classes and two runtime resources; its first native execution remains pending.

JFR collection includes preparation and warmup. The streaming summarizer accepts paired inclusive-start/exclusive-end UTC bounds to select the recorded route interval. It reports the duration and excluded sample count without exporting absolute bounds. Sample weights remain estimates; they do not replace exact attributed allocations or frame/tick distributions.

Historical measurements without the new RNG/age controls remain preliminary and are not retroactively certified. The previous full-simulation diagnostic exceeded the 1 ms p95 target. Current cloud/group optimizations need fresh controlled native measurements before that status can change.

## Remaining validation

Native checks of grouped extraction, shader body lighting and cloud sampling remain open. So do the five interleaved uncapped comparisons, final 0.2.1 no-regression checks, calibrated visible-light pixels, continuous movement/LOD review, distant occlusion and reload/resize/world lifecycle checks. Independent upstream controls and shader-pack source candidates do not certify Overhead compatibility. See the [release gates](0.3-PREVIEW.md).

Six selected Overhead-absent Vanilla/Sodium controls passed their basic native marker and clean-exit checks. The [upstream controls report](UPSTREAM_CONTROLS.md) records their exact scope and identities. All eight Iris shader recipes are prepared for both Sodium versions; prepared recipes do not count as executed tests.

Raw recordings, timing logs, worlds, machine paths and runtime configuration remain local. No personal Prism configuration or driver setting was changed by these optimizations.
