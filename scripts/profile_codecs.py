#!/usr/bin/env python3
"""Measure native Opus and Concentus in isolated real Fabric client/server sessions."""

import argparse
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import math
import os
from pathlib import Path
import shutil
import socket
import subprocess
import threading
import time

from test_dedicated import Client, JAVA, JVM_OPTIONS, ROOT, wait_for


def scenario_order(repeats):
    if repeats < 1:
        raise ValueError("At least one repeat is required")
    return [(codec, stations, repeat + 1) for repeat in range(repeats)
            for codec in (("native", "concentus") if repeat % 2 == 0 else ("concentus", "native"))
            for stations in (1, 4)]


def load_result(path, label):
    if not path.exists():
        return None
    result = json.loads(path.read_text())
    if result.get("label") != label:
        return None
    if "error" in result:
        raise RuntimeError(result["error"])
    return result


def validate_window(server, client, before, after, codec, stations, seconds):
    def require(condition, message):
        if not condition:
            raise ValueError(message)

    def number(record, field):
        value = record[field]
        require(isinstance(value, (int, float)) and not isinstance(value, bool)
                and math.isfinite(value) and value >= 0, f"Invalid {field}: {value}")
        return value

    require(server["label"] == client["label"], "Mismatched measurement labels")
    require(abs(server["startedAtMillis"] - client["startedAtMillis"]) <= 1000, "Measurement windows did not align")
    for side, record in (("server", server), ("client", client)):
        require(record["codec"] == codec, f"Wrong {side} codec")
        require(seconds - 0.2 <= number(record, "elapsedSeconds") <= seconds + 5, f"Incomplete {side} window")
        for field in ("heapStartBytes", "heapEndBytes", "heapPeakBytes", "gcCollections", "gcMillis"):
            number(record, field)
        require(number(record, "timelineClears") == 0, f"{side} timeline reset during measurement")
        expected = "encodeCalls" if side == "server" else "decodeCalls"
        unexpected = "decodeCalls" if side == "server" else "encodeCalls"
        require(number(record, expected) >= seconds * stations * 35, f"Insufficient {side} codec work")
        require(number(record, unexpected) == 0, f"Unexpected {side} codec work")
        for native, managed in (("encodeCalls", "managedEncodeCalls"), ("decodeCalls", "managedDecodeCalls")):
            require(number(record, managed) == (record[native] if codec == "concentus" else 0),
                    f"Wrong {side} managed codec count")
    frames = client["frames"]
    require(number(frames, "count") > 0, "No real client frames measured")
    require(number(frames, "invalidFrames") == 0, "Client left the active world during measurement")
    require(number(frames, "overflowFrames") == 0, "Frame sample capacity exceeded")
    for field in ("p50Millis", "p95Millis", "p99Millis", "maxMillis",
                  "over16Millis", "over33Millis", "over50Millis", "over100Millis"):
        number(frames, field)
    for state in (before, after):
        require(state["activeVoices"] == stations, "Missing active radio voices")
        require(len(state["playbackStatuses"]) == stations and set(state["playbackStatuses"].values()) == {"PLAYING"},
                "Radio was not Playing throughout the measurement boundaries")
    require(after["soundStarts"] == before["soundStarts"], "An audio source restarted during measurement")
    require(after["mediaConnections"] == before["mediaConnections"], "Media reconnected during measurement")
    require(after["nonsilentReads"] >= before["nonsilentReads"] + stations * 10, "No sustained nonsilent PCM")
    require(after["pcmReads"] > before["pcmReads"], "No PCM reads during measurement")


def write_json(path, value):
    temporary = path.with_suffix(".tmp")
    temporary.write_text(json.dumps(value, indent=2) + "\n")
    temporary.replace(path)


@contextmanager
def aac_stream(path):
    audio = path.read_bytes()
    if len(audio) < 7 or audio[0] != 255 or audio[1] & 0xf6 != 0xf0:
        raise ValueError("Expected an AAC/ADTS input file")

    class Stream(BaseHTTPRequestHandler):
        def do_GET(self):
            self.send_response(200)
            self.send_header("Content-Type", "audio/aac")
            self.end_headers()
            try:
                while True:
                    self.wfile.write(audio)
            except (BrokenPipeError, ConnectionResetError):
                return

        def log_message(self, *args):
            pass

    server = ThreadingHTTPServer(("127.0.0.1", 0), Stream)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield f"http://127.0.0.1:{server.server_port}"
    finally:
        server.shutdown()
        server.server_close()
        thread.join()


def profile_options(directory, codec):
    return [f"-Dspatialradio.profile.codec={codec}", f"-Dspatialradio.profile.directory={directory}",
            f"-XX:StartFlightRecording=name=codec,settings=profile,dumponexit=true,filename={directory / 'session.jfr'}",
            f"-Xlog:gc*,safepoint:file={directory / 'gc.log'}:time,uptime,level,tags"]


def stop_process(process, command=None):
    if process.poll() is not None:
        return
    if command and process.stdin:
        try:
            process.stdin.write(command + "\n")
            process.stdin.flush()
        except BrokenPipeError:
            pass
    else:
        process.terminate()
    try:
        process.wait(timeout=20)
    except subprocess.TimeoutExpired:
        process.kill()
        process.wait(timeout=5)


def prepare_server(directory, launch, port):
    installation = ROOT / "build/dedicated/fabric-server"
    directory.mkdir()
    shutil.copy2(installation / "fabric-server-launch.jar", directory)
    for name in ("libraries", "versions"):
        (directory / name).symlink_to(installation / name, target_is_directory=True)
    if (installation / ".fabric").exists():
        shutil.copytree(installation / ".fabric", directory / ".fabric")
    (directory / "eula.txt").write_text("eula=true\n")
    (directory / "config").mkdir()
    write_json(directory / "config/spatial_radio-server.json", {
        "maxActiveStations": 4, "maxStationsPerPlayer": 4, "maxEmittersPerPlayer": 32,
        "maxTotalEmitters": 64, "audibleRange": 24, "idleGraceSeconds": 0})
    (directory / "server.properties").write_text("\n".join([
        "server-ip=127.0.0.1", f"server-port={port}", "online-mode=false", "enforce-secure-profile=false",
        "gamemode=creative", "spawn-protection=0", "view-distance=5", "simulation-distance=5",
        "pause-when-empty-seconds=-1", "enable-rcon=false", "white-list=false", "enforce-whitelist=false",
        "level-type=minecraft:flat", "level-seed=18793", "level-name=world", ""]))
    mods = directory / "mods"
    mods.mkdir()
    for key in ("mod", "profileJar", "fabricApi"):
        shutil.copy2(launch[key], mods)


def measure(run, launch, codec, stations, repeat, stream_url, seconds, warmup):
    label = f"{codec}-{stations}-r{repeat}"
    directory = run / label
    directory.mkdir()
    server_directory = directory / "server"
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        port = listener.getsockname()[1]
    prepare_server(server_directory, launch, port)
    server_log = (server_directory / "console.log").open("w")
    server = subprocess.Popen([str(JAVA), *JVM_OPTIONS, "-Xmx1G", *profile_options(server_directory, codec),
                               "-cp", os.pathsep.join([str(server_directory / "fabric-server-launch.jar"), *launch["profileLibraries"]]),
                               "net.fabricmc.installer.ServerLauncher", "nogui"], cwd=server_directory,
                              stdin=subprocess.PIPE, stdout=server_log, stderr=subprocess.STDOUT, text=True)
    processes = [("server", server)]
    client = None

    def console(command):
        server.stdin.write(command + "\n")
        server.stdin.flush()

    try:
        wait_for("profile server startup", lambda: "Done (" in (server_directory / "console.log").read_text(), processes, timeout=150)
        client_directory = directory / "RadioTest1"
        client_launch = {**launch, "probe": launch["profileJar"],
                         "classpath": list(dict.fromkeys(launch["classpath"] + launch["profileLibraries"]))}
        client = Client(1, directory, client_launch, port, jvm_options=profile_options(client_directory, codec),
                        options={"maxFps": 60, "inactivityFpsLimit": '"minimized"'}, heap="1G")
        processes.append((client.name, client.process))
        wait_for("profile client join", lambda: client.read().get("connected"), processes, timeout=150)
        console("gamemode spectator @a")
        console("tp RadioTest1 5.5 101 3.5 90 0")
        wait_for("profile arena chunks", lambda: client.read().get("arenaLoaded"), processes)
        console("fill -4 100 -4 10 108 10 minecraft:air")
        console("fill -4 100 -4 10 100 10 minecraft:stone")
        for index in range(stations):
            console(f"setblock 2 101 {index * 2} spatial_radio:multiroom_speaker")
        console("gamemode creative @a")
        time.sleep(2)
        for index in range(stations):
            client.command("open", processes, pos=[2, 101, index * 2])
            name = f"Profile {index + 1}"
            panel = client.command("station", processes, name=name, url=f"{stream_url}/{index + 1}.aac", public=False)["panel"]
            station = next(row["id"] for row in panel["stations"] if row["name"] == name)
            client.command("configure", processes, station=station, enabled=True, volume=100)
            client.command("close", processes)
        wait_for("all profile radios audible", lambda: client.has_audio(stations, 0), processes)
        deadline = time.monotonic() + warmup
        while time.monotonic() < deadline:
            wait_for("live warmup", lambda: client.has_audio(stations, 0), processes)
            time.sleep(min(0.5, max(0, deadline - time.monotonic())))
        before = client.read()
        for process_directory in (server_directory, client.directory):
            write_json(process_directory / "profile-start.json", {"seconds": seconds, "label": label})
        wait_for("server measurement start", lambda: load_result(server_directory / "profile-started.json", label), processes)
        wait_for("client measurement start", lambda: load_result(client.directory / "profile-started.json", label), processes)
        server_result = wait_for("server measurement", lambda: load_result(server_directory / "profile-result.json", label), processes, timeout=seconds + 15)
        client_result = wait_for("client measurement", lambda: load_result(client.directory / "profile-result.json", label), processes, timeout=15)
        after = client.read()
        result = {"codec": codec, "stations": stations, "repeat": repeat, "label": label,
                  "server": server_result, "client": client_result, "audioBefore": before, "audioAfter": after}
        write_json(directory / "measurement.json", result)
        for process_directory, process in ((server_directory, server), (client.directory, client.process)):
            subprocess.run([str(JAVA.parent / "jcmd"), str(process.pid), "JFR.dump", "name=codec",
                            f"filename={process_directory / 'measurement.jfr'}"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, check=True, text=True)
        validate_window(server_result, client_result, before, after, codec, stations, seconds)
        print(f"PASS {label}: p99={client_result['frames']['p99Millis']:.3f} ms, client GC={client_result['gcMillis']} ms, server GC={server_result['gcMillis']} ms", flush=True)
        return result
    finally:
        if client:
            try:
                client.command("stop", processes)
            except (RuntimeError, TimeoutError, BrokenPipeError):
                pass
            stop_process(client.process)
            client.log.close()
        stop_process(server, "stop")
        server_log.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--aac", type=Path, default=ROOT / "build/codec-listening/profile.aac")
    parser.add_argument("--seconds", type=int, default=45)
    parser.add_argument("--warmup", type=int, default=20)
    parser.add_argument("--repeats", type=int, default=1)
    parser.add_argument("--scenario", choices=("native-1", "native-4", "concentus-1", "concentus-4"))
    parser.add_argument("--skip-build", action="store_true")
    args = parser.parse_args()
    if not 5 <= args.seconds <= 180 or args.warmup < 0 or args.repeats < 1:
        parser.error("Use seconds between 5 and 180, warmup >= 0 and repeats >= 1")
    if not JAVA.is_file():
        parser.error("Set JAVA_HOME to Java 25")
    if not args.skip_build:
        subprocess.run([str(ROOT / "gradlew"), ":fabric:prepareCodecProfile"], cwd=ROOT, check=True)
    launch = json.loads((ROOT / "fabric/build/codec-profile-launch.json").read_text())
    run = ROOT / "build/codec-profile/runs" / str(time.time_ns())
    run.mkdir(parents=True)
    print(f"Codec profile logs: {run}", flush=True)
    measurements = []
    write_json(run / "settings.json", {"seconds": args.seconds, "warmup": args.warmup, "repeats": args.repeats,
                                      "aac": str(args.aac.resolve()), "clientHeap": "1G", "serverHeap": "1G",
                                      "maxFps": 60, "vsync": False, "resolution": [640, 480]})
    with aac_stream(args.aac) as stream:
        for codec, stations, repeat in scenario_order(args.repeats):
            if args.scenario and args.scenario != f"{codec}-{stations}":
                continue
            measurements.append(measure(run, launch, codec, stations, repeat, stream, args.seconds, args.warmup))
            write_json(run / "results.json", measurements)


if __name__ == "__main__":
    main()
