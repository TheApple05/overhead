# Falling Leaves Plus reference boundary

The requested [Falling Leaves Plus repository](https://github.com/Fuzss/falling-leaves-plus)
was checked on October 25, 2026. Its separate asset notice states:

> Copyright (c) 2024-2026 @heyitsfuzs. All Rights Reserved.

This exact notice is present in both inspected snapshots:

- [Main snapshot `84344e969d61526ff8c81dfa9124b6c298ed0d1b`](https://github.com/Fuzss/falling-leaves-plus/blob/84344e969d61526ff8c81dfa9124b6c298ed0d1b/LICENSE-ASSETS.md).
- [Minecraft 26.3 branch snapshot `bf3a6a8749ea2a9b176f08f58b511641d1835129`](https://github.com/Fuzss/falling-leaves-plus/blob/bf3a6a8749ea2a9b176f08f58b511641d1835129/LICENSE-ASSETS.md).

No permission to redistribute that art was supplied, so Overhead does not import
its textures, models, icons or other art. No Falling Leaves Plus Java source or
runtime dependency is included in this integration. The repository is a visual
reference for varied, wind-driven falling foliage.

Overhead instead uses the separately licensed [Particular leaf sprites](PARTICULAR_ASSETS.md)
already imported with their own source hashes, original PNG files, credits and
LGPL notices. Oak, birch, spruce and mangrove art is selected from the nearby
loaded leaf block, tinted using that block's existing biome color, and tumbled by
Overhead's own bounded client-side geometry and wind. These effects share the
existing falling-leaves switch and particle allocation. No block or server state
is changed.

Any later import of Falling Leaves Plus art needs permission covering the selected
assets and intended redistribution. The source repository being publicly readable
does not replace that separate asset notice.
