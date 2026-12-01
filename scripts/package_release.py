#!/usr/bin/env python3
"""Package the tested mod jars with pinned dependency sources and checksums."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import tomllib
from urllib.request import urlopen
import zipfile


def digest(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def cache_source(cache, source):
    cached = cache / source["file"]
    if not cached.exists():
        descriptor, name = tempfile.mkstemp(dir=cache)
        temporary = Path(name)
        try:
            with os.fdopen(descriptor, "wb") as target, urlopen(source["url"], timeout=90) as response:
                shutil.copyfileobj(response, target)
            if digest(temporary) != source["sha256"]:
                raise ValueError(f"Source checksum mismatch: {source['file']}")
            temporary.replace(cached)
        finally:
            temporary.unlink(missing_ok=True)
    if digest(cached) != source["sha256"]:
        raise ValueError(f"Cached source checksum mismatch: {source['file']}")


def package_release(root, output):
    root, output = Path(root).resolve(), Path(output).resolve()
    status = subprocess.check_output(["git", "status", "--porcelain"], cwd=root, text=True)
    if status:
        raise ValueError("Release packaging requires a clean committed checkout:\n" + status)
    if not (root / "LICENSE").is_file():
        raise ValueError("Release is missing LICENSE")
    properties = dict(line.split("=", 1) for line in (root / "gradle.properties").read_text().splitlines()
                      if line and not line.startswith("#") and "=" in line)
    version = properties["version"]
    if not re.fullmatch(r"\d+\.\d+\.\d+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?", version) or version.endswith("-dev"):
        raise ValueError("Expected a release version rather than a development version")
    manifest_path = root / "release/dependencies.json"
    manifest = json.loads(manifest_path.read_text())
    sources = {}
    for source in manifest["sources"]:
        name = source["file"]
        if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.+-]*", name) or name in sources:
            raise ValueError("Unsafe or duplicate dependency source filename")
        if not re.fullmatch(r"[0-9a-f]{64}", source["sha256"]):
            raise ValueError("Invalid source checksum")
        sources[name] = source
    coverage = manifest["artifacts"]
    if not sources or not coverage or any(not names or not set(names) <= sources.keys() for names in coverage.values()):
        raise ValueError("Incomplete dependency source coverage")
    mods = []
    for loader in ("fabric", "neoforge"):
        name = f"{properties['mod_id']}-{loader}-{properties['minecraft_version']}-{version}.jar"
        mod = root / loader / "build/libs" / name
        if not mod.is_file():
            raise ValueError(f"Missing release jar: {mod}")
        with zipfile.ZipFile(mod) as archive:
            if loader == "fabric":
                metadata = json.loads(archive.read("fabric.mod.json"))
                actual_version = metadata["version"]
                dependencies = [entry["file"] for entry in metadata["jars"]]
            else:
                metadata = tomllib.loads(archive.read("META-INF/neoforge.mods.toml").decode())
                actual_version = metadata["mods"][0]["version"]
                dependencies = [entry["path"] for entry in json.loads(archive.read("META-INF/jarjar/metadata.json"))["jars"]]
            if actual_version != version:
                raise ValueError(f"Packaged {loader} version differs from release version")
            bundled = {Path(path).name for path in dependencies}
            if bundled != coverage.keys():
                raise ValueError(f"Incomplete source coverage for {loader}: {sorted(bundled ^ coverage.keys())}")
        mods.append(mod)
    cache = root / "build/release-sources"
    cache.mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(max_workers=8) as downloads:
        list(downloads.map(lambda source: cache_source(cache, source), sources.values()))
    expected = {mod.name for mod in mods} | {f"spatial-radio-{version}-sources.zip", "SHA256SUMS"}
    if output.exists() and {path.name for path in output.iterdir()} - expected:
        raise ValueError("Unexpected release assets in output directory; use an empty directory")
    project = subprocess.check_output(["git", "archive", "--format=zip", f"--prefix=spatial-radio-{version}/", "HEAD"], cwd=root)
    with tempfile.TemporaryDirectory(prefix="release-", dir=root / "build") as temporary:
        staging = Path(temporary)
        bundle = staging / f"spatial-radio-{version}-sources.zip"
        with zipfile.ZipFile(bundle, "w") as archive:
            archive.writestr(zipfile.ZipInfo(f"spatial-radio-{version}-project.zip"), project)
            archive.writestr(zipfile.ZipInfo("dependencies.json"), manifest_path.read_bytes())
            files = [(path.name, path) for path in sorted((root / "release").glob("*.md"))]
            notices = root / "common/src/main/resources/META-INF/licenses"
            files += [("notices/" + path.relative_to(notices).as_posix(), path)
                      for path in sorted(notices.rglob("*")) if path.is_file()]
            files += [("dependencies/" + name, cache / name) for name in sorted(sources)]
            for name, path in files:
                info = zipfile.ZipInfo(name)
                info.external_attr = 0o100644 << 16
                with archive.open(info, "w") as target, path.open("rb") as source:
                    shutil.copyfileobj(source, target)
        for mod in mods:
            shutil.copyfile(mod, staging / mod.name)
        checksums = "".join(f"{digest(path)}  {path.name}\n" for path in sorted(staging.iterdir()))
        (staging / "SHA256SUMS").write_text(checksums)
        output.mkdir(parents=True, exist_ok=True)
        for path in staging.iterdir():
            path.replace(output / path.name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path("build/release"))
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    try:
        package_release(root, args.output)
    except (ValueError, OSError, subprocess.CalledProcessError) as failure:
        parser.exit(1, f"Release packaging failed: {failure}\n")
    print(f"Release assets: {args.output.resolve()}")


if __name__ == "__main__":
    main()
