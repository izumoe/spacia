"""Launch one packaged NeoForge client for the dedicated multiplayer smoke test."""

import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
from urllib.request import urlretrieve

ROOT = Path(__file__).resolve().parents[1]


def sha1(path):
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha1").hexdigest()


def library_entries(parent, child, os_name):
    selected = {}
    for library in parent["libraries"] + child["libraries"]:
        rules = library.get("rules", [])
        allowed = not rules
        for rule in rules:
            if set(rule) - {"action", "os"} or set(rule.get("os", {})) - {"name"}:
                raise ValueError("Unsupported launcher library rule")
            if rule.get("os", {}).get("name", os_name) == os_name:
                allowed = rule["action"] == "allow"
        if allowed:
            group, name, version, *classifier = library["name"].split(":")
            selected[(group, name, tuple(classifier))] = library
    return list(selected.values())


def prepare_libraries(installation, parent, child, available, os_name):
    paths = []
    for library in library_entries(parent, child, os_name):
        artifact = library["downloads"]["artifact"]
        relative = Path(artifact["path"])
        if relative.is_absolute() or ".." in relative.parts:
            raise ValueError("Invalid library path")
        target = installation / "libraries" / relative
        expected = artifact["sha1"]
        if not target.exists():
            target.parent.mkdir(parents=True, exist_ok=True)
            cached = next((Path(path) for path in available if Path(path).name == target.name
                           and sha1(Path(path)) == expected), None)
            temporary = target.with_suffix(target.suffix + ".tmp")
            try:
                if cached is not None:
                    shutil.copyfile(cached, temporary)
                else:
                    urlretrieve(artifact["url"], temporary)
                if sha1(temporary) != expected:
                    raise ValueError(f"Library checksum mismatch: {library['name']}")
                temporary.replace(target)
            finally:
                temporary.unlink(missing_ok=True)
        if sha1(target) != expected:
            raise ValueError(f"Cached library checksum mismatch: {library['name']}")
        paths.append(target)
    return paths


def client_command(java, launch, directory, installation, profile, classpath, port, jvm_options):
    arguments = []
    for argument in profile["arguments"]["jvm"]:
        argument = argument.replace("${library_directory}", str(installation / "libraries"))
        if "${" in argument:
            raise ValueError("Unsupported NeoForge launcher placeholder")
        arguments.append(argument)
    return [str(java), *(["-XstartOnFirstThread"] if sys.platform == "darwin" else []), *jvm_options, "-Xmx2G",
            *arguments, f"-Dspatialradio.test.directory={directory}", "-cp", os.pathsep.join(map(str, classpath)),
            profile["mainClass"], *profile["arguments"]["game"],
            "--username", "NeoRadioTest", "--version", profile["id"], "--gameDir", str(directory),
            "--assetsDir", launch["assets"], "--assetIndex", launch["assetIndex"], "--accessToken", "0",
            "--userType", "legacy", "--width", "640", "--height", "480",
            "--quickPlayMultiplayer", f"127.0.0.1:{port}"]


class NeoForgeClient:
    def __init__(self, run, launch, port, java, jvm_options):
        self.name = "NeoRadioTest"
        self.directory = run / self.name
        self.directory.mkdir()
        installation = ROOT / "build/dedicated/neoforge-client"
        installation.mkdir(parents=True, exist_ok=True)
        parent = json.loads(Path(launch["minecraftInfo"]).read_text())
        version = parent["id"]
        parent_directory = installation / "versions" / version
        parent_directory.mkdir(parents=True, exist_ok=True)
        vanilla = parent_directory / f"{version}.jar"
        if not vanilla.exists():
            shutil.copyfile(launch["vanillaClient"], vanilla)
        if sha1(vanilla) != parent["downloads"]["client"]["sha1"]:
            raise ValueError("Vanilla client checksum mismatch")
        (parent_directory / f"{version}.json").write_text(json.dumps(parent))
        launcher = installation / "launcher_profiles.json"
        if not launcher.exists():
            launcher.write_text('{"profiles":{}}\n')
        neo_version = launch["neoforgeVersion"]
        profile_path = installation / "versions" / f"neoforge-{neo_version}" / f"neoforge-{neo_version}.json"
        if not profile_path.exists():
            installer = ROOT / "build/dedicated" / f"neoforge-{neo_version}-installer.jar"
            if not installer.exists():
                urlretrieve(f"https://maven.neoforged.net/releases/net/neoforged/neoforge/{neo_version}/neoforge-{neo_version}-installer.jar", installer)
            subprocess.run([str(java), "-jar", str(installer), "--installClient", str(installation)], cwd=installation, check=True)
        profile = json.loads(profile_path.read_text())
        os_name = {"darwin": "osx", "win32": "windows"}.get(sys.platform, "linux")
        classpath = prepare_libraries(installation, parent, profile, launch["classpath"], os_name)
        classpath.append(vanilla)
        mods = self.directory / "mods"
        mods.mkdir()
        for artifact in (launch["neoforgeMod"], launch["neoforgeProbe"]):
            shutil.copy2(artifact, mods)
        (self.directory / "options.txt").write_text("onboardAccessibility:false\ntutorialStep:none\npauseOnLostFocus:false\nrenderDistance:5\nmaxFps:30\nenableVsync:false\n")
        self.log = (self.directory / "console.log").open("w")
        self.process = subprocess.Popen(client_command(java, launch, self.directory, installation, profile, classpath, port, jvm_options),
                                        cwd=self.directory, stdout=self.log, stderr=subprocess.STDOUT)

    def stop(self):
        (self.directory / "stop").touch()
