# Ground and ocean satellite checks for preview24

The unchanged experimental `0.3.0-preview.24-sky+mc26.3` now completes two
fresh, fixed native views at ordinary surface heights. Both captures retain
default clouds, ocean effects and other sky scenery. Each records 2,400 real
production ticks, twelve predetermined original 1920×1080 stills and 1,200 video
source frames, then closes the world and owned process normally. No population,
RNG or scheduler reset, preview, manual simulation tick, terrain edit or camera
tracking is used.

The fixed land column is a generated swamp at WORLD_SURFACE height 89. The ocean
view uses the previously pinned deep-ocean route station 0: sea level 63, native
server seafloor 38 and player foot height 64. Both use yaw 0, pitch −35 and FOV 90.
These are stationary spectator views, not walking or ocean-exploration routes.
Ten stable production ticks with advancing native frames precede recording;
startup observations remain in the report. All 2,400 captured tick observations
share one camera and projection hash in each run.

Natural source points occur in **2,225/2,400 land samples** and
**2,218/2,400 ocean samples**. Projected points occur in **1,899** and **1,556**
samples respectively. The land scene reaches the existing 14-light cap, with a
12-point train; the ocean scene reaches 12 lights, with a 10-point train. These
are source and projection measurements, separate from visible pixels.

All 24 original stills were viewed without crops or edits. A subtle, regularly
spaced train is recognizable in **5/12 land stills**, at ticks 600 through 1,400.
Two clipped train points at 1,600 are insufficient to count as a recognizable
train. Later land stills contain individual satellites, not another train.
The ocean train has no projected points in any of its twelve predetermined
stills, so **0/12 show a recognizable train**. Individual satellites remain faint
and star-like. The fixed view was retained despite that result. Full encoded
video playback has not been reviewed.

After footage, satellite-only OFF/ON/OFF controls preserve the naturally obtained
endpoint and matching Overhead scene, ambient-geometry, star, camera and projection
hashes. The land endpoint has one projected individual satellite. Its 144-pixel
analysis region contains **12 stable brightened pixels and zero local OFF drift**;
the changed footprint spans 4×4 pixels including halo, not an exact bright core.
The full land image has 51 stable changed pixels and 2,666 OFF-drift pixels;
the other 39 stable pixels are unattributed. The ocean endpoint has two logical
points and zero projected points. Its 142 global stable changes and 37,405
OFF-drift pixels provide **no satellite-pixel positive control**. Global changes
must not be reported as satellite light pixels or as zero background drift.

All 24 scheduled cloud observations match their requested source and actual
camera. Land samples include 31 projected point observations with cloud faces
farther away than the light, and none with a cloud face between camera and light.
Ocean samples contain no cloud-ray intersections. These are geometry candidates,
not alpha, raster or native-depth measurements. Terrain overlap remains explicitly
unavailable. No sampled cloud face lies in front of a satellite, so cloud hiding
a satellite was not tested. The finite nearby routes do not establish
astronomical distance.

The first two ground-QA attempts remain invalid and preserved. Their strict
receipt comparison exposed Minecraft 26.3's client `OCEAN_FLOOR` heightmap as
unavailable: it is a server `LIVE_WORLD` map and is not sent in client chunk
packets. QA v2 measures the server map, explicitly marks the client value
unavailable, and strictly compares all eleven shared available fields. It never
synthesizes a client height. Production's client-supported
`MOTION_BLOCKING_NO_LEAVES` observation is unchanged.

The final minimal harness passes 174 packaged existing guards, 77 surface guards,
the actual frozen preview21 inactive-loading proof and 23 targeted v2 Python
tests. The unchanged production build retains its prior 362 Java tests and 45/108
packed/cloud fixture results. Both new runs independently attest ordinary
OpenGL without Sodium, Iris, DH or Voxy. Production still reports raw backend
`OTHER`; QA preserves it and separately verifies the actual OpenGL device.

These observations do not pass visual-release, performance, terrain/cloud
occlusion, shader, DH/Voxy, weather, exploration or full-modpack acceptance.
Unverified LOD depth still omits satellite geometry. All reviewed PNG metadata
and CRC checks pass; MP4 metadata remains marked for review. Raw media remains
private and is not approved for publication here.

The JAR remains 746,123 bytes, SHA-256
`b2852861958af454a099d55b723bff947cfbeeb87d71c9943bd98dd20a099924`.
The [aggregate record](SATELLITES_GROUND_PREVIEW24.json) pins the new protocol,
original evidence and independent review. The earlier
[zenith-station report](SATELLITES_PREVIEW24.md) remains a separate result.
