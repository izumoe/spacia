"""Check the two distributable jars, including dependency discovery metadata."""
import io
import hashlib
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
        for required in ("radio/spacia/radio/RadioContent.class", "radio/spacia/station/StationCatalog.class", "radio/spacia/client/audio/PcmTimeline.class",
                         "radio/spacia/server/ingest/AudioTranscoder.class", "radio/spacia/protocol/StationRetry.class",
                         "radio/spacia/radio/SpeakerChannel.class", "radio/spacia/radio/WallSpeakerBlock.class", "radio/spacia/protocol/RadioChannelConfigure.class",
                         "radio/spacia/radio/SpeakerGrilleItem.class", "radio/spacia/protocol/RadioTiltConfigure.class",
                         "radio/spacia/config/ServerRadioConfig.class", "radio/spacia/client/audio/ClientRadioSettings.class",
                         "radio/spacia/client/mixin/RadioSoundOptionsMixin.class", "radio/spacia/protocol/RadioRedstoneConfigure.class",
                         "radio/spacia/protocol/RadioAudioSettings.class", "radio/spacia/protocol/StationStatus.class"):
            assert required in jar.namelist(), f"Missing gameplay code {required}"
        assert "RadioSoundOptionsMixin" in json.loads(jar.read("spatial_radio.client.mixins.json"))["client"]
        assert not any(name.startswith("radio/spacia/") and any(test in name for test in ("GameTest", "SpeakerPressureCheck", "DedicatedClientProbe", "dedicatedtest/")) for name in jar.namelist())
        for block in ("radio", "multiroom_speaker", "bookshelf_speaker", "floorstanding_speaker", "wall_speaker", "hifi_speaker", "speaker_stand", "speaker_grille"):
            assert f"assets/spatial_radio/items/{block}.json" in jar.namelist()
            assert f"data/spatial_radio/recipe/{block}.json" in jar.namelist()
        assert "data/spatial_radio/recipe/speaker_grille_dyed.json" in jar.namelist()
        assert not any("QuicAudioServer" in n or "tone.mp3" in n for n in jar.namelist())
        for notice in ("README", "lavaplayer", "fdk-aac", "mpg123", "libsamplerate", "opus", "vorbis", "ogg"):
            assert f"META-INF/licenses/spatial-radio-aac/{notice}.txt" in jar.namelist(), f"Missing AAC dependency notice {notice}"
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
        for expected in ("moq-ffi-jvm-0.4.27.jar", "jlayer-1.0.1.jar", "lwjgl-opus-3.4.3.jar",
                         "lavaplayer-2.2.7.jar", "lava-common-2.2.7.jar", "lavaplayer-natives-2.2.7.jar"):
            assert any(Path(path).name == expected for path in dependencies), f"Missing {expected}"
        aac = next(path for path in dependencies if Path(path).name == "lavaplayer-natives-2.2.7.jar")
        with zipfile.ZipFile(io.BytesIO(jar.read(aac))) as native:
            for resource in ("natives/darwin/libconnector.dylib", "natives/linux-x86-64/libconnector.so",
                             "natives/linux-aarch64/libconnector.so", "natives/win-x86-64/connector.dll"):
                assert resource in native.namelist(), f"Missing AAC native resource {resource}"
        if loader == "fabric":
            for classifier in ("linux", "linux-arm64", "windows", "windows-arm64", "macos", "macos-arm64"):
                assert any(Path(path).name == f"lwjgl-opus-3.4.3-natives-{classifier}.jar" for path in dependencies)
        else:
            core = next(path for path in dependencies if Path(path).name == "lwjgl-3.4.3.jar")
            with zipfile.ZipFile(io.BytesIO(jar.read(core))) as library:
                assert "org/lwjgl/system/ffm/FFM.class" in library.namelist(), "NeoForge must see Java 25-only module packages"
            for module, directory in (("lwjgl", ""), ("lwjgl-opus", "opus/")):
                path = next(path for path in dependencies if Path(path).name == f"{module}-3.4.3.jar")
                with zipfile.ZipFile(io.BytesIO(jar.read(path))) as library:
                    for platform, extension, prefix in (("linux", "so", "lib"), ("windows", "dll", ""), ("macos", "dylib", "lib")):
                        for architecture in ("x64", "arm64"):
                            name = "lwjgl" if module == "lwjgl" else "opus"
                            resource = f"{platform}/{architecture}/org/lwjgl/{directory}{prefix}{name}.{extension}"
                            assert resource in library.namelist(), f"Missing native resource in its owning module: {resource}"
                            checksum = library.read(f"META-INF/{resource}.sha1").decode().strip()
                            assert hashlib.sha1(library.read(resource)).hexdigest() == checksum, f"Native library checksum mismatch: {resource}"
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
