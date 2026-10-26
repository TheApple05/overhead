# Frozen preview.3 ocean evidence

The combined wildlife, school-formation and water/fog follow-up has a matched native footage pair, but **fails the recognizable-wildlife gate: 12 of 16 predetermined underwater frames (75%)**, below the 80% requirement. At least 13 clear frames are needed. Frames 10, 130, 170 and 210 remain ambiguous; none was scored wholly absent. This is a historical snapshot of one frozen preview.3 build, with no overall richness-improvement or release-completion claim.

The [portable evidence JSON](OCEAN_ALL3_PREVIEW.json) records exact build, route and schema-3 QA identities, projected counts, four original video hashes, the 16 candidate recognition-frame hashes and separate stage aggregates. Raw reports, logs, configurations, timelines and local paths remain private.

## Exact comparison scope

The baseline is `0.2.1+mc26.3`, JAR SHA-256 `b0fe6ae5f523a0ebc6436921823e2e5875edc1a31199670be62a4e123d99c246`. The candidate is `0.3.0-preview.3+mc26.3` from production commit `ff9d594`, JAR SHA-256 `5a639974ba5b90faaad90c1b925878d801baba191fe374813754610f86e966fa`. All selected production classes matched their executed resources: 129 before and 151 after.

Both runs use the same frozen Minecraft/dependency/QA runtime, Java 25, Minecraft 26.3, Fabric Loader 0.19.5 and Fabric API 0.161.0+26.3, with native OpenGL at 1920x1080. Each inventory has 53 mod IDs; all 51 compared dependency identities excluding Overhead and its QA mod match. QA identity schema 3 checks normalized executed source, compiled classes and processed metadata/mixin resources. The shared source hash is `2c81f2a4918c33916c3efd293b4e955147584b6a4c602271a148bcf03cc7f5ba`; the compiled harness hash is `1f8ff4565f22d18bd7eefb0796f35ced6b446536b76f5fb5e5a3908ca2e96e0e`. Both processes exited cleanly. This pair certifies no Sodium, Iris, DH or Voxy configuration.

The default-spawning Balanced route is the same natural 512-block traversal, seed 683015, route SHA-256 `a56c0925aff87eb54d652596cb402d48520f8822a3275a84d8850136b948ba26`. Each build/view has 160 projected samples over 640 live client ticks, sampled every four ticks. This uses natural habitats rather than a forced animal showcase.

## What the samples establish

Projected effect coverage is 160/160 samples in all four routes, with no sampled empty-effect interval. Projected animal coverage is 159/160 surface and 158/160 underwater before, and 160/160 in both views after. Underwater animal p10 decreases **7→6**, with median 12→11; surface p10 decreases 9→7, with median 14 unchanged. Higher projected quad counts do not establish more readable wildlife. These counts describe candidates, not visible anatomy, actual light pixels or verified terrain occlusion.

The independent still review inspected every candidate frame at indices 10, 30, 50, …, 310 in its original unedited 1920x1080 image. A clear score requires a recognizable fish body and tail, or a jelly bell with hanging tentacle structure. Generic glowing points, tiny uncertain marks and cropped fragments do not qualify. Four matched baseline frames—30, 150, 170 and 290—were inspected for qualitative comparison; they do not establish a new baseline recognition percentage. The earlier [preview.1 pair](OCEAN_EARLY_EVIDENCE.md) used a separate review and must not supply this pair's baseline score.

Selected candidate views show readable nearby tentacles, more dispersed schools and visible kelp through glowing water, reflecting the jelly, school and fog adjustments. Rounded nearby jelly bells also occur in the baseline. Formation changes improve some samples and leave animals near the image boundaries in others. Many mid/far fish still resemble flat rhombi; distant jelly strands become faint, and diffuse plankton can dominate dim animals. Dark square particles remain distracting in both inspected builds; stills alone do not identify their source. These observations establish no uniform visual improvement.

The reviewed underwater stills show no obvious blown-out white creature cores or hard rectangular glow patch. Surface waves and shorelines are outside this review. Stills cannot certify swimming, tentacle animation, LOD popping, temporal current joins, continuous coverage or complete terrain clipping/occlusion. Full unedited-video review remains necessary.

## Original capture identities

Each route retained 320 native PNG captures, exactly two client ticks apart through ticks 2–640. The gameplay presentation cap was 60 fps; nominal recording cadence was 10 fps. The native timestamp spans are about 31.9 seconds. These are footage passes, separate from timing measurements.

Portable video asset names identify unchanged original bytes:

- `ocean-preview3-before-surface.mp4` — 17,518,783 bytes; SHA-256 `92035332347e70bb35985c0b5d6d6282b716681b97f3fba89286ad4f95d57dee`.
- `ocean-preview3-before-underwater.mp4` — 14,539,035 bytes; SHA-256 `7dfad2d5d7305d78bccfdf74b399faca8ae03e415f720a756cebca66f07048c4`.
- `ocean-preview3-after-surface.mp4` — 17,589,525 bytes; SHA-256 `15b46ea3883395916a3562b0415aa48392f962e12e445a30dc5be9cd5574f863`.
- `ocean-preview3-after-underwater.mp4` — 15,534,614 bytes; SHA-256 `f0dcdbee2587daf6d0920184cba765fa04adac6efa824c9a6c3293e3717d1aaa`.

Independent metadata review approves the exact four video hashes for expected FFmpeg encoder, handler and container metadata only; the raw scanner's `review_required` status is preserved separately. Audited predetermined PNG metadata is clean. Renaming must preserve bytes and hashes. Metadata approval does not inspect video pixels, motion or arbitrary encoded-payload privacy.

## Separate stage diagnostic and remaining work

A separate underwater allocation/stage pass on the same frozen candidate recorded 640 balanced client-tick spans, with zero unpaired returns. Full tick mean/p95 was **1.2657/2.1215 ms**, exceeding the 1 ms p95 target. The ocean core mean/p95 was 0.7039/1.0164 ms. Cloud publication mean/p95 was 1.0555/1.6727 ms across 53 publications, with mean allocation 1,369,213 bytes per publication.

These are client/render-thread HEAD/RETURN wall spans and ThreadMXBean allocation deltas. Inclusive stages overlap and cannot be summed; clock/counter overhead remains. This one diagnostic is not a five-run benchmark or proof of incremental CPU/GPU cost. The earlier [one-pair performance observations](PERFORMANCE_PRELIMINARY.md) also retain their original limits.

Later view-size LOD and cloud corner-cache changes are outside this frozen evidence; the next LOD fix was not built or captured for this report. Corrected visual review, measured population experiments, five interleaved uncapped runs, final 0.2.1 regression checks, actual light-pixel controls, separate shader/DH/Voxy occlusion and lifecycle matrices, extended exploration, multiplayer and isolated full-modpack testing remain pending. Stable `0.3.0` is not accepted.
