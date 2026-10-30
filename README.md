# Overhead

A client-only Fabric 26.3 mod for moving skies, wildlife and glowing nighttime oceans.

Overhead adds local birds, contrails, satellites, meteors, rainbows, auroras, layered clouds,
shore foam, environmental sprites and living ocean habitats. Fish and jellyfish
share world-positioned habitats with plankton, currents and surface light. Selected
licensed assets add animated ripples, leaves, fireflies, enchanted-book glyphs and
a removable built-in pack for detailed bows and accurate arrow tips.

The current baseline is **0.2.1+mc26.3**. It runs on the client, adds no gameplay
entities or world generation, and does not write world/server state or load extra
terrain. Different clients have independently simulated scenery.

This development branch prepares **0.3.0 previews** with shared ocean flow,
independent book glyphs, atmosphere ownership, lower buffer costs and an ocean
visual follow-up. See the
[preview changes and outstanding validation](docs/public/0.3-PREVIEW.md) before
using it. The stable baseline's native checks do not certify this preview.

The latest visually reviewed ocean preview is **0.3.0-preview.18+mc26.3**, with 304 passing
Java tests. One natural ocean route records visible light in 95% of surface
frames and recognizable underwater wildlife in 15/16 reviewed frames. Surface
patterns and current cutoffs are softer; the long current accent still needs
visual work. Forty-five packed-output and 108 cloud-output fixtures match their
frozen references exactly. The native simulation target remains unmet.
See the [current measurements and limits](docs/public/OCEAN_SURFACE_PREVIEW18.md)
and the [earlier rendering measurements](docs/public/OCEAN_PERFORMANCE_PREVIEW15.md).
Visual captures and performance comparisons retain their version-specific scope;
the full compatibility and stable-release gates remain open.

The [preview21 source checkpoint](docs/public/MATERIAL_ROLE_SOURCE_PREVIEW21.md)
combines measured cache work and explicit material metadata. Its rendering route
is unchanged; it is not a new shader compatibility pass.

A [constructed Photon material comparison](docs/public/SHADER_MATERIAL_DIAGNOSTIC_PREVIEW20.md)
identifies a clearer emissive route for jellyfish strands. Fish bodies and bells
remain too dark; the diagnostic does not establish natural visibility or compatibility.

The [compact-plankton candidate](docs/public/PERF_COMPACT_PLANKTON_PREVIEW22.md)
reduces simulation allocations in one matched pair, with slightly higher frame
costs. The simulation and release targets remain open.

The [Photon routing follow-up](docs/public/SHADER_PHOTON_PREVIEW25.md) completes
its runtime checks, while recognizable wildlife remains below the visual target.
The later [body-light experiment](docs/public/SHADER_PHOTON_PREVIEW26.md) makes
nearby bodies clearer but still scores 2/16 recognizable natural samples; it
remains on a separate experimental branch.

The playable **0.3.0-preview.24-sky+mc26.3** adds individual satellites and
Starlink-style trains with separate Sky switches and a 14-light limit. One natural
two-minute sky capture validates their scheduling and visible motion; normal
exploration and shader/LOD compatibility remain under test. See the
[satellite checkpoint and its limits](docs/public/SATELLITES_PREVIEW24.md).
This build includes compact plankton; the separate Photon material experiment
has not been merged into it.

Two later [fixed land/ocean checks](docs/public/SATELLITES_GROUND_PREVIEW24.md)
exit cleanly. A train is recognizable in 5/12 land stills and remains outside the
fixed ocean view; those runs do not establish consistent exploration visibility.

## Install

Use Minecraft **26.3**, Java **25+**, Fabric Loader **0.19.5+**, and a compatible
Fabric API **0.161.0+26.3 or newer**. Install the regular Overhead JAR, keeping only
one Overhead version in the instance's `mods` directory. Do not install the
`-sources.jar`. Mod Menu 21 is optional.

Open `/overhead settings`. Apply saves the draft; Cancel discards it. Balanced and
Everyday are the defaults. Natural disables modern aircraft and satellite traffic. The cosmetic
options are stored in `config/overhead.json`, outside world saves. The built-in bow
pack can be disabled or reordered through Minecraft's Resource Packs screen.

## Build and test

The checked-in wrapper pins Gradle 9.6.0 and its distribution checksum. Set
`JAVA_HOME` to a Java 25 JDK, then run:

```powershell
.\tools\build.ps1 build
```

On another platform, use `bash ./gradlew build`. The normal build uses committed
art resources and does not require Python. Python 3.10+ is needed for publication
checks and optional art/QA tooling:

```text
python tools/check_publish.py --tree
python -m unittest discover -s tools -p test_publication.py
python tools/export_public_source.py --out build/public-source-export
```

`sourceDistribution` packages only the reviewed publication manifest, and runs the
privacy check first. Specify `-PpublicationPython=python3` or set
`OVERHEAD_PYTHON` if the default `python` command is unavailable. Build products
are under `build/libs/` and `build/distributions/`.

## Status and provenance

The baseline passed 163 deterministic Java tests and isolated native
Vanilla/Sodium OpenGL checks. That is not a universal compatibility or frame-rate
guarantee. The fuller living-world art direction and broader renderer testing are
active development goals. [Validation scope](docs/public/VALIDATION.md) and
[compatibility](docs/public/COMPATIBILITY.md) distinguish tested configurations
from pending work.

Original Overhead work is MIT-licensed. Particular sprites retain
LGPL-3.0-or-later terms; Bristn's book glyphs retain CC0-1.0; AAA textures, bow/arrow
art and the attributed cloud/motion adaptations retain their respective MIT
notices. Unchanged originals, source hashes and full licenses are included.
[Asset provenance and rebuilding](docs/public/ASSETS.md) explains each boundary.
Falling Leaves Plus art is not imported because its separate asset notice reserves
all rights.

The repository intentionally excludes raw local QA media, game configurations,
worlds, logs, account data, private paths and third-party mod/shader archives.
[Publication policy](docs/public/PRIVACY.md) documents the allowlist and checks.
