# Interactive Enchanted Books asset integration

Overhead includes three glyph images by **Bristn** from
[minecraft-interactive-enchanted-books](https://github.com/Bristn/minecraft-interactive-enchanted-books),
using pinned commit
[`29bdb95346a9a2b78b78b2d85a95c534c4ea80a0`](https://github.com/Bristn/minecraft-interactive-enchanted-books/tree/29bdb95346a9a2b78b78b2d85a95c534c4ea80a0).
The exact upstream [CC0-1.0 dedication](../../src/main/resources/META-INF/licenses/interactive-enchanted-books.txt)
and [credit notice](../../src/main/resources/META-INF/licenses/interactive-enchanted-books-notice.txt)
ship with the mod JAR and complete source project.

The unchanged PNG sources are **mending**, **feather_falling** and **frost_walker**.
They are retained under
[`assets/overhead/textures/enchanted_books`](../../src/client/resources/assets/overhead/textures/enchanted_books/manifest.json)
alongside a manifest recording each original source path, pinned download URL,
dimensions and SHA-256 hash. Only these image files and the license are imported;
the upstream mod's Java code, block/item registrations, dependencies, interactions
and gameplay changes are not included.

The glyphs are used for Overhead's client-side enchanted-book scenery, selected
from enchantments already present on a held or nearby dropped book. The integration
does not modify book enchantments or server state. Runtime rendering and its
validation are separate from asset provenance.

## Atlas and rebuilding

The three glyphs occupy 64-pixel tiles, slots **61, 62 and 63**, in
Overhead's 1024 × 1024 atlas. The first 15 original materials and all 46
[Particular sprite frames](PARTICULAR_ASSETS.md) retain their existing slots.
Two [AAA Particles World textures](AAA_PARTICLES_ASSETS.md) use slots 64–65;
slots 66–255 remain transparent. The atlas has 16 columns of 64-pixel tiles.
The generator uses whole-number nearest-neighbor scaling and centers every glyph
in transparent padding, preserving its aspect ratio, pixel colors and alpha.
No source image is repainted or recolored.

Normal Java builds use the committed atlas. To regenerate it, use Python 3 with
Pillow installed:

```powershell
python -m pip install Pillow
python tools/generate_materials.py
.\tools\build.ps1 build sourceDistribution
```

To restore the exact pinned originals, run the standard-library importer first:

```powershell
python tools/import_enchanted_book_assets.py
python tools/generate_materials.py
```

The importer verifies downloaded content against an existing manifest before
replacing local files. The atlas generator verifies source hashes, dimensions,
transparent gutters, duplicate slots and the final 66-image-slot layout. For intentional
art edits, update the corresponding manifest hash/packing fields and retain a
record of your modifications. The original sources can be extracted directly from
the mod JAR; a Minecraft resource pack can override the combined atlas at
`assets/overhead/textures/misc/materials.png` using the same layout.
