#!/usr/bin/env python3
"""Makes what the app downloads to update itself, and publishes it as the GitHub release "components".

    scripts/publish_components.py [--app-release vX.Y.Z] [--output DIR] [--dry-run]

The release holds the engine for each processor type, a mirror of the model, and manifest.json, which
lists them. The manifest is signed with the key the app is signed with; the app ignores any other.

--app-release  also offer this release of the app itself (otherwise the last one offered stays)
--dry-run      make the files in DIR and stop

The signing key comes from the same place as for app builds: signing.properties, or the SIGNING_*
environment variables (docs/RELEASING.md). Needs keytool, openssl and, to publish, gh.
"""

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ENGINES = ROOT / "engine/prebuilt"
MODELS = ROOT / "app/src/main/assets/model"
ABIS = ["arm64-v8a", "armeabi-v7a", "x86_64"]
TAG = "components"
NOTES = """The speech engine and model that Begoo installs when it updates itself. \
The app downloads these on its own; to install Begoo, take the APK from the latest release instead."""


def run(*command: str, **options) -> str:
    return subprocess.run(command, check=True, capture_output=True, text=True, **options).stdout.strip()


def gh(*arguments: str) -> str:
    try:
        return run("gh", *arguments, cwd=ROOT)
    except subprocess.CalledProcessError as error:
        sys.exit(f"gh {' '.join(arguments[:2])}: {error.stderr.strip()}")


def number(pattern: str, path: str) -> int:
    return int(re.search(pattern, (ROOT / path).read_text())[1])


def signing(name: str, variable: str) -> str:
    properties = ROOT / "signing.properties"
    if properties.is_file():
        for line in properties.read_text().splitlines():
            if line.split("=", 1)[0].strip() == name and "=" in line:
                return line.split("=", 1)[1].strip()
    value = os.environ.get(variable, "")
    if not value:
        sys.exit(f"no signing key: {name} is not in signing.properties and {variable} is not set")
    return value


def sign(body: Path, signature: Path) -> None:
    """SHA256withRSA (or ECDSA), as the app verifies it."""
    store = ROOT / signing("storeFile", "SIGNING_STORE_FILE")
    environment = {
        **os.environ,
        "STORE_PASSWORD": signing("storePassword", "SIGNING_STORE_PASSWORD"),
        "KEY_PASSWORD": signing("keyPassword", "SIGNING_KEY_PASSWORD"),
    }
    alias = signing("keyAlias", "SIGNING_KEY_ALIAS")
    with tempfile.TemporaryDirectory() as temporary:
        os.chmod(temporary, 0o700)
        single, key = f"{temporary}/key.p12", f"{temporary}/key.pem"
        run("keytool", "-importkeystore", "-noprompt",
            "-srckeystore", str(store), "-srcstorepass:env", "STORE_PASSWORD",
            "-srcalias", alias, "-srckeypass:env", "KEY_PASSWORD",
            "-destkeystore", single, "-deststoretype", "PKCS12",
            "-deststorepass:env", "STORE_PASSWORD", "-destkeypass:env", "STORE_PASSWORD", env=environment)
        run("openssl", "pkcs12", "-in", single, "-passin", "env:STORE_PASSWORD",
            "-nocerts", "-nodes", "-out", key, env=environment)
        run("openssl", "dgst", "-sha256", "-sign", key, "-out", str(signature), str(body))


def describe(file: Path) -> dict:
    return {"file": file.name, "size": file.stat().st_size, "sha256": hashlib.sha256(file.read_bytes()).hexdigest()}


def make(output: Path, app: dict | None) -> list[Path]:
    """Writes the files; the manifest and its signature are the last two."""
    build = json.loads((ROOT / "engine/UPSTREAM.json").read_text())["build"]
    engines = {}
    for abi in ABIS:
        # Every build has names of its own, so an app that is reading the old list finds the old files.
        file = output / f"engine-{build}-{abi}.so"
        shutil.copyfile(ENGINES / abi / "libbegoo_engine.so", file)
        engines[abi] = file
    (source,) = MODELS.glob("*.tzf")
    checksum = describe(source)["sha256"]
    model = output / f"{source.stem}-{checksum[:8]}.tzf"
    shutil.copyfile(source, model)

    manifest = {
        "schema": 1,
        "engine": {
            "build": build,
            "bridgeAbi": number(r"#define BRIDGE_ABI (\d+)", "engine/bridge/begoo_bridge.c"),
            "files": {abi: describe(file) for abi, file in engines.items()},
        },
        "model": {"version": re.fullmatch(r"shenava-rizeh-v([\d.]+)", source.stem)[1], **describe(model)},
    }
    if app:
        manifest["app"] = app
    body, signature = output / "manifest.json", output / "manifest.json.sig"
    body.write_text(json.dumps(manifest, indent=2) + "\n")
    sign(body, signature)
    return [*engines.values(), model, body, signature]


def repository() -> str:
    return os.environ.get("GITHUB_REPOSITORY") or gh("repo", "view", "--json", "nameWithOwner", "--jq", ".nameWithOwner")


def published() -> dict | None:
    """The release as it is now: asset names, and the manifest. None if there is no release."""
    found = subprocess.run(["gh", "release", "view", TAG, "--json", "assets", "--jq", ".assets[].name"],
                           cwd=ROOT, capture_output=True, text=True)
    if found.returncode != 0:
        if "not found" in found.stderr:
            return None
        sys.exit(f"gh release view: {found.stderr.strip()}")
    names = found.stdout.split()
    complete = {"manifest.json", "manifest.json.sig"} <= set(names)
    manifest = json.loads(gh("release", "download", TAG, "--pattern", "manifest.json", "--output", "-")) if complete else {}
    return {"assets": names, "manifest": manifest}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--app-release", metavar="TAG")
    parser.add_argument("--output", type=Path, default=ROOT / "build/components")
    parser.add_argument("--dry-run", action="store_true")
    options = parser.parse_args()

    shutil.rmtree(options.output, ignore_errors=True)
    options.output.mkdir(parents=True)
    now = None if options.dry_run else published()
    app = now["manifest"].get("app") if now else None
    if options.app_release:
        app = {
            "versionCode": number(r"versionCode = (\d+)", "app/build.gradle.kts"),
            "versionName": options.app_release.removeprefix("v"),
            "url": f"https://github.com/{repository()}/releases/tag/{options.app_release}",
        }
    files = make(options.output, app)
    if options.dry_run:
        print("\n".join(str(file) for file in files))
        return

    if now and now["manifest"] == json.loads(files[-2].read_text()):
        print("Nothing new to publish.")
        return
    if now is None:
        gh("release", "create", TAG, "--title", "Engine and model", "--notes", NOTES, "--prerelease", "--latest=false")
    old = now["assets"] if now else []
    new = [file for file in files[:-2] if file.name not in old]
    if new:
        gh("release", "upload", TAG, *map(str, new), "--clobber")
    gh("release", "upload", TAG, *map(str, files[-2:]), "--clobber")
    for name in set(old) - {file.name for file in files}:
        gh("release", "delete-asset", TAG, name, "--yes")
    print("Published " + ", ".join(file.name for file in files))


if __name__ == "__main__":
    main()
