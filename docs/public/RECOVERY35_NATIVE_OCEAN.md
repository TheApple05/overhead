# Recovered preview 35: native ocean baseline

On 2026-11-15, the recovered integration completed a fresh generated-ocean recording using Minecraft/Fabric 26.3, Fabric Loader 0.19.5, Fabric API 0.161.0+26.3 and native OpenGL. Sodium, Iris, shaders, DH and Voxy were absent. The workstation used an RTX 4070 Laptop GPU and NVIDIA 595.97. This is a new scoped baseline, not the missing historical before/after comparison.

The selected production JAR is `0e09eaa822ce2733750e693f6c5ffb089b086f23988eee999e8859e2c6ce20f4`. All 202 production class files in that archive matched the loaded development runtime. The source checkpoint is `39c2b2df126e95b973d870764a8eff6f70b9ef36`.

## Natural routes

Seed 683015, default Balanced settings, activity 1, and a terrain-selected 512-block deep-ocean route were used for separate surface and underwater passes. No previews, population injection, terrain edits or accelerated simulation were used in these routes. Recordings are unedited native framebuffer captures at 1920 by 1080. Raw videos and frames remain local pending private bulk transfer.

- Surface: effect candidates in 100% of samples; animal candidate p10 11, minimum 6, median 16, maximum 21.
- Underwater: effect and animal candidates in 100% of samples; animal candidate p10 6, minimum 5, median 13, maximum 21.
- Both passes: longest empty-effect interval 0 seconds.
- Each complete recording lasts approximately 31.90 seconds.
- The process exited with code 0 in 144.814 seconds, without timeout, forced termination or owned-child cleanup.

These are projected candidate counts. They do not establish actual light-pixel coverage, occlusion or recognizable anatomy.

## Predetermined frame review

Original underwater frames 10, 30, 50, 70, 90, 110, 130, 150, 170, 190, 210, 230, 250, 270, 290 and 310 were reviewed without cropping or brightening. Fourteen of sixteen (87.5%) show identifiable fish bodies/fins/tails or jellyfish bells and tentacles. Frames 170 and 250 were conservatively excluded because useful nearby details were clipped and central animals were too small or faint.

Dark square flecks remain visible, particularly in frame 130. Their ownership is unproven: vanilla underwater particles remain enabled, and this run did not isolate their contribution from Overhead. Do not claim an overall visual pass or change another particle provider without an attribution control. Full-video motion/LOD-popping review remains outstanding.

## Constructed smoke test and limits

A separate constructed smoke test passed classic/OIT fixtures, roof occlusion, resource reload, settings Apply/Cancel and water-depth tint checks. Its world reported a normal close, but its first wrapper reaped a lingering descendant after Gradle returned; that wrapper is not a full clean-process-tree pass. The natural route controller subsequently allowed shutdown to settle and required no cleanup.

Two ocean launch attempts collected no coverage: one rejected a malformed Windows property argument before launching Minecraft; another stopped at the required release-identity guard because the evidence path was empty. Both attempts were preserved. The successful run retained the original guard and used correctly forwarded paths.

No native timing comparison, actual light-pixel acceptance, shader/LOD certification, multiple ocean locations, multiplayer, full-modpack or stable 0.3.0 acceptance is established here. Recording work is excluded from performance conclusions. The console also reported a server catch-up warning during capture, reinforcing that this is not a timing benchmark.
