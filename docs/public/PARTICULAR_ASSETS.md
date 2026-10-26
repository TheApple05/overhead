# Particular asset integration

Overhead uses selected sprites from [Particular](https://github.com/Leclowndu93150/Particular)
at pinned commit [`1956ec508e0e4829c02703d6ba3cd65a3f7549e1`](https://github.com/Leclowndu93150/Particular/tree/1956ec508e0e4829c02703d6ba3cd65a3f7549e1).
Upstream credits **Leclowndu93150, and Chai the goat for the original Particular mod**.
The repository's exact [LGPL-3.0-or-later license, including the incorporated GPL](../../src/main/resources/META-INF/licenses/particular.txt)
and a [reuse notice](../../src/main/resources/META-INF/licenses/particular-notice.txt)
are included in the mod JAR and source project. These images are not relicensed as MIT.

The integration imports **46 unchanged PNG source files**: seven ripple frames,
nine splash frames, nine splash-foam frames, a firefly sprite, six oak-leaf variants,
six birch-leaf variants, two spruce-leaf variants and six mangrove-leaf variants.
No Particular Java implementation, dependencies, mod metadata or registration
code is imported. Its texture assets work through Overhead's existing client renderer.

The [provenance manifest](../../src/client/resources/assets/overhead/textures/particular/manifest.json)
records every upstream file path, pinned raw URL, source dimensions and SHA-256 hash.
The originals live beside it and remain individually extractable from the release
JAR. No downloaded upstream code is executed by the import or atlas build tools.

## Atlas adaptation

The combined atlas is **1024 × 1024 pixels**, arranged as 16 columns of 64-pixel
tiles. The first 15 slots keep Overhead's procedural pixel values and material order.
The 46 imported frames occupy slots 15–60. Three separately credited
[Interactive Enchanted Books glyphs](ENCHANTED_BOOK_ASSETS.md) occupy slots 61–63,
and two [AAA Particles World images](AAA_PARTICLES_ASSETS.md) occupy slots 64–65.
The first 66 slots are occupied; the remaining 190 slots are transparent.

The generator scales each sprite by the largest whole-number factor fitting inside
62 × 62 pixels, using nearest-neighbor resampling, then centers it in its tile.
This preserves the original aspect ratio, pixel colors and alpha values while
leaving at least one transparent pixel on every tile border. The imported parts of
the generated atlas retain the upstream LGPL license. Runtime color tinting and
animation frame selection happen in Overhead's geometry; they do not alter the
vendored PNG files. Tile coordinates and exact scale/offset are in the manifest.

Ripple and firefly sources are 16 × 16 pixels and scale to 48 × 48. Leaf sources
are 7 × 7 pixels and scale to 56 × 56. Splash and splash-foam sources are 16 × 32
pixels and retain that size inside the square tile, preserving their taller shape.
The renderer must account for these transparent margins when choosing quad size.

## Rebuild or replace the images

Normal Java builds use the committed atlas and need no Python or network access.
To regenerate the atlas after editing its source images, install Pillow in a
Python 3 environment and run from the project root:

```powershell
python -m pip install Pillow
python tools/generate_materials.py
.\tools\build.ps1 build sourceDistribution
```

The atlas generator checks source hashes to detect accidental changes. For an
intentional image edit, update that file's manifest hash and any changed dimensions
or packing fields, preserving the upstream attribution and recording your changes.
Replace the previous Overhead JAR with the rebuilt JAR, retaining one version.

To restore the exact pinned upstream originals, use the standard-library importer:

```powershell
python tools/import_particular_assets.py
python tools/generate_materials.py
```

The importer downloads only the listed PNG files and upstream license from the
pinned raw GitHub URLs. If a manifest already exists it checks every response
against its recorded hash before replacing any local source file. It never
downloads the whole mod or runs upstream build scripts.

Users can also replace the combined atlas through a Minecraft resource pack at
`assets/overhead/textures/misc/materials.png`, using the same frame layout. Original
PNG source paths are shipped for editing and provenance; the renderer reads the
combined atlas. Image modification and repacking tools are part of the complete
source distribution.

Native screenshot and behavior validation is tracked separately from the image
inventory. The existence of imported files alone does not establish visual quality,
natural wildlife coverage, performance or compatibility with every shader renderer.
