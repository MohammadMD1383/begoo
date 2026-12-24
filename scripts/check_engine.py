#!/usr/bin/env python3
"""Builds the engine for this computer and checks that it still understands speech.

    scripts/check_engine.py [recording.wav language "expected words"]

Without arguments it uses the recording the app itself tests downloads with. The WAV must be
16 kHz mono PCM16. Needs Rust and a C compiler (CC, or cc).
"""

import json
import os
import re
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ENGINE = ROOT / "engine"
MODELS = ROOT / "app/src/main/assets/model"
SAMPLE = (ROOT / "app/src/main/assets/selftest/fa.wav", "fa", "سلام، امروز هوا خیلی خوب است.")
PASS = 0.8


def build() -> Path:
    target = Path(os.environ.get("CARGO_TARGET_DIR", ENGINE / "build/cargo"))
    subprocess.run(
        ["cargo", "build", "--quiet", "--release", "--features", "c-api", "--lib",
         "--manifest-path", str(ENGINE / "tinyasr/Cargo.toml"), "--target-dir", str(target)],
        check=True,
    )
    program = target / "transcribe"
    subprocess.run(
        [os.environ.get("CC", "cc"), "-O2", "-Wall", "-Wextra", "-Werror", f"-I{ENGINE / 'tinyasr/include'}",
         str(ENGINE / "check/transcribe.c"), str(target / "release/libtinyasr.a"),
         "-o", str(program), "-lm", "-lpthread", "-ldl"],
        check=True,
    )
    return program


def transcribe(program: Path, model: Path, wav: Path, language: str) -> str:
    result = subprocess.run(
        [str(program), str(model), str(MODELS / "silero_vad.onnx"), language, str(wav)],
        check=True, capture_output=True, text=True, timeout=300,
    )
    words: list[str] = []
    for line in result.stdout.splitlines():
        for event in json.loads(line):
            if event["type"] == "replace":
                words.clear()
            if event["type"] in ("commit", "replace"):
                words += [word["text"] for word in event["words"]]
    return " ".join(words)


def plain(text: str) -> list[str]:
    return re.sub(r"[^\w\s]", " ", text).lower().split()


def similarity(heard: str, expected: str) -> float:
    """The share of the expected words that were heard, in order."""
    a, b = plain(expected), plain(heard)
    best = [[0] * (len(b) + 1) for _ in range(len(a) + 1)]
    for i, x in enumerate(a):
        for j, y in enumerate(b):
            best[i + 1][j + 1] = best[i][j] + 1 if x == y else max(best[i][j + 1], best[i + 1][j])
    return best[-1][-1] / len(a)


def main() -> int:
    if len(sys.argv) not in (1, 4):
        print(__doc__, file=sys.stderr)
        return 2
    wav, language, expected = SAMPLE if len(sys.argv) == 1 else (Path(sys.argv[1]), sys.argv[2], sys.argv[3])
    models = sorted(MODELS.glob("*.tzf"))
    if len(models) != 1:
        print(f"expected one .tzf in {MODELS}, found {len(models)}", file=sys.stderr)
        return 1
    program = build()
    started = time.monotonic()
    try:
        heard = transcribe(program, models[0], wav, language)
    except subprocess.CalledProcessError as error:
        print(error.stderr, file=sys.stderr)
        return 1
    score = similarity(heard, expected)
    print(f"{models[0].name}: {heard!r}, {score:.0%} of the expected words, {time.monotonic() - started:.1f} s")
    return 0 if score >= PASS else 1


if __name__ == "__main__":
    sys.exit(main())
