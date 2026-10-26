# Validation scope

The 0.2.1 baseline passed **163 Java tests**, with zero failures, errors or skips.
Its isolated native suites used Minecraft 26.3, Java 25, Fabric Loader 0.19.5,
Fabric API 0.161.0+26.3, OpenGL and 1920 x 1080 rendering. The second suite added
Sodium 0.9.2+mc26.3; no Iris, shader pack or LOD renderer was loaded.

The native checks covered sprite frame selection, water drain/obstacle
revalidation, leaf materials, firefly halos, matching held/dropped book glyphs,
settings/freeze/cleanup/reload, 14 bow/crossbow states, black/white arrow tints,
Multishot, pack disable/restoration and cloud classic/OIT visibility. A crowded
book fixture inserted 64 unrelated items and 16 mobs before three matching books.

These constructed scenes establish the listed rendering behaviors. They do not
prove natural ocean coverage, extended survival/multiplayer operation or a
performance improvement. Earlier 512-block natural ocean routes and paired GPU
measurements belong to the exact 0.2.0 revision, not this baseline. One earlier
Sodium underwater component test added approximately 0.69 ms GPU time; it remains
an investigation target rather than evidence of negligible cost.

Raw local logs, absolute paths, unreviewed screenshots, videos and test worlds are
excluded from the repository. Sanitized reports and reviewed generated-world
captures can be added after a publication review. This summary does not replace
fresh measurements for later code changes.
