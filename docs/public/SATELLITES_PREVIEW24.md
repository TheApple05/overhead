# Satellites and trains preview24

The experimental `0.3.0-preview.24-sky+mc26.3` adds small, steady pale lights
crossing clear twilight and night skies. Individual satellites and aligned
satellite trains have independent Sky switches. Fresh defaults and Everyday
enable both; Natural disables both. Existing configuration files inherit their
aircraft and contrail preferences respectively when the new keys are absent.
Loading does not rewrite the file. Historical explicit constructors keep both off.

There is at most one train of 8–12 points and two individual satellites: **14
points including arrivals and departures**, using at most 28 GLOW quads. Trains
reserve their whole geometry budget before rendering. Passes use independent
seeded randomness, IDs and cooldowns, preserving existing birds, aircraft,
contrails, meteors and other sky events. Their lights move smoothly without
aircraft blinking or contrails, and animation freeze also freezes brightness.

Routes are fixed in world coordinates when born inside the available native
view. They remain finite client scenery rather than an astronomical sky layer.
Moving the camera never pulls distant points into range. Normal frustum,
distance, sorting and terrain-depth behavior apply. No entities, networking,
chunk requests, new assets or renderer world queries are introduced.

**When installed LOD terrain depth is unverified, all satellite geometry is
omitted.** The switches show “Depth wait” and explain the effective state while
preserving saved selections. This includes shader/LOD combinations without a
verified depth path. No DH or Voxy satellite-visibility certification is claimed.
Shader atmosphere ownership preserves these legacy-role emissive accents.

The frozen production build passes 362 Java tests and the existing 45 packed
and 108 cloud fixtures. The final dedicated native QA passes 164 packaged CPU
checks, selected-archive origin checks and 26 targeted Python checks. Its frozen
archive contains only three satellite hooks. An older reset fixture rejects the
new random field; it remains unchanged and is excluded from this natural test.
These checks do not constitute a full compatibility or release pass.

One fresh-default, clear-midnight **stationary zenith view at altitude 384** now
completes 2,400 real production ticks and exits normally, without forced
populations, preview scenes, manual ticks or scheduler/RNG resets. Startup retains
all 18 observations, including eight changing projection hashes, and waits for ten
matching observations on distinct production ticks with advancing native frames.
All 2,400 captured tick observations then retain one camera and projection
hash, bound to the latest completed native frame without a GPU-fence claim.

Natural source points occur in 2,230 of 2,400 tick samples; projected points occur
in 2,226. These are separate geometry observations. The peak is 13 lights: one
11-light train and two individual satellites. A second 10-light train appears
later. The capture produces twelve predetermined original 1920 by 1080 stills and
1,200 lossless source frames, encoded with their measured variable timestamps into
a 119.89432-second video. Both the world and owned process close normally.

All twelve original stills were viewed without edits. A subtle, regularly spaced
train is recognizable in seven, including successive views of its first pass and
a later diagonal pass. Individual satellites remain faint and star-like. Three
original video-source frames were also sampled; full encoded playback has not
been reviewed. No player, server or other private content appears in these stills.

After footage, a naturally obtained endpoint is frozen for satellite-only
OFF/ON/OFF controls. Source, other-scene, ambient-geometry, stars, camera and
projection hashes agree. The controls contain 0/11/0 projected lights. The
original PNG comparison measures **77 stable changed pixels and zero OFF drift**;
an independent read verifies all eleven point regions and their 77-pixel union.
The threshold-visible changed footprints are 2–3 pixels wide and 3–4 pixels high;
they include some halo and are not an exact bright-core measurement. Twelve-pixel
analysis regions must not be mistaken for light sizes. This stationary endpoint
measurement does not establish per-frame or normal-exploration visibility.

The runtime independently attests an OpenGL device with no Sodium, Iris, DH or
Voxy. Production's diagnostic backend still reports `OTHER` because it examines
an LWJGL library description; QA preserves that raw value and separately checks
the actual device. The production classifier has not been changed. All screenshot
and control PNG metadata/CRC checks pass. The MP4 container is valid but its
brand, handler and encoder metadata remain marked for review. Raw media stays
private; no media publication is approved by this report.

This high, sky-only station does **not** validate ground or ocean exploration,
terrain/cloud occlusion, day/twilight/weather, shaders, DH/Voxy or the complete
modpack. Recording is not a performance benchmark. Visual, performance,
compatibility and stable-release acceptance remain open. Earlier failed QA
attempts remain preserved; the second attempt is still invalid because its
projection changed during the first seven ticks.

The tested JAR is `overhead-0.3.0-preview.24-sky+mc26.3.jar`, 746,123 bytes,
SHA-256 `b2852861958af454a099d55b723bff947cfbeeb87d71c9943bd98dd20a099924`.
The [sanitized aggregate record](SATELLITES_PREVIEW24.json) pins the artifact,
minimal harness, reports, original video and independent review.

A clean Git export of source commit
`32f7588b3237628a41ed142e70ec65235e925cd6` reproduces this same production JAR
byte for byte. All 362 Java tests, 69 root Python tests and 190 nested Python
tests pass, with one expected platform skip. The 484-file source ZIP has fixed
metadata and repacks identically. The
[reproduction record](REPRODUCIBLE_SATELLITES_PREVIEW24.json) contains the
artifact hashes and aggregate checks. That source archive precedes this
reproduction note; the note and record are documentation-only additions.

The historical frozen v3 benchmark observer remains unchanged. Separately, the
current **v4** reset helper now recognizes only the verified eight-final legacy
shape or ten-final satellite shape, with the constructor's exact independent RNG
salt. The same current QA passes actual preview21 and preview24 preflights and
portable replay checks. This establishes no 0.2.1 compatibility or new native
benchmark result.

Current timing, allocation and detail diagnostics require explicit
`--scene-reset-v4` selection. Source, compiled helper family, salt, selected
production shape and mode metadata are checked before launch. The report root
records the mode; phase identity and reset/warmup/end checkpoints retain the exact
mode and variant.
Satellite pass/light counters appear at those checkpoints and every four-tick
sample: legacy reports say unavailable; modern reports measure bounded counts.
The optional getters are cached before measurement and add no world queries.

Pure optimization comparisons require matching modes, variants, harnesses and
content. Full production comparisons can preserve an eight-to-ten-field change
and the two reviewed configuration migrations without pretending older builds
had satellites. Mixed modes, unknown shapes, settings or unavailable-as-zero
counters are rejected. These source checks pass 111 affected Python tests. The
satellite CPU guard is also wired into CI without a private baseline JAR; its
separate actual-preview21 proof runs only when the optional JAR is supplied.
The no-argument CI task passed 160 CPU checks and explicitly reported
`actualLegacyProof=not_requested`. The final clean-export CI run remains a
separate check.
