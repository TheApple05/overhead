# Frozen preview.4 ocean detail evidence

The frozen `0.3.0-preview.4+mc26.3` build meets **one predetermined underwater still-sample gate: 13 of 16 frames (81.25%)** contain conservatively recognizable wildlife. Frames 10, 170 and 210 remain ambiguous. Thirteen clear frames are the minimum needed for the 80% threshold, so the result has little margin. This is not full visual, performance, compatibility or release acceptance.

The [portable evidence JSON](OCEAN_DETAIL_PREVIEW.json) contains the exact production and QA identities, four unchanged video hashes, all 16 candidate recognition-frame hashes, projected coverage and the separate diagnostic result. Raw reports, logs, recording ledgers, local paths and device/driver details remain private. The [preview.3 report](OCEAN_ALL3_PREVIEW.md) is historical evidence for a different frozen build and capture pair.

## Exact matched scope

The candidate production commit is `cc06d85a68f0b122c7eac73876fb187f1427dc5b`; its production JAR SHA-256 is `841ef3ea80efc15bdafa1701c6defa2d2e3903a8bdb8a2f427fae0d7bb0fb75c`. That frozen build passed **219 deterministic Java tests**. The baseline is `0.2.1+mc26.3`, commit `73d01508660c243a3392f264e72816079bd5d9f8`, JAR SHA-256 `b0fe6ae5f523a0ebc6436921823e2e5875edc1a31199670be62a4e123d99c246`.

Both footage runs use the same Minecraft 26.3/Java 25 native OpenGL runtime and the same default-spawning Balanced 512-block route at 1920x1080. All 51 compared dependency versions and archive identities match within inventories of 53 mod IDs. Existing settings match; the candidate's added defaults are `bookGlyphs=true` and `atmosphereOwner=AUTO`. Neither shaders nor a LOD provider is enabled in this pair. Both processes exited cleanly.

QA identity schema 3 matches 21 executed source files, 29 compiled classes and two processed runtime resources. The normalized source hash is `083977be967e129bf061c4f4756ae66e423ea9bb2bbe3513aad281617bc8610a`; the compiled-class hash is `4c48c716cfc2b3bbdf74f1e553d7798ebdd5033cb3fcf197f3b13fe6c81d4970`. The full route hash is `a56c0925aff87eb54d652596cb402d48520f8822a3275a84d8850136b948ba26`.

## Recognition and projected coverage

All 16 predetermined candidate underwater frames, indices 10, 30, 50, through 310, were inspected at original size without crops, rescaling, editing or montages. A clear score requires a recognizable fish body and distinct tail outline, or a jelly bell with visible hanging tentacles. Glowing points, generic diamonds, tiny uncertain marks and cropped-only fragments do not qualify.

Only five corresponding baseline frames—30, 130, 170, 210 and 290—were inspected for qualitative comparisons. **No baseline recognition percentage was calculated for this pair.** An earlier review's baseline percentage must not be reused here.

Selected candidate samples show readable rounded jelly bells, separated tentacles and elongated fish with distinct tails. The baseline already contains rounded bells and readable wildlife. Changes help some compositions and place nearby animals beyond the image boundaries in others. Mid-distance or oblique fish still often look like flat diamonds or lozenges, and diffuse plankton glows can dominate faint animals. Dark square particles appear in both inspected originals; stills do not establish their source. No uniform richness gain is claimed.

Projected effect geometry appears in **100% of samples in both views and both builds**, with no sampled empty-effect interval. Underwater projected animal coverage is 99.375% before and 100% after, but animal p10 decreases **7 to 6** and median decreases 12 to 11. These are geometry candidates, not visible anatomy or light pixels. **The actual visible light-pixel gate remains pending.**

Still samples do not establish animation quality, continuous coverage, LOD popping, moving current joins, surface/shoreline quality or complete terrain clipping and occlusion behavior.

## Capture and metadata scope

Each build/view retains 320 original native PNGs, two client ticks apart through ticks 2–640. Gameplay is capped at 60 fps with VSync off; recording is nominally 10 fps. Footage capture is separate from performance measurement.

This pair uses the corrected lossless PNG capture method: filter 0 disables adaptive filter search, and requested STB compression quality 1 is clamped to effective built-in quality 5. This is an STB setting, not `java.util.zip` BEST_SPEED. The change affects PNG compression work and bytes, not captured pixels. Previous global STB settings were restored after bounded writer tasks finished. Capture wall times cannot establish renderer speed gains.

Portable names below identify unchanged original video bytes; the media themselves are not embedded in the source export:

- `ocean-preview4-before-surface.mp4` — 17,502,046 bytes; SHA-256 `555b6554620523f36f2cbdc474a73272279a7b686da04f125e30bcce7a0841c7`.
- `ocean-preview4-before-underwater.mp4` — 13,933,138 bytes; SHA-256 `23254e4a56c865e287167cf71995c2e9fd904dc88af6b6116998ac8dd3822f30`.
- `ocean-preview4-after-surface.mp4` — 17,623,389 bytes; SHA-256 `c6d44a25121557642b1e0b3d6422576b03a62c839c31ad769aaa9d7ba7953d04`.
- `ocean-preview4-after-underwater.mp4` — 15,179,163 bytes; SHA-256 `74342be40233d6eb72b0d70361e5a86b806414e5c82e0081512092bd6b909686`.

The 64 predetermined PNGs across both views/builds pass bounded chunk, CRC and metadata checks. All four MP4s have zero creation/modification timestamps. Separate local review approves their exact hashes for expected FFmpeg encoder, handler and container metadata only; scanner `review_required` statuses remain recorded. No raw metadata values were printed. All 68 input sizes and hashes were unchanged after review. This metadata approval includes no image edits, cropping or reencoding, and does not certify video pixels, motion or arbitrary encoded-payload privacy.

## Separate diagnostic and outstanding gates

A separate instrumented preview.4 diagnostic, before the fast-PNG capture-tooling fix, recorded full client-tick **p95 3.8474 ms**, above the **1 ms** full-simulation p95 target. The target was not met in that diagnostic. These are client/render-thread HEAD/RETURN wall spans with observer overhead, from an unpaired run. Runtime conditions and observation costs vary; this is neither a paired benchmark nor evidence of a causal speed gain or regression. The successful matched footage pair does not change that performance status.

Five interleaved uncapped performance runs and final 0.2.1 regression checks, actual light-pixel controls, broader visual routes, temporal review, shader and separate DH/Voxy matrices, distant occlusion and lifecycle controls, extended exploration, multiplayer and isolated full-modpack testing remain open.

Later development is documented in the [rendering work report](RENDER_OPTIMIZATION_PREVIEW.md). Snapshot/rendering, cloud sampling and shader changes are outside this frozen preview.4 evidence and are not certified by it. Stable `0.3.0` is not accepted.
