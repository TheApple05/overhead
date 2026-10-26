# Early ocean evidence: 0.2.1 and 0.3.0-preview.1

Both builds pass the narrow recognizable-wildlife presence check on the matched natural ocean route: **14 of 16 predetermined underwater frames (87.5%)** in each build. Frames 10 and 250 remain ambiguous in both. Overall ocean richness improvement is **not established**, and the complete visual/performance release gates remain unfinished.

The [machine-readable evidence](OCEAN_EARLY_EVIDENCE.json) contains the exact JAR, route, dependency-origin, harness, video and 64 predetermined PNG hashes. It includes only whitelisted portable fields. Raw local reports, timings, logs, frame timelines and media directories remain private.

The before JAR is `0.2.1+mc26.3`, SHA-256 `b0fe6ae5f523a0ebc6436921823e2e5875edc1a31199670be62a4e123d99c246`. The after JAR is `0.3.0-preview.1+mc26.3`, SHA-256 `6581ec3972acc4fc4a04e51a8033871224989869d2d801a32bcb496fa9fffd7d`. Every selected release production class matched its running classpath bytes: 129 before and 148 after.

Both processes used the same generated 512-block route (seed 683015), Java executable, Minecraft payloads and QA harness. Each inventory contains 53 entries; the 51 dependency origins excluding Overhead and the QA module have identical raw hashes. The exact inventory and origin hashes are in the JSON. The normalized executed QA source hash is `09bae2958e3e23e2d344fb9a65af15a763ed73420d5c5ffaa7536ae4c44d69df`; the compiled harness class hash is `1a353ae703b3d7fd3b12d86d5f59a4c22d6eb6742e12a3ccc9fe8a8be7283c88`. The harness scope covers the early ocean entry point, route, recording, timing/window diagnostics, Voxy startup probe and registered QA mixins; unrelated component fixtures and the QA metadata version are excluded. Class hashes describe original resources before mixin transformation.

The runtime used Eclipse Temurin 25.0.3+9-LTS, an NVIDIA GeForce RTX 4070 Laptop GPU with NVIDIA 595.97, and native OpenGL at 1920x1080. Both processes exited cleanly. This evidence does not certify Sodium, DH, Voxy or any shader pack.

Each surface and underwater route retained 320 lossless native PNG captures, indices 0 through 319, exactly two live client ticks apart. The gameplay presentation cap was 60 fps; nominal recording cadence was 10 fps. Native timestamp spans are 31.9009597 s / 31.8999489 s before and 31.9050745 s / 31.9013701 s after (surface/underwater). Each original MP4 is 32.04 s with 321 samples independently counted in `stsz` and `stts`. The concat input explicitly repeats final frame 319 to honor its duration; that extra encoded sample is not another native capture. Encoded variable frame timing includes concat time-base quantization.

The unmodified release video assets are:

- `ocean-preview1-before-surface.mp4` — 17,506,839 bytes; SHA-256 `4192c5bf3e2d0df2f3418b0ef813ae1be0cdbe77ab2ceefe0582777c85fb31a8`.
- `ocean-preview1-before-underwater.mp4` — 14,026,973 bytes; SHA-256 `80d2d436ae0a369a109f7c1ab74e664b4af9929609a430df3fd1754c784b8761`.
- `ocean-preview1-after-surface.mp4` — 17,595,297 bytes; SHA-256 `44bb4eff91009c191fcf1514b0b713447b46b2341939ddb41f8ffb317dbd4f72`.
- `ocean-preview1-after-underwater.mp4` — 14,369,676 bytes; SHA-256 `6d7fad779e3df967cdc0f0f6938e3b8de076cb5b00654d7263310de0630daf0a`.

Both builds had projected effects in 100% of surface and underwater samples, with no empty-effect interval. Underwater projected animal coverage was 98.75% before and 100% after; underwater animal p10 was 7 in both. Surface animal coverage was 100% with p10=9 in both. These are projected candidates, separate from actual visible light pixels and recognizable bodies; their small differences establish no overall richness gain.

Flat fish bodies, repeated ranks of fish, glow dominating body/tentacle detail and dark navy squares remain visible. Further visual work is required even though the narrow 14/16 presence threshold passes.

This footage pair is **not a timing benchmark**. Earlier timing diagnostics used different Minecraft payload bytes and failed recording, so they are not a valid comparable benchmark or visual pair. Five interleaved uncapped runs after warmup, the extraction/allocation and CPU/GPU targets, the Sodium underwater outlier investigation, full compatibility/lifecycle matrix, actual light-pixel and ridge-occlusion controls, extended exploration, multiplayer and isolated full-modpack testing remain pending. No 0.3.0 completion or performance improvement is claimed.

All 1,280 new-pair PNG sources contain only `IHDR`, `IDAT` and `IEND`; no text or EXIF metadata was found. MP4 metadata contains ordinary container/encoder fields, zero movie/track timestamps and no personal/path tags. Original encoded video bytes remain unchanged; asset renaming preserves the listed hashes.
