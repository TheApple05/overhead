"""Retain unmodified native ocean evidence and audit the built client-only JAR.

Run after the two native suites: --vanilla <report directory> --sodium <report
directory> --jar <release jar>. All paths must resolve inside this checkout.
Raw PNG video sequences stay in build/; their timestamp ledgers are retained.
"""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parent.parent


def local(value):
    path = (ROOT / value).resolve()
    if not path.is_relative_to(ROOT):
        raise ValueError(f"Evidence must be inside this checkout: {path}")
    return path


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def save(path, value):
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def retain(source, destination):
    source = local(source)
    destination.parent.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(source, destination)
    expected = digest(source)
    if digest(destination) != expected:
        raise RuntimeError(f"Retained evidence changed: {source}")
    return {"file": str(destination.relative_to(ROOT)).replace("\\", "/"),
            "bytes": destination.stat().st_size, "sha256": expected}


def suite(source, destination):
    report = json.loads((source / "living-ocean-report.json").read_text(encoding="utf-8"))
    if report["status"] != "measured_coverage_passed_visual_and_video_review_required":
        raise RuntimeError(f"Natural coverage failed: {source}: {report['status']}")
    if not report.get("performanceBoundaryChecksPassed"):
        raise RuntimeError(f"Window state invalidates the paired performance test: {source}")
    pixels = json.loads((source / "native-frame-pixel-coverage.json").read_text(encoding="utf-8"))
    if len(pixels["videos"]) != 2 or any(v["lightPresentFraction"] < .9 for v in pixels["videos"]):
        raise RuntimeError(f"Native video light coverage is below target: {source}")
    retained = [retain(source / name, destination / name)
                for name in ("living-ocean-report.json", "report.json", "native-frame-pixel-coverage.json")]
    # Keep all raw controls, not just the best-looking image.
    for image in sorted(source.glob("*.png")):
        retained.append(retain(image, destination / image.name))
    videos = report.get("nativeGameplayVideos", [])
    if len(videos) != 2:
        raise RuntimeError(f"Both uninterrupted gameplay videos are required: {source}")
    for video in videos:
        path = local(video["video"])
        timeline_path = local(video["timestamps"])
        timeline = json.loads(timeline_path.read_text(encoding="utf-8"))["frames"]
        if len(timeline) < 2 or any(b["clientTick"] - a["clientTick"] != 2
                                    or b["seconds"] <= a["seconds"]
                                    for a, b in zip(timeline, timeline[1:])):
            raise RuntimeError(f"Gameplay frame sequence is discontinuous: {timeline_path}")
        retained.append(retain(path, destination / path.name))
        retained.append(retain(timeline_path, destination / (path.stem + "-timestamps.json")))
    comparisons = []
    for view in ("surface", "underwater"):
        before = next(p for p in report["phases"] if p["implementation"] == "baseline" and p["view"] == view)
        after = next(p for p in report["phases"] if p["implementation"] == "current" and p["view"] == view)
        comparisons.append({"view": view,
            "beforeAnimalCoverage": before["animalCoverageFraction"],
            "afterAnimalCoverage": after["animalCoverageFraction"],
            "afterProjectedAnimals": after["projectedAnimalDistribution"],
            "beforeSimulationCpu": before["simulationCpu"], "afterSimulationCpu": after["simulationCpu"],
            "beforeNativeWorldTiming": before["nativeWorldTiming"], "afterNativeWorldTiming": after["nativeWorldTiming"],
            "beforePerformanceValid": before["performanceValid"], "afterPerformanceValid": after["performanceValid"]})
    manifest = {"sourceReportDirectory": str(source.relative_to(ROOT)), "retained": retained,
                "scope": "Unmodified natural-route screenshots and complete native gameplay videos. Projected animals are viewport candidates; stationary controls and visual review establish pixel contribution. Timings isolate old/current ocean components on the current common renderer, not two complete release renderers."}
    save(destination / "retained-files.json", manifest)
    return {"status": report["status"], "route": report["route"],
            "coverageAcceptance": report["coverageAcceptance"], "comparisons": comparisons,
            "productionIntegration": report["productionIntegration"], "videos": videos,
            "nativeFramePixelCoverage": pixels}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--vanilla", required=True)
    parser.add_argument("--sodium", required=True)
    parser.add_argument("--jar", required=True)
    args = parser.parse_args()
    destination = ROOT / "docs/data/living-ocean"
    destination.mkdir(parents=True, exist_ok=True)
    summary = {"vanilla": suite(local(args.vanilla), destination / "vanilla-opengl"),
               "sodium": suite(local(args.sodium), destination / "sodium-opengl")}
    original = json.loads((local(args.vanilla) / "living-ocean-report.json").read_text(encoding="utf-8"))
    baseline = local(original["baselineJar"])
    if digest(baseline) != original["baselineSha256"]:
        raise RuntimeError("The preserved baseline JAR changed after measurement")
    summary["baseline"] = retain(baseline, destination / "baseline/overhead-before-living-ocean.jar")
    safety = local(args.sodium) / "water-safety/bioluminescence-report.json"
    safety_data = json.loads(safety.read_text(encoding="utf-8"))
    if safety_data["status"] != "passed":
        raise RuntimeError("Native source-water safety suite failed")
    retain(safety, destination / "sodium-opengl/water-safety-report.json")
    summary["nativeWaterSafety"] = safety_data
    tests = [ET.parse(path).getroot() for path in (ROOT / "build/test-results/test").glob("TEST-*.xml")]
    summary["unitTests"] = {key: sum(int(test.get(key, 0)) for test in tests)
                            for key in ("tests", "failures", "errors", "skipped")}
    if not tests or summary["unitTests"]["failures"] or summary["unitTests"]["errors"]:
        raise RuntimeError("Unit suite is missing or failed")
    jar = local(args.jar)
    with zipfile.ZipFile(jar) as archive:
        metadata = json.loads(archive.read("fabric.mod.json"))
        forbidden = [name for name in archive.namelist() if "/qa/" in name or "overhead.qa" in name
                     or "ProfileFramerate" in name or "NativeGameplayRecorder" in name]
        if metadata["environment"] != "client" or forbidden:
            raise RuntimeError(f"Release JAR includes non-client metadata or QA code: {forbidden}")
        for required in ("dev/overhead/environment/BioluminescentSwarm.class",
                         "dev/overhead/environment/OceanWildlifeGeometry.class",
                         "dev/overhead/environment/OceanHabitatLayout.class",
                         "dev/overhead/mixin/NightOceanFogMixin.class",
                         "assets/overhead/textures/misc/materials.png",
                         "META-INF/licenses/cosycritters.txt", "META-INF/licenses/tidal.txt", "META-INF/licenses/sfcr.txt"):
            if required not in archive.namelist():
                raise RuntimeError(f"Missing release input: {required}")
    summary["release"] = {"file": str(jar.relative_to(ROOT)), "sha256": digest(jar),
                          "bytes": jar.stat().st_size, "metadata": metadata, "qaCodeExcluded": True}
    production = [path for base in (ROOT / "src/main", ROOT / "src/client") for path in base.rglob("*") if path.is_file()]
    summary["productionSourceFiles"] = {str(path.relative_to(ROOT)).replace("\\", "/"): digest(path)
                                        for path in sorted(production)}
    save(destination / "summary.json", summary)
    print(json.dumps({"summary": str(destination / "summary.json"), "tests": summary["unitTests"],
                      "jarSha256": summary["release"]["sha256"]}, indent=2))


if __name__ == "__main__":
    main()
