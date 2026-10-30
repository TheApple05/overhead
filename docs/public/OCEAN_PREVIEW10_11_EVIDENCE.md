# Surface material and owned-mote previews

Preview 11 keeps the brighter surface colors from preview 10, shares one texture
across each bloom instead of repeating it in every water cell, and fades the
outer patch boundary to zero. Surface-current strips also share continuous UVs.
Overhead-produced underwater biome motes now use the existing soft AAA halo
asset, within their shared admission and lifetime limits. Vanilla particles are
unchanged. All 81 reviewed resource assets retain their hashes.

The preview 11 build passes 284 Java tests, including material-coordinate,
water-validation, ownership and cleanup regressions. The separate CPU QA mains
also pass. Its native 512-block surface and underwater routes completed and
exited with code 0 without forced cleanup. Build success and these routes do not
constitute stable-release, shader, LOD or performance acceptance.

Production JAR SHA-256:
`dd64ec6155e4a66cc83a73e553a710ab85a81aace8568b6b6dbdbb8a93e2e097`.
The production source commit is `08ac2d1`. Raw captures and machine-specific QA
files remain outside the publication tree.

## Actual light measurements

The [portable evidence](OCEAN_PREVIEW10_11_EVIDENCE.json) records every capture's
production, executed-QA and route identities. All three datasets use a shared
155-pixel floor, the largest calibrated background floor across their twelve
stationary OFF controls. It is never lowered to improve a later score. The RGB
rule and bottom-75-percent crop remain those of the original measurement.

- Preview 9: 36.5625 percent of surface frames exceed the common floor.
- Preview 10: 69.0625 percent of surface frames exceed it.
- Preview 11: 65.9375 percent of surface frames exceed it.
- All three underwater captures exceed it in all 320 frames.

Surface illumination remains incomplete. These are descriptive measurements of
separate native captures, with different natural animation phases and executed
QA identities. They do not prove a causal gain or regression between previews.
The native pixel count is separate from projected geometry, recognizable animal
structure and the complete living-world acceptance conditions. Stationary OFF
controls are not synchronized moving OFF footage.

The preview 10 independent still review identifies wildlife structure in 14 of
16 predetermined underwater frames, but also finds repeated surface patterns,
straight seams and rectangular patch edges. Preview 11 specifically addresses
those material issues. Its independent review recognizes wildlife in 15 of 16
underwater stills, with frame 210 ambiguous. Softer edges and less fine repetition
are visible, but coarse bands, straight seams, rectangular light regions and
central gaps remain. This still-recognition result remains separate from light
pixels and temporal visual acceptance. No screenshot or video is approved for
publication by this report.

## Timing input correction

The first complete owned-render timing pair for previews 5 and 9 exited cleanly,
but the strict comparator rejected it because ocean geometry counts differ.
The recorded simulation observations use slightly different interpolated render
camera positions despite equal live tick counts and route distances. Those runs
remain confounded diagnostics; no appearance-preserving CPU or allocation gate
is claimed from them. A new QA-only tick-camera control is being verified before
repeating the comparison. The five interleaved release benchmark and the separate
compatibility/lifecycle matrix remain open.
