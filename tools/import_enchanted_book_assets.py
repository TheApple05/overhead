"""Restore three pinned CC0 Interactive Enchanted Books glyph sources.

Python 3 standard library only. Downloaded images and license are data; no upstream
code is executed. Existing manifest hashes are checked before local replacement.
"""
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import struct
import urllib.request

ROOT = Path(__file__).resolve().parent.parent
COMMIT = "29bdb95346a9a2b78b78b2d85a95c534c4ea80a0"
REPOSITORY = "https://github.com/Bristn/minecraft-interactive-enchanted-books"
RAW = f"https://raw.githubusercontent.com/Bristn/minecraft-interactive-enchanted-books/{COMMIT}/"
UPSTREAM_DIR = "src/main/resources/assets/interactive_enchanted_books/textures/particle/"
DESTINATION = ROOT / "src/client/resources/assets/overhead/textures/enchanted_books"
MANIFEST = DESTINATION / "manifest.json"
LICENSE = ROOT / "src/main/resources/META-INF/licenses/interactive-enchanted-books.txt"
GLYPHS = (("BOOK_MENDING", "mending", 61),
          ("BOOK_FEATHER_FALLING", "feather_falling", 62),
          ("BOOK_FROST_WALKER", "frost_walker", 63))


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
    paths = [UPSTREAM_DIR + stem + ".png" for _, stem, _ in GLYPHS]
    with ThreadPoolExecutor(max_workers=4) as pool:
        pngs = list(pool.map(download, paths))
        license_bytes = download("LICENSE")
    if old and digest(license_bytes) != old["license"]["sha256"]:
        raise ValueError("Downloaded license hash differs from the committed manifest")
    entries = []
    for (material, stem, slot), source_path, data in zip(GLYPHS, paths, pngs):
        if not data.startswith(b"\x89PNG\r\n\x1a\n"):
            raise ValueError(f"Not a PNG: {source_path}")
        actual_hash = digest(data)
        if old and expected.get(source_path) != actual_hash:
            raise ValueError(f"Downloaded source hash differs from committed manifest: {source_path}")
        width, height = struct.unpack(">II", data[16:24])
        scale = min(62 // width, 62 // height)
        if scale < 1:
            raise ValueError(f"Unexpected sprite dimensions: {source_path}: {width}x{height}")
        entries.append({"material": material, "frame": 0, "slot": slot,
                        "filename": stem + ".png", "sourcePath": source_path,
                        "sourceUrl": RAW + source_path, "sha256": actual_hash,
                        "sourceSize": [width, height], "atlasTile": [slot % 16, slot // 16],
                        "integerScale": scale,
                        "tileOffset": [(64 - width * scale) // 2, (64 - height * scale) // 2]})
    DESTINATION.mkdir(parents=True, exist_ok=True)
    LICENSE.parent.mkdir(parents=True, exist_ok=True)
    for entry, data in zip(entries, pngs):
        (DESTINATION / entry["filename"]).write_bytes(data)
    LICENSE.write_bytes(license_bytes)
    manifest = {"repository": REPOSITORY, "commit": COMMIT, "author": "Bristn",
                "credits": ["Bristn"],
                "license": {"spdx": "CC0-1.0", "sourcePath": "LICENSE",
                            "sourceUrl": RAW + "LICENSE", "sha256": digest(license_bytes),
                            "packagedPath": "META-INF/licenses/interactive-enchanted-books.txt"},
                "sourceFilesModified": False,
                "atlasAdaptation": "Nearest-neighbor integer scaling, centered in transparent 64x64 tiles; no recoloring or painting.",
                "atlas": {"size": 1024, "tileSize": 64, "columns": 16,
                          "minimumTransparentPadding": 1, "originalMaterialSlots": 15},
                "files": entries}
    MANIFEST.write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")
    print(f"Imported {len(entries)} unchanged CC0 glyphs from {COMMIT}")


if __name__ == "__main__":
    main()
