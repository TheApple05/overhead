# Material-role source checkpoint

Preview21 combines the separately measured water-cache optimization with explicit
ocean material intent. It does **not** change shader routing or resolve the failed
Photon visual check. The latest reviewed gameplay remains preview18.

Producer layouts distinguish lit bodies, anatomical glow and soft halos without
changing `AmbientQuad`, the material enum or atlas assets. Layouts remain attached
to immutable ranges through culling, source admission and sorting. Old constructors
retain legacy behavior; unknown or mismatched layouts use legacy rendering.
Only opt-in shader extraction allocates triangle-role buffers. Published buffers
remain independently owned. Ordinary native and existing shader emitters retain
their output.

The combined build passes 323 Java tests. A clean export of source commit
`077fe8497c4b84d0ff3176735cc60100b5fcdce3` passes ten existing CPU QA programs,
the 45 packed and 108 cloud reference fixtures, and 171 Python tests with one
expected Windows skip. It reproduces the production JAR byte for byte:
`e21610b3163e471f12467ec894e78bbfd907ad41d02ffe29cf182ccd182c2664`.
Its manifest-only source archive contains 436 files, SHA-256
`5151f707a7650dde4bc2761245c3a58b1196136576dbae78f99acce2f035c3c7`.
The [aggregate reproduction record](MATERIAL_ROLE_SOURCE_PREVIEW21.json) identifies
all three artifacts. This later note is not part of that pinned source archive.

The [water-cache evidence](PERF_WATER_CACHE_PREVIEW19.md) belongs to its isolated
candidate. A later ordinary native allocation diagnostic of the combined build
matches all 160 retained scene samples against that candidate, excluding only
the interpolated render-camera diagnostic. Mean simulation allocation rises
0.75%, from 1,049,030.76 to 1,056,892.58 bytes/tick. Ocean allocation is nearly
unchanged. Preview21 full simulation p95 is 1.716 ms/tick, still above 1 ms.
Both runs exit cleanly. This is one instrumented run per version, not five
interleaved CPU comparisons; no causal CPU improvement or performance gate pass
is established. The aggregate record identifies the reports and frozen harness.

Neither these build checks nor the unfinished constructed material diagnostic
establish visual, shader, LOD, GPU or stable-release acceptance.
