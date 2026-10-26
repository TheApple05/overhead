"""Measure native bright-cyan pixel presence throughout unedited gameplay.

Requires Pillow and NumPy for analysis only. Reads the original PNG frames and
controls, writes JSON, and never alters any image or video. This tests visible
light, not the number of individually identifiable animals.
"""
import argparse
import json
from pathlib import Path
import numpy as np
from PIL import Image


def bright_pixels(path):
    with Image.open(path) as image:
        # The terrain-selected surface view keeps its horizon above this crop.
        # Exclude sky/stars/moon from the same region in both views and controls.
        pixels = np.asarray(image.convert("RGB"), dtype=np.int16)
    water = pixels[pixels.shape[0] // 4:]
    red, green, blue = water[:, :, 0], water[:, :, 1], water[:, :, 2]
    mask = (green >= 100) & (blue >= 90) & (green * 5 > red * 6)
    return int(np.count_nonzero(mask))


def distribution(values):
    ordered = sorted(values)
    return {"minimum": ordered[0], "p10": ordered[len(ordered) // 10],
            "median": ordered[len(ordered) // 2], "maximum": ordered[-1]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report_directory", type=Path)
    args = parser.parse_args()
    root = args.report_directory.resolve()
    report = json.loads((root / "living-ocean-report.json").read_text(encoding="utf-8"))
    controls = {path.name: bright_pixels(path) for path in sorted(root.glob("current-*-off-*.png"))}
    if len(controls) != 12:
        raise RuntimeError(f"Expected all twelve native stationary off controls, found {len(controls)}")
    threshold = max(8, max(controls.values()) + 1)
    videos = []
    for video in report["nativeGameplayVideos"]:
        frames_root = Path(video["rawFrameDirectory"])
        timeline = json.loads(Path(video["timestamps"]).read_text(encoding="utf-8"))["frames"]
        samples = []
        longest_gap = gap_start = 0.0
        in_gap = False
        for frame in timeline:
            count = bright_pixels(frames_root / frame["file"])
            present = count >= threshold
            if not present and not in_gap:
                gap_start = frame["seconds"]
                in_gap = True
            if present and in_gap:
                longest_gap = max(longest_gap, frame["seconds"] - gap_start)
                in_gap = False
            samples.append({"frame": frame["index"], "clientTick": frame["clientTick"],
                            "routeDistance": frame["routeDistance"], "seconds": frame["seconds"],
                            "brightCyanPixels": count, "lightPresent": present})
        if in_gap:
            longest_gap = max(longest_gap, timeline[-1]["seconds"] - gap_start)
        videos.append({"video": Path(video["video"]).name, "frames": len(samples),
                       "lightPresentFraction": sum(s["lightPresent"] for s in samples) / len(samples),
                       "longestEmptyGapSeconds": longest_gap,
                       "brightCyanPixelDistribution": distribution([s["brightCyanPixels"] for s in samples]),
                       "samples": samples})
    result = {"method": "Every retained native PNG video frame; full-resolution RGB; water region is bottom 75 percent; green>=100, blue>=90, green*5>red*6. Required pixel count is max(8,maximum stationary off-control count+1). No image/video edits.",
              "limits": "Measures framebuffer light presence, not animal identity or exact effect counts. Stationary controls calibrate ordinary water/particle contributions at three fixed route stations; they are not synchronized moving off-control videos.",
              "offControls": controls, "requiredPixels": threshold, "videos": videos}
    target = root / "native-frame-pixel-coverage.json"
    target.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"file": str(target), "requiredPixels": threshold,
                      "videos": [{key: value for key, value in video.items() if key != "samples"} for video in videos]}, indent=2))


if __name__ == "__main__":
    main()
