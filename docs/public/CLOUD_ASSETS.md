# SFCR cloud detail

Overhead reuses a small cloud-lighting technique from
[Rivmun's SuperFancyCloudsRefabricated](https://github.com/Rivmun/SuperFancyCloudsRefabricated)
under its MIT license. The current default `v1.x` source was inspected at revision
`0f7e42a8ea350b6f177b33ec1511656a49ede07e` (source metadata version 1.9.5.1).
This is a focused adaptation into Overhead's Minecraft 26.3 client renderer.

The inspected source contains a white rendering texture and a project icon, rather
than painted cloud artwork. Those bitmaps are not imported: they would not improve
Overhead's existing cloud material. The useful reusable material is the code that
accumulates cloud thickness from the top of each column, releases that thickness
across empty cells, and dims the deeper parts of a cloud.

Overhead applies that technique to the occupancy it already computes. Depth is
measured in world blocks and capped at 32 blocks, adding at most about 12.5% dimming.
Neighboring faces use exactly the same depth at each shared, rounded corner, so
the change produces a gradual bright-rim/shaded-body transition. It preserves
the existing silver daylight, warm horizon color and cool blue night palette.
Alpha stays fully opaque; the exterior remains closed and keeps hiding far-side faces.

The top-down pass visits each existing occupancy cell once, then caches corner
lighting during the existing mesh publication. It performs no world/chunk reads,
additional density sampling, render-thread sampling or ray marching. Geometry,
quad caps, density fields, layer drift and extraction windows keep their existing
behavior. Frozen refreshes keep the published geometry and lighting unchanged.
Overhead still yields cloud ownership when SFCR or another recognized cloud
renderer is installed.

The adapted source portions are `CloudData.buildMesh`'s column thickness and
one-cell decay, and `Renderer.rebuildCloudMesh`'s thickness dimming. Their pinned
source hashes and reuse boundaries are in [data/cloud-source.json](../data/cloud-source.json).
The full MIT license and detailed notices ship in `META-INF/licenses/sfcr.txt`
and `sfcr-lighting-notice.txt`. The earlier six-neighbor surface-extraction
adaptation from `v2.x` revision `4c5e36938c3fa2b4977c6ec36e6ba8debe399dde`
remains separately attributed.

This change adds cloud lighting to Overhead's existing renderer. It does not
bundle SFCR's runtime, configuration library, server behavior, seed handling,
networking, weather changes, world probes or renderer replacement.

Deterministic checks cover shared-corner equality, opaque alpha, physical-depth
consistency across voxel qualities, air-gap recovery, bounded shading and the
existing complete-surface/freeze budgets. Native cloud captures and their exact
tested configurations belong in the release validation report; source and unit
checks alone do not establish appearance or GPU performance.
