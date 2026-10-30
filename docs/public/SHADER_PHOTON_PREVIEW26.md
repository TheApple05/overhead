# Photon preview 26: clearer nearby bodies; natural readability still fails

The isolated Photon 1.4 run completed both natural 512-block ocean routes, the separate constructed control, normal world closure and a clean process exit. Actual submission receipts confirmed the new BODY light minimum. The visual gate still failed: recognizable fish bodies or jelly structure appeared in only **2 of 16 predetermined underwater frames (12.5%; required 80%)**. The two counted frames have clearer bodies and bells, but the recognizable-frame fraction did not improve over P25 R3. This is not shader, LOD, performance or 0.3.0 release certification.

The tested archive is `0.3.0-preview.26-shader+mc26.3`, SHA-256 `dcc4c603b8492ef01a11952b7250490a51f9667a0475c9ab15e506710e9ca5be`. This P25/P21-based shader branch excludes the separate P22 compact-geometry and P24 star changes. Its [machine-readable summary](SHADER_PHOTON_PREVIEW26.json) records exact archive, dependency, harness, recipe and video hashes. It has not been integrated into the playable P24 branch.

## What changed and what was observed

Two separate constructed six-frame tests held the original admitted animal geometry fixed at 8 m and 12 m. A block-light minimum of 128 remained dark; 192 restored body/tail silhouettes and jelly bell outlines at both distances, while remaining dimmer than 240. These controls selected the lowest successful tested minimum; they did not establish natural visibility.

P26 applies `max(originalBlockLight, 192)` only to explicit `LIT_BODY` geometry when Photon 1.4 is active. Original sky light, brighter inputs and `LEGACY` geometry remain unchanged. Luminous organism cores retain their separate emissive route. Native rendering and other shader paths retain their previous behavior. Photon recognition uses its filename; it is not archive certification. The test recipe separately pins the actual Photon ZIP hash.

The run used Minecraft 26.3, Java 25, Fabric Loader 0.19.5, Fabric API 0.161.0+26.3, Iris 1.11.7+mc26.3, Sodium 0.9.2+mc26.3 and the pinned `photon_v1.4.zip`. The original 139 upstream dependencies plus production and QA archives made 141 classpath entries. No DH or Voxy configuration was tested. The owned process exited with code 0 after 151.015 seconds without forced termination.

The ledger observed ten actual completed Iris assignments, with no assignment failures. Natural surface rendering returned 2,039,016 BODY vertices through `ENTITIES_TRANSLUCENT` and 3,153,162 CORE vertices through `EMISSIVE_ENTITIES`; underwater totals were 1,564,080 and 2,456,916. These repeated CPU submission totals are not animal counts or visible-pixel measurements.

The new callback supplied its actual captured floor of 192. Completed `setUv2` calls confirmed that 1,971,996 surface BODY vertices changed from `(0, 240)` to `(192, 240)`; 67,020 brighter BODY inputs remained `(240, 240)`. Underwater, 1,505,406 changed and 58,674 brighter inputs remained unchanged. LEGACY inputs and original sky values were preserved. Callback returns, emitter returns and observed UV2 totals reconciled exactly. No failed, stale or shadow stream was counted; explicit soft-halo, native and LOD totals were zero. These observations do not claim GPU completion.

Natural checkpoints retained saved production defaults and `AUTO` ownership. Effective ownership yielded atmosphere to Photon: vanilla clouds were configured to `FANCY`, Overhead cloud replacement and depth tint were inactive, and the Iris clock advanced normally. Fog-buffer equality was not tested. The later disposable control save succeeded on its first attempt, with exact memory and freshly loaded disk settings verified and its tick observer detached; native AccessDenied retry recovery was not exercised.

## What remains unresolved

Each route recorded 160 candidate samples across 640 live client ticks and 512 blocks. Effect candidates appeared in 100% of both routes, with no empty-effect sample interval. Animal candidates appeared in 100% of surface samples and 99.375% underwater; their p10 counts were 8 and 6. These projection/bounds coverage results do not establish recognizable wildlife or actual light pixels.

All 16 original unedited 1920×1080 underwater PNGs at frames 10, 30, …, 310 were reviewed at original detail. Only frames 70 and 230 contained confidently recognizable fish bodies and jelly bell/tentacle structure. Faint, partial and clipped hints elsewhere were excluded. Most frames remain dominated by dots; frame 210 still has large hard-edged cyan foreground discs. The 80% anatomy gate therefore remains **FAIL**. P25 R3 also scored 2 of 16. The live shader clock, FPS, loaded-world timing and animal state prevent an exact pixel-difference claim between the runs.

All reviewed originals had valid PNG CRCs and only `IHDR`, `IDAT` and `IEND` chunks, without embedded text, EXIF, ICC or time metadata. Raw media remains local and unmodified. The two complete recorded videos are inventoried by hash; full video playback was not reviewed. An independent review reproduced the strict runtime and histogram checks and the same 2-of-16 visual result.

The current natural report lacks source-bound per-animal BODY size, distance, LOD, alpha and clipping measurements. The next diagnostic will passively associate those inputs with the actual camera and latest completed frame, without world queries or simulation changes. This evidence does not justify attributing the remaining failure to fog or population, raising global brightness, or integrating this candidate as a visual improvement release.

The original P23 duplicate-assignment failure and P25 R1/R2 QA failures remain preserved with their frozen inputs and raw outcomes. P25 R3 remains separately documented; no failed run has been relabeled as a pass.
