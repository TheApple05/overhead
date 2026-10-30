# Independent upstream shader controls

All 16 selected Overhead-absent shader controls entered a disposable world, reported the exact requested shader active without Iris fallback or a stored shader error, closed the world normally, and exited with code 0 without forced termination. Fourteen controls also have readable colored fixtures in both original day/night stills. Arc's night fixture is unreadable on both Sodium versions, so those two nighttime visual prerequisites remain blocked.

These are upstream prerequisites for later Overhead tests. They do not certify Overhead rendering, complete shader correctness, LOD integration, distant occlusion, temporal stability, performance or a stable release. The earlier [six native controls](UPSTREAM_CONTROLS.md) retain their separate scope.

The [portable shader-control JSON](UPSTREAM_SHADER_CONTROLS.json) records exact archive, launch, report and original-frame hashes, including the blocked frames. Raw logs, local paths, device details, private launch recipes, external dependency archives and original screenshots are excluded from this source export.

## Tested inputs

Each of these eight archives ran separately with Sodium `0.9.2+mc26.3` and `0.9.3-beta.1+mc26.3`:

- Arc `0.15.2`.
- Bliss `2.1.2`.
- Complementary Reimagined `r5.9.3`.
- Complementary Unbound `r5.9.3`.
- Exposa, archive `exposa 5 release new.zip`.
- Fantasy Shaders Reimagined `v1.11`.
- Kappa `5.3`.
- Photon `1.4`.

All controls use Minecraft 26.3, Java 25, Fabric Loader 0.19.5, Fabric API 0.161.0+26.3, Iris 1.11.7+mc26.3, OpenGL and classic transparency. Captures are 1920x1080. Overhead, production-dependent Overhead QA, DH and Voxy are absent. Each fresh disposable configuration selects only its pinned shader archive; user instance settings are untouched.

The independent control JAR SHA-256 is `f58c369221d59101f01e42448502172d23c6fd0cf12347c4e7e570c99e1e459e`. Its [source fixture](../../src/compatControl/java/dev/overhead/compatcontrol/CompanionControlGameTest.java) checks that Overhead and its dependent QA mod are absent, verifies the placed native markers, and records the active shader state. The public `runCompatControl` configuration is in [build.gradle](../../build.gradle); the recorded runs use frozen source/resources, a frozen JAR, and immutable per-profile launch clones. All 208 pinned shared and recipe inputs remained byte-identical through the queue.

## Original-frame review

All 32 original PNGs were viewed individually at original detail without editing, cropping, rescaling, brightness adjustment, montages or reencoding. Thirty show the complete magenta platform and distinct blue/lime cubes above shader-rendered ocean. All 32 pass bounded PNG structure, chunk CRC and metadata checks; hashes and sizes were rechecked unchanged after review.

Arc's original night frames are visually near-black: the platform, cubes, water and sky cannot be identified. This reproduces on both Sodium versions even though the active-pack and sampled-pixel checks pass. The fixture waits 40 game ticks after setting night before capture. No longer exposure wait or shader-setting experiment was run, so these observations do not identify a defect or its cause. Both frames remain recorded as blocked visual prerequisites.

Several packs have heavy horizon haze or angular distant-water boundaries. Exposa's night stills show star-like points below the cloud horizon in an Overhead-absent scene; those stills do not establish ownership or complete shader correctness. The other readable fixtures establish only basic above-water scene visibility.

All 15 newly delegated runs were serialized, with checks for unrelated Java processes before and during each launch. No unrelated Java process or shared native instability was detected. Process-completion durations in the JSON describe lifecycle observations; they are not frame-time or rendering-performance measurements. These successful single runs do not establish universal startup reliability or lifecycle stress coverage.
