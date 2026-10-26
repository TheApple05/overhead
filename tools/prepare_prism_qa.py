"""Prepare a disposable native QA run from a Prism instance without copying saves/accounts."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import zipfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("instance", type=Path, help="Prism instance folder containing mmc-pack.json")
parser.add_argument("--profile", default="prism")
parser.add_argument("--shader", default="", help="Exact shader ZIP basename, or empty for shaders off")
parser.add_argument("--backend", choices=["opengl", "vulkan"], default="opengl")
parser.add_argument("--mods-dir", type=Path, help="Optional frozen companion directory for an isolated compatibility profile")
args = parser.parse_args()
if not re.fullmatch(r"[a-z0-9-]{1,48}", args.profile):
    parser.error("Profile must contain only lowercase letters, digits and hyphens")
project = Path(__file__).resolve().parent.parent
instance = args.instance.resolve()
game = instance / "minecraft"
if not (instance / "mmc-pack.json").is_file() or not (game / "mods").is_dir():
    parser.error("Not a Prism instance with a minecraft/mods folder")
run = project / "build/run" / f"qa-{args.profile}-{args.backend}"
report = project / "build/reports/visual" / f"{args.profile}-{args.backend}"
(run / "config").mkdir(parents=True, exist_ok=True)
report.mkdir(parents=True, exist_ok=True)
shader = None
if args.shader:
    if Path(args.shader).name != args.shader or not args.shader.endswith(".zip"):
        parser.error("Shader must be a ZIP basename inside this instance's shaderpacks folder")
    shader = game / "shaderpacks" / args.shader
    if not shader.is_file():
        parser.error(f"Missing shader pack: {shader}")
    (run / "shaderpacks").mkdir(exist_ok=True)
    shutil.copy2(shader, run / "shaderpacks" / shader.name)
(run / "config/iris.properties").write_text(
    f"enableShaders={'true' if shader else 'false'}\nshaderPack={args.shader}\nallowUnknownShaders=false\n",
    encoding="utf-8",
)
mods = []
mods_dir = args.mods_dir.resolve() if args.mods_dir else game / "mods"
if not mods_dir.is_dir():
    parser.error(f"Missing companion directory: {mods_dir}")
for jar in sorted(mods_dir.glob("*.jar")):
    with zipfile.ZipFile(jar) as archive:
        metadata = json.loads(archive.read("fabric.mod.json"))
    mods.append({"file": jar.name, "id": metadata["id"], "version": metadata["version"],
                 "sha256": hashlib.sha256(jar.read_bytes()).hexdigest()})
manifest = {"sourceInstance": str(instance), "companionDirectory": str(mods_dir), "components": json.loads((instance / "mmc-pack.json").read_text())["components"],
            "mods": mods, "shaderPack": args.shader, "shaderSha256": hashlib.sha256(shader.read_bytes()).hexdigest() if shader else None,
            "nativeRuntimeOverrides": "Overhead uses the current Gradle production classes; Fabric API and Loader use the explicitly selected Gradle dependency versions. Those three IDs are excluded from qaModsDir to avoid duplicates.",
            "method": "Companion JARs read from this instance; fresh QA config/world; shader copied unchanged. No saves, accounts or server lists copied."}
(report / "instance-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
print(json.dumps({"profile": args.profile, "modsDir": str(mods_dir), "shaderPack": args.shader,
                  "runDir": str(run), "reportDir": str(report)}, indent=2))
