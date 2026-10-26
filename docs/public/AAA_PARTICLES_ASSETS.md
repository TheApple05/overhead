# AAA Particles World asset integration

Overhead reuses two images by **ChloePrime** from
[AAA Particles World](https://github.com/ChloePrime/AAA-Particles-World), pinned to
[`dda9af0afc60f03ce9228bc1b0246d3e1eccc5d3`](https://github.com/ChloePrime/AAA-Particles-World/tree/dda9af0afc60f03ce9228bc1b0246d3e1eccc5d3).
The exact upstream [MIT license](../../src/main/resources/META-INF/licenses/aaa-particles-world.txt),
[copyright file](../../src/main/resources/META-INF/licenses/aaa-particles-world-copyright.txt)
and [reuse notice](../../src/main/resources/META-INF/licenses/aaa-particles-world-notice.txt)
are packaged in the mod and complete source distribution.

The selected images are `Particle_Soft.png` from the upstream lightning texture
directory, and `star.png` from its loot-beam texture directory. They provide a soft
halo and a small star-like glint through Overhead's existing client renderer. This
integration imports the images as art assets; it does not copy the upstream
Effekseer effects, native runtime, Java implementation, audio, shaders or gameplay.
The separate Elise/LootBeams notice in upstream `COPYRIGHT.txt` concerns audio
that is not imported here.

The originals are unchanged and individually extractable under
`assets/overhead/textures/aaa_particles/`. Their
[manifest](../../src/client/resources/assets/overhead/textures/aaa_particles/manifest.json)
records source paths, pinned raw URLs, SHA-256 hashes, dimensions and packing
parameters. `Particle_Soft.png` is 128 × 128 RGBA and the star is 256 × 256 RGBA.
Both already have genuine source alpha. No black-background-to-alpha conversion,
recoloring or painting is applied to the vendored source images.

## Atlas adaptation and rebuilding

The combined atlas is **1024 × 1024 pixels** in 16 columns of 64-pixel tiles.
The original 15 procedural materials, 46 [Particular frames](PARTICULAR_ASSETS.md)
and three [book glyphs](ENCHANTED_BOOK_ASSETS.md) retain their tile pixel values
and slot numbers; their tile coordinates are repacked for 16 columns. The new
`AAA_HALO` and `AAA_SPARK` images occupy slots **64 and 65**. Slots 66–255 are
transparent and add no runtime geometry.

These two soft source images are downsampled to **62 × 62** with Pillow's LANCZOS
filter and pasted directly into the atlas with one pixel of transparent padding.
The original RGBA alpha channel is filtered with the image; no synthetic alpha
rule is used. Direct RGBA paste avoids multiplying semi-transparent pixels twice.
The pixel-art sources from the other repositories continue to use nearest-neighbor
whole-number scaling. Runtime vertex tint and alpha are independent of the
unchanged source files.

Normal Java builds use the committed atlas. To rebuild it from source images:

```powershell
python -m pip install Pillow
python tools/generate_materials.py
.\tools\build.ps1 build sourceDistribution
```

To restore the pinned upstream originals and notices first:

```powershell
python tools/import_aaa_particle_assets.py
python tools/generate_materials.py
```

The importer uses Python's standard library and downloads only the two PNGs and
two notice files from pinned raw GitHub URLs. Existing manifest hashes are checked
before replacement. It never runs upstream code. The generator checks every
source hash and dimension, unique slots, gutters and the first 66-slot allocation.
All remaining tiles are transparent. Intentional edits require updating their
manifest hashes/packing parameters and retaining attribution. A Minecraft resource
pack can override `assets/overhead/textures/misc/materials.png` using this layout.

Texture provenance and a successful rebuild do not establish in-game appearance
or runtime performance; those are verified separately using native captures.
