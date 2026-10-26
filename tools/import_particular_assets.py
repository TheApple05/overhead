"""Restore Overhead's explicitly selected, pinned Particular sprite sources.

Python 3 standard library only. No upstream code is executed. A subsequent run
checks downloads against the committed manifest before replacing local originals.
The normal atlas build uses committed files and does not need the network.
"""
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import struct
import urllib.request

ROOT = Path(__file__).resolve().parent.parent
COMMIT = "1956ec508e0e4829c02703d6ba3cd65a3f7549e1"
REPOSITORY = "https://github.com/Leclowndu93150/Particular"
RAW = f"https://raw.githubusercontent.com/Leclowndu93150/Particular/{COMMIT}/"
UPSTREAM_DIR = "versions/26.3/common/src/main/resources/assets/particular/textures/particle/"
DESTINATION = ROOT / "src/client/resources/assets/overhead/textures/particular"
MANIFEST = DESTINATION / "manifest.json"
LICENSE = ROOT / "src/main/resources/META-INF/licenses/particular.txt"
GROUPS = (("WATER_RIPPLE", "water_ripple", 7),
          ("WATER_SPLASH", "water_splash", 9),
          ("SPLASH_FOAM", "water_splash_foam", 9),
          ("FIREFLY", "firefly", 1),
          ("OAK_LEAF", "oak_leaf", 6),
          ("BIRCH_LEAF", "birch_leaf", 6),
          ("SPRUCE_LEAF", "spruce_leaf", 2),
          ("MANGROVE_LEAF", "mangrove_leaf", 6))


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
    wanted = []
    slot = 15
    for material, stem, count in GROUPS:
        for frame in range(count):
            filename = f"{stem}.png" if stem == "firefly" else f"{stem}_{frame + 1}.png"
            wanted.append((material, frame, slot, filename))
            slot += 1
    paths = [UPSTREAM_DIR + filename for _, _, _, filename in wanted]
    with ThreadPoolExecutor(max_workers=8) as pool:
        pngs = list(pool.map(download, paths))
        license_bytes = download("LICENSE.txt")
    if old and digest(license_bytes) != old["license"]["sha256"]:
        raise ValueError("Downloaded license hash differs from the committed manifest")
    entries = []
    for (material, frame, slot, filename), source_path, data in zip(wanted, paths, pngs):
        if not data.startswith(b"\x89PNG\r\n\x1a\n"):
            raise ValueError(f"Not a PNG: {source_path}")
        actual_hash = digest(data)
        if old and expected.get(source_path) != actual_hash:
            raise ValueError(f"Downloaded source hash differs from committed manifest: {source_path}")
        width, height = struct.unpack(">II", data[16:24])
        scale = min(62 // width, 62 // height)
        if scale < 1:
            raise ValueError(f"Unexpected sprite dimensions: {source_path}: {width}x{height}")
        entries.append({"material": material, "frame": frame, "slot": slot,
                        "filename": filename, "sourcePath": source_path,
                        "sourceUrl": RAW + source_path, "sha256": actual_hash,
                        "sourceSize": [width, height],
                        "atlasTile": [slot % 16, slot // 16],
                        "integerScale": scale,
                        "tileOffset": [(64 - width * scale) // 2, (64 - height * scale) // 2]})
    # Validate every response first, so a failed download cannot leave a partial refresh.
    DESTINATION.mkdir(parents=True, exist_ok=True)
    LICENSE.parent.mkdir(parents=True, exist_ok=True)
    for (_, _, _, filename), data in zip(wanted, pngs):
        (DESTINATION / filename).write_bytes(data)
    LICENSE.write_bytes(license_bytes)
    manifest = {"repository": REPOSITORY, "commit": COMMIT,
                "copyright": "Copyright (c) 2025 Leclowndu93150",
                "credits": ["Leclowndu93150", "Chai the goat (original Particular mod)"],
                "license": {"spdx": "LGPL-3.0-or-later", "sourcePath": "LICENSE.txt",
                            "sourceUrl": RAW + "LICENSE.txt", "sha256": digest(license_bytes),
                            "packagedPath": "META-INF/licenses/particular.txt"},
                "sourceFilesModified": False,
                "atlasAdaptation": "Nearest-neighbor integer scaling, centered in transparent 64x64 tiles; no recoloring or painting. The imported portions retain LGPL-3.0-or-later.",
                "atlas": {"size": 1024, "tileSize": 64, "columns": 16,
                          "minimumTransparentPadding": 1, "originalMaterialSlots": 15},
                "files": entries}
    MANIFEST.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Imported {len(entries)} unchanged sprites from {COMMIT}; {len(entries) + 15} atlas slots")


if __name__ == "__main__":
    main()
