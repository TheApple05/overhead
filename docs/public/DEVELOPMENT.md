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
library; `python -m unittest discover -s tools -p 'test_*.py'` runs publication and
controlled-launch regressions. Run `python tools/check_publish.py --tree` before an export.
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

`compatControlClasses` prepares a separate, mixin-free companion control mod.
`runCompatControl -PcompatControlProfile=<fresh-profile>` opens a disposable world
with Overhead absent and checks native day/night screenshots and normal world
cleanup. The process must also exit cleanly. This is a startup/world-render
positive control; it does not prove distant terrain or effect occlusion.
Optional `compatControlModsDir`, `compatControlShaderPack`, `compatControlBackend`
and `compatControlOit` properties select explicitly staged companion JARs and
expected render settings. The shader must first be copied unchanged and enabled
inside that profile by the preparation helpers. Use their selected input stage
with `runCompatControl`, replacing their suggested production QA task/properties.
DH plus Iris requires the isolated DH `OPEN_GL` setting. Production and dependent
QA outputs are excluded from this source set and rejected before launch.

`tools/run_controlled_ocean_qa.py` accepts an explicit `--reference-project`, local
Loom `--launch-spec`, `--jar`, `--expected-jar-sha256`, unique `--profile`, and
`--mode footage|allocation|timing`. Prepare the reference with `gametestClasses`;
`compileGametestJava` alone does not refresh QA resources. The driver rejects
source/runtime QA metadata or mixin mismatches, substitutes only the four
production outputs and their DLI group, and preserves the remaining Minecraft,
dependency and QA classpath. Select Java 25 with `--java` or PATH; footage also
requires an explicit `--video-encoder`. `--dry-run` prepares files without Java.

Every profile gets a new private game/evidence/launch directory under
`build/controlled-ocean`. Existing profiles, original launch specs and original
DLI files are preserved. Only Player0, token0 and the zero development UUID are
permitted; account inputs, personal game directories, external JVM agents and
Java environment option injection are rejected. Commands, environment values and
launch-spec contents are never printed. Windows Job Objects and isolated Unix
process groups own the launched Java process and encoder descendants. Timeouts,
interrupts and leftover-descendant cleanup remain failures even if a report
exists; no unrelated process is selected by name or enumeration. A valid mode
report is evidence, not automatic release
or comparative performance acceptance. Run launcher regressions with
`python -m unittest discover -s tools -p test_controlled_ocean_qa.py`.
