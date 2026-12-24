#!/usr/bin/env python3
"""Brings a newer engine or model into the project.

    scripts/update_upstream.py engine     tinyasr's source, from its GitHub repository
    scripts/update_upstream.py model      the newest Shenava Rizeh, from Hugging Face

Prints what changed, or nothing if the project is up to date. After a new engine, run
scripts/build-engine.sh; after either, scripts/check_engine.py.
"""

import filecmp
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
UPSTREAM = ROOT / "engine/UPSTREAM.json"
VENDORED = ROOT / "engine/tinyasr"
#: What the engine is built from. A commit that touches none of these is not a new engine.
SOURCES = ["src", "include", "Cargo.toml"]
DOCUMENTS = ["README.md", "LICENSE"]

MODELS = ROOT / "app/src/main/assets/model"
GRADLE = ROOT / "app/build.gradle.kts"
HUGGING_FACE = "https://huggingface.co"
AUTHOR = "Reza2kn"
RELEASE = re.compile(r"Reza2kn/Shenava-Rizeh-v(\d+(?:\.\d+)*)")
MODEL_VERSION = re.compile(r'val modelVersion = "([\d.]+)"')


def git(*args: str, cwd: Path | None = None) -> str:
    environment = {**os.environ, "TZ": "UTC"}  # for dates
    return subprocess.run(
        ["git", *args], cwd=cwd, env=environment, check=True, capture_output=True, text=True,
    ).stdout.strip()


def same(a: Path, b: Path) -> bool:
    if a.is_file() or b.is_file():
        return a.is_file() and b.is_file() and filecmp.cmp(a, b, shallow=False)
    names = lambda root: {p.relative_to(root) for p in root.rglob("*") if p.is_file()}
    return names(a) == names(b) and all(filecmp.cmp(a / n, b / n, shallow=False) for n in names(a))


def update_engine() -> None:
    upstream = json.loads(UPSTREAM.read_text())
    with tempfile.TemporaryDirectory() as temporary:
        clone = Path(temporary) / "tinyasr"
        # The repository also holds models and a website; leave those there.
        git("clone", "--quiet", "--depth", "1", "--filter=blob:none", "--sparse", upstream["repository"], str(clone))
        git("sparse-checkout", "set", "src", "include", cwd=clone)
        if all(same(VENDORED / name, clone / name) for name in SOURCES):
            return
        commit = git("rev-parse", "HEAD", cwd=clone)
        committed = git("log", "-1", "--date=format-local:%Y-%m-%dT%H:%M:%SZ", "--format=%cd", cwd=clone)
        for name in SOURCES + DOCUMENTS:
            target = VENDORED / name
            if target.is_dir():
                shutil.rmtree(target)
            if (clone / name).is_dir():
                shutil.copytree(clone / name, target)
            elif (clone / name).is_file():
                shutil.copy2(clone / name, target)
    # The day of the source plus a counter, and always more than the last one.
    build = max(int(committed[:10].replace("-", "") + "01"), upstream["build"] + 1)
    upstream.update(commit=commit, committedAt=committed, build=build)
    UPSTREAM.write_text(json.dumps(upstream, indent=2) + "\n")
    print(f"Update tinyasr to {commit[:7]} (engine build {build})")


def fetch(url: str):
    request = urllib.request.Request(url, headers={"User-Agent": "begoo-update"})
    return urllib.request.urlopen(request, timeout=60)


def key(version: str) -> tuple[int, ...]:
    return tuple(int(part) for part in version.split("."))


def update_model() -> None:
    with fetch(f"{HUGGING_FACE}/api/models?author={AUTHOR}&search=Shenava-Rizeh&limit=100") as answer:
        found = [match for model in json.load(answer) if (match := RELEASE.fullmatch(model["id"]))]
    if not found:
        sys.exit("no Shenava Rizeh release found on Hugging Face")
    newest = max(found, key=lambda match: key(match[1]))
    repository, version = newest[0], newest[1]
    with fetch(f"{HUGGING_FACE}/api/models/{repository}/tree/main") as answer:
        files = [f for f in json.load(answer) if re.fullmatch(r"[A-Za-z0-9._-]+\.tzf", f["path"]) and "lfs" in f]
    if not files:
        sys.exit(f"{repository} has no .tzf file")
    file = min(files, key=lambda f: len(f["path"]))
    checksum, size = file["lfs"]["oid"], file["lfs"]["size"]

    gradle = GRADLE.read_text()
    current = MODEL_VERSION.search(gradle)[1]
    old = MODELS / f"shenava-rizeh-v{current}.tzf"
    if key(version) < key(current):
        return
    if key(version) == key(current) and hashlib.sha256(old.read_bytes()).hexdigest() == checksum:
        return
    with fetch(f"{HUGGING_FACE}/{repository}/resolve/main/{file['path']}") as answer:
        data = answer.read()
    if len(data) != size or hashlib.sha256(data).hexdigest() != checksum:
        sys.exit(f"{file['path']} did not arrive intact")
    old.unlink()
    (MODELS / f"shenava-rizeh-v{version}.tzf").write_bytes(data)
    GRADLE.write_text(MODEL_VERSION.sub(f'val modelVersion = "{version}"', gradle))
    print(f"Update the model to Shenava Rizeh {version}")


if __name__ == "__main__":
    parts = {"engine": update_engine, "model": update_model}
    if len(sys.argv) != 2 or sys.argv[1] not in parts:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    parts[sys.argv[1]]()
