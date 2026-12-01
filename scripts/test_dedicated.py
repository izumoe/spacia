#!/usr/bin/env python3
"""Exercise packaged mods with a separate local server and two real Fabric clients.

Install a Fabric server under build/dedicated/fabric-server first. The NeoForge
server is installed automatically from its official installer when needed.
The Minecraft connection uses offline mode on loopback. All worlds and client
profiles are isolated under build/dedicated; no personal launcher profiles are used.
"""

import argparse
from concurrent.futures import ThreadPoolExecutor
import json
import os
from pathlib import Path
import shutil
import socket
import subprocess
import sys
import time
from urllib.request import urlretrieve

ROOT = Path(__file__).resolve().parents[1]
JAVA = Path(os.environ.get("JAVA_HOME", "")) / "bin" / "java"
JVM_OPTIONS = ["--enable-native-access=ALL-UNNAMED", "-Dorg.lwjgl.system.memoryBackend=ffm", "-Djoml.nounsafe=true"]


def wait_for(description, predicate, processes, timeout=90):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        for name, process in processes:
            if process.poll() is not None:
                raise RuntimeError(f"{name} exited with {process.returncode} while waiting for {description}")
        result = predicate()
        if result:
            return result
        time.sleep(0.2)
    raise TimeoutError(f"Timed out waiting for {description}")


def status(directory):
    path = directory / "status.json"
    if not path.exists():
        return {}
    value = json.loads(path.read_text())
    if "error" in value:
        raise RuntimeError(f"{directory.name}: {value['error']}")
    if value.get("integratedServer"):
        raise AssertionError("A dedicated test client started an integrated server")
    return value


class Client:
    def __init__(self, index, run, launch, port, *, jvm_options=(), options=None, heap="2G"):
        self.name = f"RadioTest{index}"
        self.directory = run / self.name
        self.directory.mkdir()
        settings = {"onboardAccessibility": "false", "tutorialStep": "none", "pauseOnLostFocus": "false",
                    "renderDistance": 5, "maxFps": 30, "enableVsync": "false"}
        settings.update(options or {})
        (self.directory / "options.txt").write_text("".join(f"{key}:{value}\n" for key, value in settings.items()))
        mods = self.directory / "mods"
        mods.mkdir()
        for artifact in (launch["mod"], launch["probe"], launch["fabricApi"]):
            shutil.copy2(artifact, mods)
        self.log = (self.directory / "console.log").open("w")
        args = [str(JAVA), *(["-XstartOnFirstThread"] if sys.platform == "darwin" else []), *JVM_OPTIONS, f"-Xmx{heap}", *jvm_options,
                f"-Dspatialradio.test.directory={self.directory}",
                f"-Dspatialradio.test.server=127.0.0.1:{port}",
                "-cp", os.pathsep.join(launch["classpath"]), "net.fabricmc.loader.impl.launch.knot.KnotClient",
                "--username", self.name, "--version", launch["minecraftVersion"],
                "--gameDir", str(self.directory), "--assetsDir", launch["assets"],
                "--assetIndex", launch["assetIndex"], "--accessToken", "0", "--userType", "legacy",
                "--width", "640", "--height", "480"]
        self.process = subprocess.Popen(args, cwd=self.directory, stdout=self.log, stderr=subprocess.STDOUT)
        self.serial = 0

    def read(self):
        return status(self.directory)

    def command(self, action, processes, **arguments):
        self.serial += 1
        temporary = self.directory / "command.tmp"
        temporary.write_text(json.dumps({"id": self.serial, "action": action, **arguments}))
        temporary.replace(self.directory / "command.json")
        return wait_for(f"{self.name} {action}", lambda: (value if (value := self.read()).get("ack") == self.serial else None), processes)

    def has_audio(self, voices, baseline):
        value = self.read()
        return (value.get("activeVoices") == voices and value.get("nonsilentReads", 0) >= baseline + 10
                and value.get("musicGain", 1) < 0.99)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--loader", choices=("fabric", "neoforge"), required=True)
    parser.add_argument("--stream-url", default="https://icecast.radiofrance.fr/fip-midfi.mp3")
    parser.add_argument("--skip-build", action="store_true", help="Reuse already built packaged jars and launch metadata")
    parser.add_argument("--join-only", action="store_true", help="Check simultaneous joins and reconnects without starting a station")
    parser.add_argument("--with-neoforge-client", action="store_true", help="Also check real PCM playback in one packaged NeoForge client")
    args = parser.parse_args()
    if args.with_neoforge_client and args.join_only:
        parser.error("--with-neoforge-client requires a playback run")
    if not JAVA.is_file():
        parser.error("Set JAVA_HOME to a Java 25 JDK")
    if not args.skip_build:
        subprocess.run([str(ROOT / "gradlew"), ":fabric:prepareDedicatedTest", ":neoforge:jar"], cwd=ROOT, check=True)
    launch = json.loads((ROOT / "fabric/build/dedicated-test-launch.json").read_text())
    directory = ROOT / "build/dedicated" / f"{args.loader}-server"
    if args.loader == "neoforge" and not (directory / f"libraries/net/neoforged/neoforge/{launch['neoforgeVersion']}/unix_args.txt").is_file():
        directory.mkdir(parents=True, exist_ok=True)
        version = launch["neoforgeVersion"]
        installer = directory.parent / f"neoforge-{version}-installer.jar"
        if not installer.is_file():
            urlretrieve(f"https://maven.neoforged.net/releases/net/neoforged/neoforge/{version}/neoforge-{version}-installer.jar", installer)
        subprocess.run([str(JAVA), "-jar", str(installer), "--installServer", str(directory)], cwd=directory, check=True)
    if not directory.is_dir():
        parser.error(f"Install the {args.loader} server into {directory} first")
    run = ROOT / "build/dedicated/runs" / f"{args.loader}-{time.time_ns()}"
    run.mkdir(parents=True)
    print(f"Dedicated test logs: {run}", flush=True)
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port = listener.getsockname()[1]
    (directory / "eula.txt").write_text("eula=true\n")
    config = directory / "config/spatial_radio-server.json"
    config.parent.mkdir(exist_ok=True)
    config.write_text(json.dumps({"maxActiveStations": 2, "maxStationsPerPlayer": 2,
                                  "maxEmittersPerPlayer": 32, "maxTotalEmitters": 64,
                                  "audibleRange": 24, "idleGraceSeconds": 0}, indent=2) + "\n")
    (directory / "server.properties").write_text("\n".join([
        "server-ip=127.0.0.1", f"server-port={port}", "online-mode=false", "enforce-secure-profile=false",
        "gamemode=creative", "spawn-protection=0", "view-distance=5", "simulation-distance=5",
        "pause-when-empty-seconds=-1", "enable-rcon=false", "white-list=false", "enforce-whitelist=false", "level-type=minecraft:normal",
        f"level-name={run / 'world'}", "",
    ]))
    mods = directory / "mods"
    mods.mkdir(exist_ok=True)
    for existing in mods.glob("spatial_radio-*.jar"):
        existing.unlink()
    mod = Path(launch["neoforgeMod"] if args.loader == "neoforge" else launch["mod"])
    shutil.copy2(mod, mods)
    if args.loader == "neoforge":
        shutil.copy2(launch["neoforgeProbe"], mods)
    if args.loader == "fabric":
        shutil.copy2(launch["fabricApi"], mods)
        server_args = ["-jar", "fabric-server-launch.jar"]
    else:
        server_args = [f"@libraries/net/neoforged/neoforge/{launch['neoforgeVersion']}/unix_args.txt"]
    server_log = (run / "server.log").open("w")
    server = subprocess.Popen([str(JAVA), *JVM_OPTIONS, "-Xmx2G", *server_args, "nogui"],
                              cwd=directory, stdin=subprocess.PIPE, stdout=server_log, stderr=subprocess.STDOUT, text=True)
    processes = [("server", server)]
    clients = []
    neo_client = None

    def console(command):
        server.stdin.write(command + "\n")
        server.stdin.flush()

    def both_audio(voices, baseline):
        return all(client.has_audio(voices, base) for client, base in zip(clients, baseline))

    def marker(message):
        print(f"PASS {message}", flush=True)

    try:
        wait_for("dedicated server startup", lambda: 'Done (' in (run / "server.log").read_text(), processes, timeout=150)
        for index in (1, 2):
            client = Client(index, run, launch, port)
            clients.append(client)
            processes.append((client.name, client.process))
        wait_for("two multiplayer clients", lambda: all(client.read().get("connected") for client in clients), processes, timeout=150)
        first, second = clients
        marker(f"two real Fabric clients connected to packaged {args.loader} server")
        if args.with_neoforge_client:
            from neoforge_client import NeoForgeClient
            neo_client = NeoForgeClient(run, launch, port, JAVA, JVM_OPTIONS)
            processes.append((neo_client.name, neo_client.process))
            connected = wait_for("packaged NeoForge client joins", lambda: (value if (value := status(neo_client.directory)).get("connected") else None),
                                 processes, timeout=150)
            assert Path(launch["neoforgeMod"]).name in connected["modSource"], "NeoForge client did not load the packaged mod"
            marker(f"real packaged NeoForge client connected to {args.loader} server")
        wait_for("configured radio range reaches both clients", lambda: all(client.read().get("radioRange") == 24 for client in clients), processes)
        marker("server audio settings synchronize on join")
        if args.loader == "neoforge":
            assert (run / "server.log").read_text().count("Verified spawn preparation on server thread") >= 2
            marker("both players' spawn preparation ran on the server thread")
        if args.join_only:
            for attempt in range(3):
                for client in clients:
                    client.command("disconnect", processes)
                with ThreadPoolExecutor(max_workers=2) as connections:
                    list(connections.map(lambda client: client.command("reconnect", processes), clients))
                wait_for("both players rejoined", lambda: all(client.read().get("connected") for client in clients), processes)
                if args.loader == "neoforge":
                    assert (run / "server.log").read_text().count("Verified spawn preparation on server thread") >= 2 * (attempt + 2)
                marker(f"simultaneous reconnect round {attempt + 1}")
            (run / "passed.json").write_text(json.dumps({"loader": args.loader, "joins": 8, "clients": [client.read() for client in clients]}, indent=2))
            return
        console("gamemode spectator @a")
        console("tp RadioTest1 5.5 101 0.5 90 0")
        console("tp RadioTest2 5.5 101 3.5 90 0")
        if neo_client is not None:
            console("tp NeoRadioTest 5.5 101 1.5 90 0")
            wait_for("arena chunks loaded on NeoForge client", lambda: status(neo_client.directory).get("arenaLoaded"), processes)
        wait_for("arena chunks loaded on both clients", lambda: all(client.read().get("arenaLoaded") for client in clients), processes)
        console("fill -4 100 -4 10 108 10 minecraft:air")
        console("fill -4 100 -4 10 100 10 minecraft:stone")
        console("setblock 2 101 0 spatial_radio:hifi_speaker[rotation=4]")
        console("setblock 1 101 2 minecraft:stone")
        console("setblock 2 101 2 spatial_radio:wall_speaker[facing=east,rotation=4]")
        console("setblock 2 101 4 spatial_radio:multiroom_speaker")
        console("gamemode creative @a")
        time.sleep(2)
        first.command("open", processes, pos=[2, 101, 0])
        panel = first.command("station", processes, name="Dedicated test", url=args.stream_url, public=False)["panel"]
        station = next(row["id"] for row in panel["stations"] if row["name"] == "Dedicated test")
        first.command("configure", processes, station=station, enabled=True, volume=100)
        left = first.command("channel", processes, channel="LEFT")["panel"]["radio"]
        group = first.command("group", processes, name="Linked test")["panel"]["group"]
        first.command("close", processes)
        first.command("open", processes, pos=[2, 101, 2])
        first.command("link", processes, group=group)
        first.command("configure", processes, station=station, enabled=True, volume=50)
        right = first.command("channel", processes, channel="RIGHT")["panel"]["radio"]
        first.command("close", processes)
        panel = second.command("open", processes, pos=[2, 101, 4])["panel"]
        assert not any(row["id"] == station for row in panel["stations"]), "Private station leaked into another player's picker"
        second.command("close", processes)
        baseline = [client.read().get("nonsilentReads", 0) for client in clients]
        wait_for("two speakers playing nonzero decoded PCM on both clients", lambda: both_audio(2, baseline), processes)
        if neo_client is not None:
            wait_for("packaged NeoForge client plays both speakers through native sound channels",
                     lambda: (value := status(neo_client.directory)).get("activeVoices") == 2
                     and value.get("nonsilentReads", 0) >= 10 and value.get("musicGain", 1) < 0.99,
                     processes)
            marker("packaged NeoForge client plays real decoded PCM on both speakers and ducks game music")
        assert all(client.read()["mediaPort"] == port for client in clients), "Audio did not use the configured Minecraft server port"
        marker(f"Minecraft TCP and radio UDP share port {port}")
        marker("private station audible to both players, hidden from other player's picker; two shared speakers play real PCM")

        def channels_match(right_channel):
            return all(client.read().get("voiceChannels") == {left: "LEFT", right: right_channel} for client in clients)

        wait_for("left/right roles delivered to both listeners", lambda: channels_match("RIGHT"), processes)
        connections = [client.read()["mediaConnections"] for client in clients]
        starts = [client.read()["soundStarts"] for client in clients]
        first.command("open", processes, pos=[2, 101, 2])
        first.command("channel", processes, channel="MONO")
        wait_for("only wall speaker changes to mono", lambda: channels_match("MONO") and both_audio(2, baseline), processes)
        assert all(client.read()["soundStarts"] == count + 1 for client, count in zip(clients, starts)), "Changing one channel restarted other speakers"
        first.command("channel", processes, channel="RIGHT")
        first.command("close", processes)
        wait_for("stereo pair restored", lambda: channels_match("RIGHT") and both_audio(2, baseline), processes)
        assert [client.read()["mediaConnections"] for client in clients] == connections, "Channel selection opened another station connection"
        marker("hi-fi/wall stereo pair shares one connection; changing a channel only restarts its own speaker")

        wait_for("playing status reaches both clients", lambda: all(client.read().get("playbackStatuses") == {left: "PLAYING", right: "PLAYING"} for client in clients), processes)
        starts = [client.read()["soundStarts"] for client in clients]
        first.command("personalVolume", processes, volume=0)
        wait_for("personal mute restores game music", lambda: first.read().get("maxRadioGain") == 0 and first.read().get("musicGain") == 1, processes)
        assert first.read()["activeVoices"] == 2 and second.read()["maxRadioGain"] > 0, "Personal mute affected another listener or stopped playback"
        assert all(value == "MUTED" for value in first.read()["playbackStatuses"].values())
        first.command("personalVolume", processes, volume=100)
        wait_for("personal volume returns without restarting speakers", lambda: first.read().get("maxRadioGain", 0) > 0 and first.read().get("musicGain", 1) < 1, processes)
        assert [client.read()["soundStarts"] for client in clients] == starts, "Personal volume restarted a speaker"
        assert [client.read()["mediaConnections"] for client in clients] == connections, "Personal volume opened another station connection"
        marker("personal volume affects only one listener, restores music at mute and preserves native channels")

        first.command("open", processes, pos=[2, 101, 0])
        first.command("redstone", processes, enabled=True)
        first.command("close", processes)
        wait_for("unpowered redstone speaker stops locally", lambda: all(client.read().get("voiceChannels") == {right: "RIGHT"} for client in clients), processes)
        console("setblock 3 101 0 minecraft:redstone_block")
        baseline = [client.read().get("nonsilentReads", 0) for client in clients]
        wait_for("redstone power restores speaker on both clients", lambda: channels_match("RIGHT") and both_audio(2, baseline), processes)
        first.command("open", processes, pos=[2, 101, 0])
        first.command("redstone", processes, enabled=False)
        first.command("close", processes)
        console("setblock 3 101 0 minecraft:air")
        wait_for("manual power resumes after disabling redstone", lambda: channels_match("RIGHT") and both_audio(2, baseline), processes)
        assert [client.read()["mediaConnections"] for client in clients] == connections, "Local redstone power restarted the shared station"
        marker("redstone controls one linked speaker and disabling it restores manual power")

        first.command("open", processes, pos=[2, 101, 2])
        first.command("tilt", processes, tilt=2)
        first.command("close", processes)
        wait_for("wall tilt reaches both listeners", lambda: all(client.read().get("voiceTilts") == {left: 0, right: 2} for client in clients), processes)
        assert [client.read()["mediaConnections"] for client in clients] == connections, "Aiming opened another station connection"
        for pos, radio, colour in (([2, 101, 0], left, 0x3344cc), ([2, 101, 2], right, 0xcc4433), ([2, 101, 0], left, 0x44aa66)):
            console(f"item replace entity RadioTest1 weapon.mainhand with spatial_radio:speaker_grille[minecraft:dyed_color={colour}]")
            wait_for("dyed grille reaches held slot", lambda: first.read().get("heldGrilleColor") == colour, processes)
            first.command("use", processes, pos=pos)
            wait_for("grille colour synchronizes to both clients", lambda: all(client.read().get("grilleColors", {}).get(radio) == colour for client in clients), processes)
        console("item replace entity RadioTest1 weapon.mainhand with minecraft:air")
        assert [client.read()["mediaConnections"] for client in clients] == connections, "Changing grilles opened another station connection"
        marker("aiming and dyed grille swaps synchronize without another station connection")

        first.command("open", processes, pos=[2, 101, 0])
        first.command("configure", processes, station=station, enabled=False, volume=100)
        first.command("close", processes)
        wait_for("shared power off", lambda: all(client.read().get("activeVoices") == 0 and client.read().get("musicGain") == 1 for client in clients), processes)
        if neo_client is not None:
            wait_for("shared power releases NeoForge native sound channels",
                     lambda: (value := status(neo_client.directory)).get("activeVoices") == 0 and value.get("musicGain") == 1, processes)
        first.command("open", processes, pos=[2, 101, 2])
        assert first.read()["panel"]["volume"] == 50, "Linking or shared power overwrote individual volume"
        assert first.read()["panel"]["channel"] == "RIGHT", "Shared power overwrote individual channel"
        assert first.read()["panel"]["tilt"] == 2, "Shared power overwrote wall aiming"
        neo_baseline = status(neo_client.directory).get("nonsilentReads", 0) if neo_client is not None else 0
        first.command("configure", processes, station=station, enabled=True, volume=50)
        first.command("close", processes)
        baseline = [client.read().get("nonsilentReads", 0) for client in clients]
        wait_for("shared power on", lambda: both_audio(2, baseline), processes)
        if neo_client is not None:
            wait_for("shared power restores NeoForge playback",
                     lambda: (value := status(neo_client.directory)).get("activeVoices") == 2
                     and value.get("nonsilentReads", 0) >= neo_baseline + 10 and value.get("musicGain", 1) < 0.99, processes)
        assert channels_match("RIGHT"), "Shared power overwrote stereo roles"
        marker("group power controls both speakers and preserves individual volume and channel")

        first.command("open", processes, pos=[2, 101, 0])
        first.command("station", processes, station=station, name="Dedicated test", url=args.stream_url, public=True)
        first.command("close", processes)
        panel = second.command("open", processes, pos=[2, 101, 4])["panel"]
        row = next(row for row in panel["stations"] if row["id"] == station)
        assert not row["mine"] and row["public"] and row["urlEmpty"], "Public picker disclosed another owner's stream URL"
        second.command("configure", processes, station=station, enabled=True, volume=35)
        second.command("close", processes)
        baseline = [client.read().get("nonsilentReads", 0) for client in clients]
        wait_for("public station on second player's radio", lambda: both_audio(3, baseline), processes)
        marker("another player selects public station without receiving source URL")

        previous_connections = second.read()["mediaConnections"]
        second.command("dropMedia", processes)
        wait_for("fresh game-channel credentials", lambda: second.read().get("mediaConnections", 0) > previous_connections, processes)
        baseline_second = second.read()["nonsilentReads"]
        wait_for("new decoded PCM after automatic media recovery", lambda: second.has_audio(3, baseline_second + 60), processes)
        marker("closed native media connection automatically obtains fresh credentials and resumes all speakers")

        second.command("disconnect", processes)
        wait_for("disconnected client cleanup", lambda: second.read().get("activeVoices") == 0, processes)
        baseline_first = first.read()["nonsilentReads"]
        wait_for("remaining listener uninterrupted", lambda: first.has_audio(3, baseline_first), processes)
        second.command("reconnect", processes)
        console("tp RadioTest2 5.5 101 3.5 90 0")
        baseline = [client.read().get("nonsilentReads", 0) for client in clients]
        wait_for("rejoined listener gets fresh playback", lambda: both_audio(3, baseline), processes)
        marker("player disconnect releases audio and rejoining restores all speakers while other listener continues")
        console("setblock 1 101 2 minecraft:air")
        baseline = [client.read().get("nonsilentReads", 0) for client in clients]
        wait_for("unsupported wall speaker drops and releases its voice", lambda: both_audio(2, baseline)
                 and all(right not in client.read().get("voiceChannels", {}) for client in clients), processes)
        marker("removing wall support releases only the wall speaker on both clients")
        result = {"loader": args.loader, "stream": args.stream_url, "gamePort": port, "clients": [client.read() for client in clients]}
        if neo_client is not None:
            result["neoforgeClient"] = status(neo_client.directory)
        (run / "passed.json").write_text(json.dumps(result, indent=2))
        print(f"Dedicated playback test passed: {run / 'passed.json'}", flush=True)
    finally:
        if neo_client is not None and neo_client.process.poll() is None:
            neo_client.stop()
        for client in clients:
            if client.process.poll() is None:
                path = client.directory / "command.tmp"
                path.write_text(json.dumps({"id": client.serial + 1, "action": "stop"}))
                path.replace(client.directory / "command.json")
        if server.poll() is None:
            console("stop")
        for _, process in processes:
            try:
                process.wait(timeout=30)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=10)
        server_log.close()
        for client in clients:
            client.log.close()
        if neo_client is not None:
            neo_client.log.close()


if __name__ == "__main__":
    main()
