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
        for required in ("radio/spacia/radio/RadioContent.class", "radio/spacia/station/StationCatalog.class", "radio/spacia/client/audio/PcmTimeline.class",
                         "radio/spacia/server/ingest/AudioTranscoder.class", "radio/spacia/protocol/StationRetry.class",
                         "radio/spacia/radio/SpeakerChannel.class", "radio/spacia/radio/WallSpeakerBlock.class", "radio/spacia/protocol/RadioChannelConfigure.class",
                         "radio/spacia/radio/SpeakerGrilleItem.class", "radio/spacia/protocol/RadioTiltConfigure.class",
                         "radio/spacia/config/ServerRadioConfig.class", "radio/spacia/client/audio/ClientRadioSettings.class",
                         "radio/spacia/client/mixin/RadioSoundOptionsMixin.class", "radio/spacia/protocol/RadioRedstoneConfigure.class",
                         "radio/spacia/protocol/RadioAudioSettings.class", "radio/spacia/protocol/StationStatus.class",
                         "radio/spacia/protocol/StationNowPlaying.class", "radio/spacia/client/radio/NowPlaying.class",
                         "radio/spacia/client/mixin/NowPlayingHudMixin.class"):
            assert required in jar.namelist(), f"Missing gameplay code {required}"
        assert "RadioSoundOptionsMixin" in json.loads(jar.read("spatial_radio.client.mixins.json"))["client"]
        assert "NowPlayingHudMixin" in json.loads(jar.read("spatial_radio.client.mixins.json"))["client"]
        assert not any(name.startswith("radio/spacia/") and any(test in name for test in
                       ("GameTest", "gametest/", "SpeakerPressureCheck", "DedicatedClientProbe", "dedicatedtest/", "codecprofile/",
                        "NativeOpusCodec", "ConcentusCodec", "ConcentusBenchmark", "ListeningComparison", "JaadFixtureProbe"))
                       for name in jar.namelist())
        for block in ("radio", "multiroom_speaker", "bookshelf_speaker", "floorstanding_speaker", "wall_speaker", "hifi_speaker", "speaker_stand", "speaker_grille"):
            assert f"assets/spatial_radio/items/{block}.json" in jar.namelist()
            assert f"data/spatial_radio/recipe/{block}.json" in jar.namelist()
        assert "data/spatial_radio/recipe/speaker_grille_dyed.json" in jar.namelist()
        assert not any("QuicAudioServer" in n or "tone.mp3" in n for n in jar.namelist())
        assert "spatial_radio.gametest.mixins.json" not in jar.namelist(), "Local HTTP fixture policy leaked into the mod"
        assert "radio/spacia/ingest/tone-stereo.aac" not in jar.namelist(), "AAC test fixture leaked into the mod"
        project_license = "META-INF/licenses/spatial-radio/LICENSE"
        assert jar.read(project_license) == (root / "LICENSE").read_bytes(), "Project license differs from source"
        assert "META-INF/licenses/spatial-radio/SOURCES.txt" in jar.namelist(), "Missing release source location"
        jvm_notice = "META-INF/licenses/spatial-radio-jvm/NOTICE.txt"
        assert jvm_notice in jar.namelist(), "Missing JVM dependency notices"
        for required in (b"GNU LESSER GENERAL PUBLIC LICENSE", b"libffi", b"Apache License", b"JLayer"):
            assert required in jar.read(jvm_notice), "Incomplete JVM dependency notices"
        moq_notice = "META-INF/licenses/spatial-radio-moq/NOTICE.txt"
        assert moq_notice in jar.namelist(), "Missing moq native dependency notices"
        for required in (b"Mozilla Public License", b"aws-lc", b"openh264", b"moq-ffi"):
            assert required in jar.read(moq_notice), "Incomplete moq native dependency notices"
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
        for expected in ("concentus-1.0.2.jar", "moq-ffi-jvm-0.4.27.jar", "jlayer-1.0.1.jar",
                         "lavaplayer-2.2.7.jar", "lava-common-2.2.7.jar", "lavaplayer-natives-2.2.7.jar"):
            assert any(Path(path).name == expected for path in dependencies), f"Missing {expected}"
        assert not any(Path(path).name.startswith("lwjgl-") for path in dependencies), "Minecraft supplies graphics LWJGL; the mod must not bundle native Opus"
        assert not any(name.startswith("org/lwjgl/") for name in jar.namelist()), "LWJGL classes leaked into the mod"
        opus = next(path for path in dependencies if Path(path).name == "concentus-1.0.2.jar")
        with zipfile.ZipFile(io.BytesIO(jar.read(opus))) as library:
            for codec in ("OpusEncoder", "OpusDecoder"):
                assert f"io/github/jaredmdobson/concentus/{codec}.class" in library.namelist(), f"Missing managed {codec}"
            assert not any(name.endswith((".so", ".dll", ".dylib")) for name in library.namelist()), "Managed Opus must not contain native libraries"
        notice = "META-INF/licenses/spatial-radio-opus/concentus.txt"
        assert notice in jar.namelist(), "Missing Concentus notices"
        notices = jar.read(notice)
        assert notices == (root / "common/src/main/resources" / notice).read_bytes(), "Incomplete Concentus notice resource"
        for required in (b"===== Notice 9 of 9 =====", b"Redistribution and use in source and binary forms", b"THIS SOFTWARE IS PROVIDED"):
            assert required in notices, "Incomplete published-source Concentus notices"
        aac = next(path for path in dependencies if Path(path).name == "lavaplayer-natives-2.2.7.jar")
        with zipfile.ZipFile(io.BytesIO(jar.read(aac))) as native:
            for resource in ("natives/darwin/libconnector.dylib", "natives/linux-x86-64/libconnector.so",
                             "natives/linux-aarch64/libconnector.so", "natives/win-x86-64/connector.dll"):
                assert resource in native.namelist(), f"Missing AAC native resource {resource}"
        with tempfile.TemporaryDirectory(prefix="spatial-radio-artifact-") as directory:
            libraries = []
            for name in dependencies:
                target = Path(directory) / Path(name).name
                target.write_bytes(jar.read(name))
                libraries.append(str(target))
            java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java"
            subprocess.run([java, "--enable-native-access=ALL-UNNAMED",
                            "--class-path", os.pathsep.join([str(artifacts[0]), *libraries]),
                            str(root / "scripts/NativeDependencySmoke.java")], check=True)
        print(f"{loader}: packaged code, {len(dependencies)} dependencies and native loading verified")
