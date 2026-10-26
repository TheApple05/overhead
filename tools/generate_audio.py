#!/usr/bin/env python3
"""Regenerate Overhead's original bird calls; no recordings or downloaded assets.

Python standard library plus FFmpeg (libvorbis) is required. The additive
synthesis uses deterministic noise and gently enveloped frequency sweeps.
Usage: python tools/generate_audio.py --ffmpeg /path/to/ffmpeg
"""
import argparse
import io
import math
from pathlib import Path
import random
import shutil
import struct
import subprocess
import wave

RATE = 22050
ROOT = Path(__file__).resolve().parents[1]


def call(kind: str, variant: int) -> list[float]:
    rng = random.Random(4207 + variant * 13 + len(kind))
    if kind == "small":
        duration = 0.62 + variant * 0.05
        notes = [(0.025, 0.13, 3200, 4700), (0.23, 0.12, 4500, 3400), (0.44, 0.10, 3600, 4300)]
    elif kind == "gull":
        duration = 0.91 + variant * 0.06
        notes = [(0.03, 0.31, 950, 1620), (0.42, 0.30, 1500, 1050)]
    else:
        duration = 1.08
        notes = [(0.04, 0.83, 1900, 1120)]
    values = [0.0] * int(RATE * duration)
    pitch_scale = 1 + variant * 0.035
    for start, length, first, last in notes:
        phase = 0.0
        for index in range(int(length * RATE)):
            progress = index / (length * RATE)
            frequency = (first + (last - first) * progress) * pitch_scale
            frequency += math.sin(progress * math.tau * 7) * (30 if kind == "small" else 90)
            phase += math.tau * frequency / RATE
            envelope = math.sin(math.pi * progress) ** 1.6
            tone = math.sin(phase) + 0.24 * math.sin(phase * 2.01) + 0.08 * math.sin(phase * 3.02)
            if kind != "small":
                tone += rng.uniform(-0.1, 0.1)
                envelope *= 0.87 + 0.13 * math.sin(progress * math.tau * 32)
            target = int(start * RATE) + index
            if target < len(values):
                values[target] += tone * envelope * 0.32
    return values


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ffmpeg", default=shutil.which("ffmpeg"))
    args = parser.parse_args()
    if not args.ffmpeg:
        parser.error("FFmpeg is not on PATH; pass --ffmpeg.")
    output = ROOT / "src/main/resources/assets/overhead/sounds/birds"
    output.mkdir(parents=True, exist_ok=True)
    for kind, count in [("small", 3), ("gull", 2), ("raptor", 1)]:
        for variant in range(1, count + 1):
            wav = io.BytesIO()
            values = call(kind, variant)
            with wave.open(wav, "wb") as stream:
                stream.setnchannels(1)
                stream.setsampwidth(2)
                stream.setframerate(RATE)
                stream.writeframes(b"".join(struct.pack("<h", round(max(-1, min(1, value)) * 32767)) for value in values))
            destination = output / f"{kind}_{variant}.ogg"
            subprocess.run([args.ffmpeg, "-hide_banner", "-loglevel", "error", "-y", "-i", "pipe:0",
                            "-map_metadata", "-1", "-fflags", "+bitexact", "-flags:a", "+bitexact",
                            "-c:a", "libvorbis", "-q:a", "4", str(destination)], input=wav.getvalue(), check=True)
            print(f"{destination.relative_to(ROOT)}: {len(values) / RATE:.2f}s, mono {RATE} Hz")


if __name__ == "__main__":
    main()
