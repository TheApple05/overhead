# Photon body-light diagnostic

Two constructed experiments isolate a material problem seen in the natural
preview25 Photon run, where recognizable wildlife appeared in only 2/16 reviewed
underwater samples. They do not replace that natural-route result.

Each experiment retains one original 24-animal source snapshot and uses actual
anchored underwater cameras at horizontal distances of 8 and 12 blocks. Each
camera captures three original 1920 by 1080 images. Geometry, textures, colors,
alpha, normals, sky-light inputs, creature poses and population remain unchanged.
BODY uses the observed `ENTITIES_TRANSLUCENT` program; CORE uses the observed
`EMISSIVE_ENTITIES` program. Soft halos are omitted. Photon keeps its own live
clock and fog, so the image comparison is qualitative rather than pixel equality.

The first experiment compares the original inputs with minimum block-light
coordinates of 128 and 240. The second compares the originals with 192 and 240.
At both distances, 128 leaves bodies difficult to read. The 192 input makes fish
bodies, tails and jellyfish bell outlines readable while remaining dimmer than
240. The brightest setting exposes those structures more strongly. All twelve
original images were viewed without crops, brightness edits or other transforms.

Each image submits 1,710 BODY vertices and 636 CORE vertices, with 198 halo vertices
omitted. Of the BODY vertices, 1,662 originally have block light 0 and sky light
240; 48 brighter eye vertices already have both at 240. The experiment raises
only the former block coordinate and retains the eyes and all sky inputs. CORE's
mixed light distribution is unchanged. Per-camera hashes confirm that the other
submitted attributes and complete source triangles remain unchanged.

The 24 animals use 424 admitted quads and all four source topologies, with 19
loaded-world reads out of a 256-read allowance. Median projected BODY widths are
74.76 pixels at 8 blocks and 50.35 pixels at 12 blocks; minima are 35.49 and 23.75
pixels. Lighting therefore contributes to darkness in this adequately sized
constructed case. These measurements do not establish natural animal distances,
actual light-pixel counts, shader fog's relative contribution or route coverage.

Both runs exit normally: 36.297 and 36.235 seconds, without forced termination.
Their exact frozen controllers validate actual assignments, callback returns,
fluent vertex forwarding, source/camera identity, lifecycle counters and original
PNG hashes/metadata. The tested production remains preview25, SHA-256
`a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66`.
The [aggregate record](SHADER_BODY_LIGHT_DIAGNOSTIC_PREVIEW25.json) pins both runs.
Raw images and reports remain local.

A separate preview26 candidate applies the tested minimum of 192 only to explicit
BODY spans under recognized active Photon 1.4. It preserves the old emitters and
native/legacy paths and keeps CORE separate. Its 349 Java tests and 45/108 golden
fixtures pass. A subsequent [natural test](SHADER_PHOTON_PREVIEW26.md) confirms
the actual shader inputs and a clean exit, but recognizable anatomy remains
2/16: the visual gate still fails. It is not included in the playable satellite
preview24 checkpoint.
Performance, shader/LOD compatibility and stable-release acceptance remain open.
