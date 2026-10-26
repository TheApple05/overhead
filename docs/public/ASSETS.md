# Assets and licenses

All source originals and license notices needed to rebuild the current mod are
included. Imported images are not relicensed as original Overhead MIT work.

- [Particular sprites](PARTICULAR_ASSETS.md): 46 original frames, LGPL-3.0-or-later.
- [Interactive Enchanted Books](ENCHANTED_BOOK_ASSETS.md): three Bristn glyphs, CC0-1.0.
- [AAA Particles World](AAA_PARTICLES_ASSETS.md): two images, MIT.
- [Bow and arrow art](ARROW_ASSETS.md): selected Bray's models/textures and Real Arrow Tip rendering adaptations, MIT.
- [Cloud shading](CLOUD_ASSETS.md): focused SFCR code adaptation, MIT; no cloud bitmap artwork imported.
- [Falling Leaves Plus boundary](FALLING_LEAVES_REFERENCE.md): no reserved artwork copied.

Other limited motion adaptations retain their full notices under
`src/main/resources/META-INF/licenses/`. Bird audio is originally synthesized.
The two public [arrow](../data/arrow-assets.json) and [cloud](../data/cloud-source.json)
provenance manifests record source revisions and hashes without machine paths.

Normal builds use the committed atlas. Optional atlas rebuilding requires Pillow;
the image import tools check pinned source hashes and do not execute upstream
code. Reimporting bow assets also requires optional pinned reference checkouts in
the ignored research directory, as documented by `tools/import_arrow_assets.py`.

When intentionally changing any published binary, preserve its license/attribution,
record the transformation in its asset provenance and update its reviewed hash in
`publication-manifest.json`. Do not strip upstream attribution to satisfy a scan.
