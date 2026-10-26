"""Stage one LOD provider for isolated native QA; never read saves/accounts or launch Gradle."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import uuid
import zipfile


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def json_text(value):
    return json.dumps(value, indent=2, ensure_ascii=False, sort_keys=True) + "\n"


def inside(path, root):
    resolved = path.resolve()
    if not resolved.is_relative_to(root.resolve()):
        raise ValueError(f"Output escapes the isolated build directory: {path}")
    return resolved


def component_version(components, uid):
    matches = [item for item in components if item.get("uid") == uid]
    if len(matches) != 1 or not isinstance(matches[0].get("version"), str) or not matches[0]["version"]:
        raise ValueError(f"Expected exactly one versioned {uid} component in mmc-pack.json")
    return matches[0]["version"]


def read_mods(directory):
    by_id = {}
    ignored = []
    for path in sorted(directory.glob("*.jar"), key=lambda item: item.name.lower()):
        try:
            with zipfile.ZipFile(path) as archive:
                try:
                    metadata = json.loads(archive.read("fabric.mod.json"))
                except KeyError:
                    ignored.append({"file": path.name, "reason": "no top-level fabric.mod.json"})
                    continue
        except (OSError, zipfile.BadZipFile, ValueError) as error:
            raise ValueError(f"Cannot inspect enabled JAR {path.name}: {error}") from error
        if not isinstance(metadata, dict) or not isinstance(metadata.get("id"), str) or not isinstance(metadata.get("version"), str):
            raise ValueError(f"Invalid Fabric id/version metadata in {path.name}")
        by_id.setdefault(metadata["id"], []).append((path, metadata))
    return by_id, ignored


def select_mod(by_id, mod_id, required):
    matches = by_id.get(mod_id, [])
    if len(matches) > 1 or required and len(matches) != 1:
        files = ", ".join(path.name for path, _ in matches) or "none"
        obligation = "exactly one" if required else "at most one"
        raise ValueError(f"Expected {obligation} enabled {mod_id} JAR; found {len(matches)} ({files})")
    return matches[0] if matches else None


def stage_inputs(root, identity, selected):
    """Content-addressed copies are reused only when every byte and expected file matches."""
    root.mkdir(parents=True, exist_ok=True)
    root = root.resolve()
    fingerprint = hashlib.sha256(json_text(identity).encode("utf-8")).hexdigest()
    destination = inside(root / f"lod-{identity['provider']}-{fingerprint[:20]}", root)
    expected_names = {item["file"] for item in identity["mods"]}

    def verify():
        if not destination.is_dir():
            raise ValueError(f"Staged input path is not a directory: {destination}")
        manifest = destination / "input-manifest.json"
        if not manifest.is_file() or json.loads(manifest.read_text(encoding="utf-8")) != identity:
            raise ValueError(f"Existing content-addressed stage has a mismatched manifest: {destination}")
        mods = inside(destination / "mods", destination)
        if not mods.is_dir() or {path.name for path in mods.iterdir()} != expected_names:
            raise ValueError(f"Existing stage contains missing or unexpected mod files: {mods}")
        for item in identity["mods"]:
            path = inside(mods / item["file"], mods)
            if not path.is_file() or sha256(path) != item["sha256"]:
                raise ValueError(f"Staged JAR checksum mismatch: {path}")

    if destination.exists():
        verify()
        return destination, fingerprint

    # Path.mkdir inherits the build directory's Windows ACL. Python 3.13+'s
    # tempfile.mkdtemp uses mode 0700, which can exclude a restricted process token.
    temporary = inside(root / (".staging-lod-" + uuid.uuid4().hex), root)
    temporary.mkdir()
    try:
        (temporary / "mods").mkdir()
        for (source, _), item in zip(selected, identity["mods"], strict=True):
            target = temporary / "mods" / item["file"]
            shutil.copyfile(source, target)
            if sha256(target) != item["sha256"]:
                raise ValueError(f"Source changed while copying {source.name}; run preparation again")
        (temporary / "input-manifest.json").write_text(json_text(identity), encoding="utf-8")
        # Rename publishes the complete stage. No old content is deleted or merged into it.
        temporary.rename(destination)
    finally:
        # Only this process's freshly allocated directory may be removed. Check the resolved
        # absolute parent before recursive cleanup, including on Windows.
        if temporary.exists():
            resolved = temporary.resolve()
            if resolved.parent != root or not resolved.name.startswith(".staging-lod-"):
                raise ValueError(f"Refusing cleanup outside the staging root: {resolved}")
            shutil.rmtree(resolved)
    verify()
    return destination, fingerprint


def powershell_quote(value):
    return "'" + str(value).replace("'", "''") + "'"


def prepare(args):
    if not re.fullmatch(r"[a-z0-9-]{1,48}", args.profile):
        raise ValueError("Profile must contain 1–48 lowercase letters, digits or hyphens")
    if args.provider == "voxy" and args.backend != "opengl":
        raise ValueError("Voxy QA requires the OpenGL backend")
    if args.shader and args.backend != "opengl":
        raise ValueError("Iris shader QA requires OpenGL; use DH without --shader for the native Vulkan path")
    if args.shader and (Path(args.shader).name != args.shader or "/" in args.shader or "\\" in args.shader
                        or not args.shader.endswith(".zip")):
        raise ValueError("Shader must be an exact ZIP basename inside the instance's shaderpacks folder")

    project = Path(__file__).resolve().parent.parent
    build = (project / "build").resolve()
    instance = args.instance.resolve()
    pack = instance / "mmc-pack.json"
    game = instance / "minecraft"
    if not pack.is_file() or not (game / "mods").is_dir():
        raise ValueError("Expected a Prism instance with mmc-pack.json and minecraft/mods")
    components = json.loads(pack.read_text(encoding="utf-8"))["components"]
    loader = component_version(components, "net.fabricmc.fabric-loader")
    minecraft = component_version(components, "net.minecraft")
    if minecraft != "26.3":
        raise ValueError(f"This Overhead QA project targets Minecraft 26.3, not {minecraft}")

    shader = game / "shaderpacks" / args.shader if args.shader else None
    if shader is not None and not shader.is_file():
        raise ValueError(f"Missing requested shader ZIP: {shader}")
    by_id, ignored = read_mods(game / "mods")
    provider_id = "voxy" if args.provider == "voxy" else "distanthorizons"
    selected = [select_mod(by_id, provider_id, True)]
    # DH's native renderer can run without Sodium; Iris shader runs still need it.
    sodium = select_mod(by_id, "sodium", args.provider == "voxy" or shader is not None)
    if sodium is not None:
        selected.append(sodium)
        extra = select_mod(by_id, "sodium-extra", False)
        if extra is not None:
            selected.append(extra)
    if shader is not None:
        selected.append(select_mod(by_id, "iris", True))
    selected.sort(key=lambda item: item[1]["id"])
    mods = [{"file": path.name, "id": metadata["id"], "version": metadata["version"], "sha256": sha256(path)}
            for path, metadata in selected]
    engine = ("OPEN_GL" if shader else "BLAZE_3D") if args.provider == "dh" else None
    identity = {"schemaVersion": 1, "provider": args.provider, "backend": args.backend,
                "minecraftVersion": minecraft, "loaderVersion": loader,
                "shader": {"file": shader.name, "sha256": sha256(shader)} if shader else None,
                "distantHorizonsEngine": engine, "mods": mods}
    stage, fingerprint = stage_inputs(build / "qa-inputs", identity, selected)
    mods_dir = stage / "mods"
    run = inside(build / "run" / f"qa-{args.profile}-{args.backend}", build)
    reports = inside(build / "reports/visual" / f"{args.profile}-{args.backend}", build)
    if (run / "mods").is_dir() and any((run / "mods").glob("*.jar")):
        raise ValueError(f"Isolated run has extra loose mod JARs; choose a fresh profile: {run / 'mods'}")

    command = [sys.executable, str(project / "tools/prepare_prism_qa.py"), str(instance),
               "--profile", args.profile, "--backend", args.backend, "--mods-dir", str(mods_dir)]
    if shader is not None:
        command.extend(["--shader", args.shader])
    completed = subprocess.run(command, cwd=project, text=True, capture_output=True, check=False)
    if completed.returncode:
        raise ValueError("Prism QA preparation failed:\n" + (completed.stderr.strip() or completed.stdout.strip()))
    helper_result = json.loads(completed.stdout)
    if Path(helper_result["runDir"]).resolve() != run or Path(helper_result["reportDir"]).resolve() != reports:
        raise ValueError("Prism helper returned unexpected isolated output paths")
    if shader is not None and sha256(run / "shaderpacks" / shader.name) != identity["shader"]["sha256"]:
        raise ValueError("Shader changed while staging; run preparation again")

    dh_config = None
    if args.provider == "dh":
        dh_config = inside(run / "config/DistantHorizons.toml", build)
        # Config keys verified against DH 3.3.4 for 26.3. No user/global config is read.
        dh_config.write_text(
            '# Generated only for this disposable Overhead QA profile.\n_version = 5\n\n'
            '[common.worldGenerator]\ngeneratorPlan = "DISABLED"\n\n'
            '[client.advanced.graphics.experimental]\n'
            f'renderingEngine = "{engine}"\n', encoding="utf-8")

    gradle_args = ["runClientGameTest", f"-PqaProfile={args.profile}", f"-Ploader_version={loader}",
                   f"-PqaModsDir={mods_dir}", f"-PqaBackend={args.backend.upper()}",
                   "-PqaLod=true", "-PqaInteractionsOnly=true", "-PqaSoakTicks=0", "-PqaHeap=8G"]
    if shader is not None:
        gradle_args.append(f"-PqaShaderPack={args.shader}")
    gradle_command = "& " + powershell_quote(project / "tools/build.ps1") + " " + " ".join(map(powershell_quote, gradle_args))
    chosen_ids = {item["id"] for item in mods}
    excluded = ignored + [{"file": path.name, "id": mod_id, "reason": "not selected for this isolated provider/shader combination"}
                          for mod_id, entries in by_id.items() if mod_id not in chosen_ids for path, _ in entries]
    manifest = {**identity, "sourceInstance": str(instance), "profile": args.profile,
                "inputFingerprintSha256": fingerprint, "stageDirectory": str(stage), "modsDirectory": str(mods_dir),
                "runDirectory": str(run), "reportDirectory": str(reports), "excludedMods": excluded,
                "irisIncluded": "iris" in chosen_ids,
                "irisPolicy": "present only for requested shader" if shader else "absent; no Iris JAR selected or staged",
                "blaze3dIrisAbsent": "iris" not in chosen_ids if engine == "BLAZE_3D" else None,
                "distantHorizonsGeneratorPlan": "DISABLED" if engine else None,
                "distantHorizonsConfig": str(dh_config) if dh_config else None,
                "distantHorizonsConfigSha256": sha256(dh_config) if dh_config else None,
                "gameHeap": "8G", "gradleArguments": gradle_args, "gradlePowerShellCommand": gradle_command,
                "method": "Only enabled Fabric JAR metadata, selected JAR bytes, mmc-pack.json and an explicitly named shader ZIP are read from the instance. No accounts, saves, server lists or global configs are read or modified. Overhead/API/Loader are supplied by the Gradle project. Preparation does not launch Gradle or Minecraft."}
    manifest_path = reports / "lod-input-manifest.json"
    manifest_path.write_text(json_text(manifest), encoding="utf-8")
    print(json_text({"provider": args.provider, "selectedMods": [{"id": item["id"], "version": item["version"]} for item in mods],
                     "modsDirectory": str(mods_dir), "distantHorizonsEngine": engine, "irisIncluded": "iris" in chosen_ids,
                     "manifest": str(manifest_path)}), end="")
    print("\nPowerShell command (not executed):\n" + gradle_command)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("instance", type=Path, help="Prism instance containing mmc-pack.json and minecraft/mods")
    parser.add_argument("--provider", required=True, choices=["voxy", "dh"])
    parser.add_argument("--profile", required=True, help="1–48 lowercase letters, digits or hyphens")
    parser.add_argument("--shader", default="", help="Exact optional shader ZIP basename; Iris is excluded when omitted")
    parser.add_argument("--backend", choices=["opengl", "vulkan"], default="opengl")
    args = parser.parse_args()
    try:
        prepare(args)
    except (OSError, ValueError, KeyError, TypeError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
