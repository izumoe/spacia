"""Check the two distributable jars, including dependency discovery metadata."""
import io
import json
import os
import subprocess
import tempfile
from pathlib import Path
import zipfile

root = Path(__file__).resolve().parents[1]
for loader in ("fabric", "neoforge"):
    artifacts = [p for p in (root / loader / "build/libs").glob("*.jar") if not p.name.endswith("-sources.jar")]
    assert len(artifacts) == 1, f"Expected one {loader} mod jar; run clean build"
    with zipfile.ZipFile(artifacts[0]) as jar:
        assert "radio/spacia/transport/MoqAudioServer.class" in jar.namelist()
        assert "radio/spacia/codecs/OpusCodec.class" in jar.namelist()
        assert "radio/spacia/integration/RadioStreamServer.class" in jar.namelist()
        for required in ("radio/spacia/radio/RadioContent.class", "radio/spacia/station/StationCatalog.class", "radio/spacia/client/audio/PcmTimeline.class"):
            assert required in jar.namelist(), f"Missing gameplay code {required}"
        assert not any(name.startswith("radio/spacia/") and ("GameTest" in name or "SpeakerPressureCheck" in name) for name in jar.namelist())
        for block in ("radio", "multiroom_speaker", "bookshelf_speaker", "floorstanding_speaker", "speaker_stand"):
            assert f"assets/spatial_radio/items/{block}.json" in jar.namelist()
            assert f"data/spatial_radio/recipe/{block}.json" in jar.namelist()
        assert not any("QuicAudioServer" in n or "tone.mp3" in n for n in jar.namelist())
        if loader == "fabric":
            dependencies = [entry["file"] for entry in json.loads(jar.read("fabric.mod.json"))["jars"]]
            identifiers = []
            for name in dependencies:
                with zipfile.ZipFile(io.BytesIO(jar.read(name))) as nested:
                    identifiers.append(json.loads(nested.read("fabric.mod.json"))["id"])
        else:
            entries = json.loads(jar.read("META-INF/jarjar/metadata.json"))["jars"]
            dependencies = [entry["path"] for entry in entries]
            identifiers = [(entry["identifier"]["group"], entry["identifier"]["artifact"]) for entry in entries]
        assert len(identifiers) == len(set(identifiers)), f"{loader}: duplicate dependency selectors can discard native jars"
        for expected in ("moq-ffi-jvm-0.4.27.jar", "jlayer-1.0.1.jar", "lwjgl-opus-3.4.3.jar"):
            assert any(Path(path).name == expected for path in dependencies), f"Missing {expected}"
        if loader == "fabric":
            for classifier in ("linux", "linux-arm64", "windows", "windows-arm64", "macos", "macos-arm64"):
                assert any(Path(path).name == f"lwjgl-opus-3.4.3-natives-{classifier}.jar" for path in dependencies)
        else:
            for platform, extension, prefix in (("linux", "so", "lib"), ("windows", "dll", ""), ("macos", "dylib", "lib")):
                for architecture in ("x64", "arm64"):
                    base = f"{platform}/{architecture}/org/lwjgl/"
                    for resource in (base + f"{prefix}lwjgl.{extension}", base + f"opus/{prefix}opus.{extension}"):
                        assert resource in jar.namelist(), f"Missing native resource {resource}"
        with tempfile.TemporaryDirectory(prefix="spatial-radio-artifact-") as directory:
            libraries = []
            for name in dependencies:
                target = Path(directory) / Path(name).name
                target.write_bytes(jar.read(name))
                libraries.append(str(target))
            java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java"
            subprocess.run([java, "--enable-native-access=ALL-UNNAMED", "-Dorg.lwjgl.system.memoryBackend=ffm",
                            "--class-path", os.pathsep.join([str(artifacts[0]), *libraries]),
                            str(root / "scripts/NativeDependencySmoke.java")], check=True)
        print(f"{loader}: packaged code, {len(dependencies)} dependencies and native loading verified")
