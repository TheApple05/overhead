# Independent DH and Voxy lifecycle controls

Voxy 0.2.20-beta completed the independent native fixture and exited cleanly with both Sodium 0.9.2 and 0.9.3-beta.1. The isolated DH 3.3.4 control rendered both fixture frames but reached its unchanged 180-second timeout and required owned process cleanup. Its normal world closure is unconfirmed, so the DH lifecycle result is blocked.

These controls check nearby native marker visibility and lifecycle behavior. They do not prove that actual distant LOD terrain was present, that a ridge occluded scenery, or that either companion works with Overhead. The [portable result JSON](UPSTREAM_LOD_CONTROLS.json) retains the failure alongside the two successes, exact launch/archive identities and hashes of all six original PNGs.

## Frozen configurations

- `upstream-dh334-only-classic-r1`: DH 3.3.4 with Fabric API and the independent frozen fixture; Sodium, Iris, Voxy and Overhead are excluded by the recipe.
- `upstream-voxy092-classic-r1`: Voxy 0.2.20-beta with Sodium 0.9.2+mc26.3; Iris, DH and Overhead are absent.
- `upstream-voxy093b-classic-r1`: Voxy 0.2.20-beta with Sodium 0.9.3-beta.1+mc26.3; Iris, DH and Overhead are absent.

All use Minecraft 26.3, Java 25, Fabric Loader 0.19.5, Fabric API 0.161.0+26.3, an OpenGL Minecraft backend and classic transparency. No shader pack or user-instance configuration is copied into the new disposable game directories. The frozen independent control JAR is SHA-256 `f58c369221d59101f01e42448502172d23c6fd0cf12347c4e7e570c99e1e459e`; its source checks that Overhead and production-dependent QA are absent before capturing images. All 164 pinned inputs remained unchanged across the three runs.

## Lifecycle and image results

The Voxy runs report the expected loaded Voxy/Sodium versions, inactive shaders, Iris/DH absence and normal world closure. They exit with code 0 without forced cleanup, after 32.423 and 30.765 seconds respectively. Voxy's rendering engine is not exposed by this frozen fixture; Minecraft's OpenGL backend is recorded separately.

DH's loader list identifies DH 3.3.4 and the independent fixture. Its own categorical lifecycle log reports successful binding to `Blaze3D: OPEN_GL`; its persisted engine setting is `AUTO`. Both native screenshots were saved, but no final control report or normal-world-close confirmation was written before owned cleanup at 180.427 seconds. Those missing final fields remain unconfirmed in the JSON. A strict owned-PID thread inspection found no live process after timeout cleanup, so no fresh thread dump or blocked-call diagnosis is claimed. No DH retry or settings change followed this failure. This single gametest scenario does not establish a general DH defect.

All six originals show the complete magenta platform and distinct blue/lime cubes above textured water. Angular distant-water/fog boundaries are visible. The PNGs were viewed individually at original detail without editing, cropping, zooming, resizing, montages or brightness changes. All six passed bounded structure, chunk CRC and metadata checks; hashes and sizes remained unchanged after review. Readable screenshots do not override the failed DH lifecycle result.

The runs were serialized with checks for unrelated Java processes and process ownership restricted to each launched control. No unrelated Java process or consecutive shared startup instability was detected. Process durations describe lifecycle observations, not frame-time benchmarks. Raw logs, launch recipes, paths, device details, external archives and original images remain private. Separate Overhead, distant-terrain, occlusion, lifecycle-stress and performance tests are still required.
