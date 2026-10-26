"""Restore two pinned AAA Particles World RGBA textures and their MIT notices.

Standard library only. No native effect runtime or upstream executable code is
downloaded. Existing manifest hashes are verified before replacement.
"""
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import struct
import urllib.request

ROOT = Path(__file__).resolve().parent.parent
COMMIT = "dda9af0afc60f03ce9228bc1b0246d3e1eccc5d3"
REPOSITORY = "https://github.com/ChloePrime/AAA-Particles-World"
RAW = f"https://raw.githubusercontent.com/ChloePrime/AAA-Particles-World/{COMMIT}/"
DESTINATION = ROOT / "src/client/resources/assets/overhead/textures/aaa_particles"
MANIFEST = DESTINATION / "manifest.json"
LICENSE_DIR = ROOT / "src/main/resources/META-INF/licenses"
TEXTURES = (
    ("AAA_HALO", "particle_soft.png", 64,
     "common/src/main/resources/assets/aaa_particles_world/effeks/lightning/Texture/Particle_Soft.png"),
    ("AAA_SPARK", "star.png", 65,
     "common/src/main/resources/assets/aaa_particles_world/effeks/loot_beam/loot_beam/star.png"))


def digest(data):
    return hashlib.sha256(data).hexdigest()


def download(path):
    request = urllib.request.Request(RAW + path, headers={"User-Agent": "Overhead-asset-import/1.0"})
    with urllib.request.urlopen(request, timeout=45) as response:
        return response.read()


def main():
    old = json.loads(MANIFEST.read_text("utf-8")) if MANIFEST.exists() else None
    if old and old["commit"] != COMMIT:
        raise ValueError("Committed manifest does not match this importer's pinned revision")
    expected = {entry["sourcePath"]: entry["sha256"] for entry in old["files"]} if old else {}
    paths = [entry[3] for entry in TEXTURES] + ["LICENSE", "COPYRIGHT.txt"]
    with ThreadPoolExecutor(max_workers=4) as pool:
        responses = list(pool.map(download, paths))
    for key, data in zip(("license", "copyrightNotice"), responses[-2:]):
        if old and digest(data) != old[key]["sha256"]:
            raise ValueError(f"Downloaded {key} differs from the committed manifest")
    entries = []
    for (material, filename, slot, source_path), data in zip(TEXTURES, responses[:2]):
        if not data.startswith(b"\x89PNG\r\n\x1a\n"):
            raise ValueError(f"Not a PNG: {source_path}")
        actual_hash = digest(data)
        if old and expected.get(source_path) != actual_hash:
            raise ValueError(f"Downloaded source hash differs from committed manifest: {source_path}")
        width, height = struct.unpack(">II", data[16:24])
        ratio = min(62 / width, 62 / height)
        target = [max(1, round(width * ratio)), max(1, round(height * ratio))]
        entries.append({"material": material, "frame": 0, "slot": slot,
                        "filename": filename, "sourcePath": source_path,
                        "sourceUrl": RAW + source_path, "sha256": actual_hash,
                        "sourceSize": [width, height], "atlasTile": [slot % 16, slot // 16],
                        "resampling": "LANCZOS", "targetSize": target,
                        "alphaMode": "preserve-source-alpha",
                        "tileOffset": [(64 - target[0]) // 2, (64 - target[1]) // 2]})
    DESTINATION.mkdir(parents=True, exist_ok=True)
    LICENSE_DIR.mkdir(parents=True, exist_ok=True)
    for entry, data in zip(entries, responses[:2]):
        (DESTINATION / entry["filename"]).write_bytes(data)
    notices = []
    for source, filename, data in zip(paths[-2:],
                                     ("aaa-particles-world.txt", "aaa-particles-world-copyright.txt"),
                                     responses[-2:]):
        (LICENSE_DIR / filename).write_bytes(data)
        notices.append({"sourcePath": source, "sourceUrl": RAW + source,
                        "sha256": digest(data), "packagedPath": "META-INF/licenses/" + filename})
    manifest = {"repository": REPOSITORY, "commit": COMMIT, "author": "ChloePrime",
                "copyright": "Copyright (c) 2024-present ChloePrime",
                "license": {"spdx": "MIT", **notices[0]}, "copyrightNotice": notices[1],
                "sourceFilesModified": False,
                "atlasAdaptation": "LANCZOS downsampling to fit 62x62, centered in transparent 64x64 tiles. Original RGBA colors and alpha are used; no black-background alpha conversion, recoloring, or painting.",
                "atlas": {"size": 1024, "tileSize": 64, "columns": 16,
                          "minimumTransparentPadding": 1, "originalMaterialSlots": 15},
                "files": entries}
    MANIFEST.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Imported {len(entries)} unchanged MIT textures and original notices from {COMMIT}")


if __name__ == "__main__":
    main()
