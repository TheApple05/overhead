# Photon preview 25: routing works; underwater readability still fails

The isolated Photon 1.4 run completed both natural 512-block ocean routes, the separately labeled constructed control, normal world closure and a clean process exit. The visual gate failed: recognizable jelly strand structure appeared in only **2 of 16 predetermined underwater frames (12.5%; required 80%)**. No confidently readable fish bodies or jelly bell volumes appeared in those frames. This is not shader, LOD, performance or 0.3.0 release certification.

The exact production archive is `0.3.0-preview.25-shader+mc26.3`, SHA-256 `a02fd8fb55be32382ac99dbc30b3150e2fa66bd8a6d489466350d1ee5a658c66`. It contains the P21-based semantic routing and pipeline lifetime correction; it does not include the separate P22 compact-geometry or P24 star changes. The matching [machine-readable summary](SHADER_PHOTON_PREVIEW25.json) records archive, harness, recipe and video hashes.

## What the run establishes

The test used Minecraft 26.3, Java 25, Fabric Loader 0.19.5, Fabric API 0.161.0+26.3, Iris 1.11.7+mc26.3, Sodium 0.9.2+mc26.3 and the pinned `photon_v1.4.zip`. The original 139 upstream dependency entries were retained; the production and QA archives brought the classpath to 141 entries. No DH or Voxy configuration was tested. The owned process exited with code 0 in 151.406 seconds, without forced termination.

The ledger observed ten completed actual Iris pipeline assignments and no assignment failures. It associated submitted render types with those assignments and counted actual completed selected-emitter returns. Natural surface rendering forwarded 2,038,020 body vertices to `ENTITIES_TRANSLUCENT` and 3,151,086 core vertices to `EMISSIVE_ENTITIES`; underwater rendering forwarded 1,849,314 and 2,899,920 respectively. These are repeated CPU submission totals across the route, not animal counts or evidence that every vertex produced a visible pixel. Explicit soft-halo, native, LOD, shadow and stale-frame vertex totals were zero in this run.

Natural route checkpoints retained saved production defaults and `AUTO` ownership. Effective atmosphere ownership yielded to Photon: vanilla clouds were configured to `FANCY`, Overhead cloud replacement and depth tint were inactive, and the Iris clock advanced normally. This checks ownership predicates; no fog-buffer equality or GPU completion is claimed.

Both routes recorded 160 geometric candidate samples over 640 live client ticks. Effect candidates appeared in 100% of surface and underwater samples, with no empty-effect sample interval. Animal candidates appeared in 100% of surface samples and 99.375% underwater; their p10 counts were 7 and 6. These projection/bounds measurements pass the coverage protocol, but do not establish lit pixels, texture survival or recognizable anatomy.

The later constructed control remained separate from natural spawning evidence. Its disposable configuration save succeeded on the first attempt, with exact in-memory and freshly loaded disk settings verified and its tick observer detached. The bounded AccessDenied retry path was not exercised by this successful native run.

## What still fails visually

All 16 original, unedited 1920×1080 underwater PNGs at frame numbers 10, 30, …, 310 were reviewed at original detail. Frames 70 and 230 contained recognizable jelly strand structure. Faint, partial or clipped hints elsewhere were excluded from the conservative count. Fish bodies and jelly bell volumes remained too dark to read; bright dots and discs dominated. Frame 210 contained conspicuous large, hard-edged foreground discs.

All reviewed originals had valid PNG chunk CRCs and only `IHDR`, `IDAT` and `IEND` chunks; no embedded text, EXIF, ICC profile or time metadata was present. Raw media remains local and was not transformed or published with this summary.

Actual program coverage did not solve visual readability. The natural report does not yet retain per-animal projected size, alpha and light-input distributions, so it cannot isolate lighting, distance, texture cutoff and fog. The next proposed test holds one original admitted animal snapshot fixed at two predetermined wet camera distances and varies only BODY lightmap inputs. It makes no default brightness, fog or population change.

## Preserved failures and lifetime correction

The original P23 run failed when successful optional Iris bindings were replayed after invalidation. The pinned Iris implementation rejects duplicate assignments. P25 preserves successful process-lifetime bindings and retries only pending unsuccessful entries; frame/depth invalidation remains separate.

P25 R1 passed natural program checks but failed the later constructed QA control because its list-only publication omitted semantic groups. P25 R2 passed natural program checks but failed on an AccessDenied exception during the disposable pool configuration save. Both failed outcomes, their raw evidence and their frozen inputs remain preserved. QA-only grouped publication and bounded save recovery enabled R3 to complete; earlier failed runs were not reclassified.
