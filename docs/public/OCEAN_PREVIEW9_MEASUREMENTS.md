# Preview 9 ocean visibility measurements

Preview 9 still needs stronger surface illumination. On one natural 512-block
route, only 121 of 320 surface frames exceeded the calibrated bright-cyan pixel
floor. All 320 underwater frames exceeded it. Separately, 14 of 16 predetermined
underwater stills contained recognizable fish bodies and tails or jellyfish bells
and tentacles. These measurements describe different things and do not establish
release acceptance.

The production JAR is `0.3.0-preview.9+mc26.3`, SHA-256
`8717e1c26f638b45e78f74f33ae2157dc719268887e0e674606d93c2ff4a58f6`.
The isolated native run used default natural populations, no shaders or LOD
provider, and 1920x1080 captures. It closed normally and exited without forced
cleanup. The [portable results](OCEAN_PREVIEW9_MEASUREMENTS.json) retain artifact,
route and executed QA identities, aggregate results and original-frame hashes.

## Light pixels

The read-only analysis counts pixels in the bottom 75 percent of each original
frame with green at least 100, blue at least 90 and green times five greater than
red times six. Twelve stationary mesh-OFF controls set a shared conservative
floor of 144 pixels, one above the largest background count. The rule and floor
were not reduced after observing the surface failure.

- Surface: 37.8125 percent of frames meet the floor; median 80 bright pixels,
  p10 6, and longest interval below the floor approximately 1.897 seconds.
- Underwater: 100 percent meet the floor; median 2,286 bright pixels, p10 814,
  and no sampled interval below the floor.
- Five of six stationary ON controls exceed the same floor. Surface station 0
  has only 32 bright pixels and remains a failed control.

OFF/ON/OFF controls use identical stationary cameras at three fixed route
stations per view. The hide switch suppresses submitted Overhead meshes. Its
existing animation freeze clears Overhead-owned native particles equally for ON
and OFF; vanilla particles, tint and fog keep their settings. These stationary
controls are not synchronized moving OFF footage. Cyan pixels are a light proxy,
not exact counts of effects, wildlife, all visible colors or recognizable anatomy.
Surface illumination remains a visual improvement target.

Projected surface candidates occur in every four-tick geometry sample, despite
the much lower bright-pixel presence. Projected current candidates occur in
53.125 percent of surface samples and 29.375 percent of underwater samples.
The median ocean block-read count reaches the Balanced cap of 512 in both views.
Those counts support investigating both material visibility and how the existing
read budget is shared; they do not establish visible light or a proven cause.

## Wildlife recognition

The independent review examined the original full frames 10, 30, 50 through 310,
at steps of 20, without image edits or brightness adjustment. A passing frame
needed a complete fish body with a separate tail, or a complete jellyfish bell
with visible hanging tentacles. Tiny diamonds, glow alone and cropped fragments
did not count. Fourteen frames pass this narrow 80-percent still-recognition
criterion; frames 170 and 250 remain ambiguous.

The review also found thin-looking distant fish, uneven clusters, sparse central
views and opaque dark squares whose owner has not been established. There is no
matched-baseline visual improvement claim: natural capture phase differs from
earlier previews. Temporal motion, LOD transitions, complete terrain occlusion,
extended exploration, compatibility and performance remain separate checks.
These originals have not been approved for media publication; this report
publishes hashes and aggregate measurements only.
