# Independent upstream native controls

Six selected Overhead-absent controls entered a disposable world, rendered the known native marker fixture, closed the world normally and exited with code 0 without forced termination. These are prerequisites for later compatibility tests, not Overhead compatibility passes. They do not certify full OIT behavior, shaders, LOD rendering, performance or a stable release.

The [portable control JSON](UPSTREAM_CONTROLS.json) records exact report/launch identities, dependency versions and hashes of the 12 original day/night PNGs. Raw reports, logs, local paths and device details remain private. External dependency archives and the screenshots themselves are not included in the source export.

## Selected completed runs

- Fabric/Vanilla renderer, classic transparency: `upstream-vanilla-classic-r4`.
- Fabric/Vanilla renderer, native improved transparency selected: `upstream-vanilla-oit-r2`.
- Sodium `0.9.2+mc26.3`, classic: `upstream-sodium092-classic-r1`.
- Sodium `0.9.2+mc26.3`, native improved transparency selected: `upstream-sodium092-oit-r1`.
- Sodium `0.9.3-beta.1+mc26.3`, classic: `upstream-sodium093b-classic-r1`.
- Sodium `0.9.3-beta.1+mc26.3`, native improved transparency selected: `upstream-sodium093b-oit-r1`.

The actual native transparency option was reported as false for each classic run and true for each improved-transparency run. All use Minecraft 26.3, Java 25, Fabric Loader 0.19.5, Fabric API 0.161.0+26.3 and OpenGL, with 1920x1080 captures. Iris, DH, Voxy, Overhead and production-dependent Overhead QA are absent; no shader pack is active.

The four Sodium runs use frozen independent control JAR SHA-256 `f58c369221d59101f01e42448502172d23c6fd0cf12347c4e7e570c99e1e459e`. The earlier Vanilla controls retain their own report/spec identities; this report does not assign that later frozen-JAR identity to them.

Portable external archive references are:

- `sodium-fabric-0.9.2+mc26.3.jar` — SHA-256 `87a5bb39f7e6e41106e77f122f82fc93f9d3bc0b6ebcb746b314172a446a287a`.
- `sodium-fabric-0.9.3-beta.1+mc26.3.jar` — SHA-256 `84cdb90d273aadbc00cddbcc82ede6e44fd33ac635f23c1d43fec28cc43b9bd6`.

## Original-frame review

All 12 original PNGs were inspected individually at original detail, without image editing, cropping, rescaling or montages. Every frame shows the magenta platform and distinct blue/lime cubes above ordinary ocean. Daytime frames retain textured water and near-seafloor/kelp detail at the margins. Night frames retain dark but distinct marker geometry and a starry sky; distant terrain visibility is limited by darkness.

No obvious corrupt black/flat frame or clipping of the colored positive-control fixture was observed. Distant water/fog boundaries can be angular. Small square-like light points in these Overhead-absent night skies are consistent with stars; they do not identify the owner of the previously observed dark underwater squares.

All 12 PNGs passed bounded structure/CRC and metadata checks, and their hashes and sizes remained unchanged after review. Metadata checks and basic fixture visibility do not prove correct complex transparency ordering, hidden-terrain occlusion or the behavior of effects absent from these controls.

The six selected successes do not establish universal startup reliability. Overhead rendering, shader packs, separate DH/Voxy configurations, lifecycle stress, extended exploration, full-modpack behavior and performance require their own tests. Prepared shader-control inputs are outside these six completed runs and do not count as passes.
