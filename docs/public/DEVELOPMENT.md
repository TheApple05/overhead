# Development

Use a Java 25 JDK. The Gradle wrapper pins its distribution and verifies its
checksum. Production code is split into common pure logic and client rendering;
native test code belongs to the separate `gametest` source set and is excluded
from release JARs. Keep simulation/world reads on the client tick and publish
immutable rendering data.

Run `bash ./gradlew build` or `tools/build.ps1 build`. Use
`tools/build.ps1 runClient` for the isolated project development runtime. This does
not launch or alter a personal launcher instance.

Java unit tests are part of `build`. Publication checks use Python's standard
library; `python -m unittest discover -s tools -p test_publication.py` runs their
regressions. Run `python tools/check_publish.py --tree` before an export.
`tools/export_public_source.py --out build/public-source-export` requires a new
destination and never deletes an existing tree. Verify the exported project with
the same build command.

Native QA requires the Minecraft assets and optional, explicitly selected
companion JARs. Tests run in disposable project runtime directories, never the
user's saves or account files. Optional preparation scripts accept an instance
path supplied locally; do not commit that argument, generated manifests, personal
configuration or authentication data. Source imports require only the pinned
originals described in [ASSETS.md](ASSETS.md); committed images build offline once
Java dependencies are cached.

Native GPU validation is not run on GitHub's CPU-only workflow. A successful CI
build must not be described as shader, LOD, in-game or performance certification.
