# Spatial Radio

A Minecraft 26.3 prototype for Fabric and NeoForge. The server fetches a public MP3 stream, transcodes it to Opus and delivers it through embedded moq-lite. The client decodes the stream on a worker and supplies mono PCM to a stationary Minecraft sound source.

The audio and transport components are connected through development commands. Radio blocks, configuration screens, station sharing and listener-driven activation are later milestones.

## Build and run

Install a Java 25 JDK and set `JAVA_HOME` to it:

```sh
./gradlew build
python3 scripts/verify_artifacts.py
./gradlew :fabric:runClient
# or
./gradlew :neoforge:runClient
```

Loader jars are written to `fabric/build/libs` and `neoforge/build/libs`. The artifact check verifies dependency discovery and runs Opus and moq-lite native loading using only the packaged jars.

Run the corresponding `runServer` task for a dedicated development server. Fabric requires accepting Minecraft's EULA in `fabric/runs/server/eula.txt` before it will start.
## Try the prototype

In a world with commands enabled:

```text
/radiotone start
/radiotone stop
/spatialradio stream https://icecast.radiofrance.fr/fip-midfi.mp3
/spatialradio streamstop
```

The tone and stream each anchor at your position when started. Walk away to test the fade over 48 blocks. The stream commands require gamemaster permission, and volume follows Minecraft's Blocks and master volume settings. Background music fades down while a radio is audible and returns as you move away or stop playback; the saved Music slider stays unchanged.

Walls lower and muffle the radio. A solid wool barrier silences it, including wool behind other blocks. Openings and partial block shapes let sound through. Changes fade smoothly as you move or edit the wall. Optional Sound Physics Remastered handles environmental acoustics when enabled; the wool rule still applies.

The server opens UDP port 25566 when the first stream starts. Dedicated-server clients need access to that UDP port. `-Dspatialradio.port=...` changes the port; `-Dspatialradio.host=...` sets an advertised host when it differs from the Minecraft connection host. Singleplayer binds the relay to loopback.

Each player can start one stream, with four active streams per server. A development session expires after roughly five minutes; run the stream command again for a fresh capability. There is no automatic media reconnect yet. Only direct public HTTP(S) MP3 streams are accepted; playlists, HLS and private-network streams are unsupported.

## Verification and limits

The deterministic suite covers PCM behavior, codec round trips, HTTP restrictions and cancellation, real moq-lite authorization and packet loss, and the complete HTTP-to-decoded-PCM path. The optional `SPATIAL_RADIO_LIVE_SMOKE=true ./gradlew :common:test --tests '*LiveIngestTest' --rerun-tasks` fetches and encodes a short live stream and discards its output.

Run `./gradlew :fabric:runClientGameTest` to create an integrated world, play a tone through Minecraft's sound engine, build wool and stone walls, remove them, and check occlusion, music recovery and sound cleanup. `SPATIAL_RADIO_LIVE_SMOKE=true ./gradlew :fabric:runClientGameTest` also exercises the actual stream command with the public station above, including wool blocking and playback recovery. The game opens and closes automatically; its temporary world and screenshot live under `fabric/build/run/clientGameTest`.

Both development clients and the NeoForge dedicated server start on macOS arm64. Fabric world checks pass with and without Sound Physics Remastered 1.5.4, including the live stream path. Tests verify block geometry and filtered PCM, but subjective listening, reload/device switching, NeoForge world acoustics, packaged loader installation and mixed-loader multiplayer still need manual checks. The Fabric game-test launcher emits upstream development warnings, including unavailable Realms authentication. Linux and Windows execution is configured in CI but has not been run from this workspace. The moq-lite binding has no macOS Intel binary.

Shared Java code lives in `common`. A small Kotlin bridge wraps the coroutine-based moq-lite binding. Loader-specific hooks live in `fabric` and `neoforge`. See the [implementation plan](docs/implementation-plan.md) and [architecture decisions](docs/decisions/0001-multiloader.md).

The project license has not been chosen. Dependency licenses and packaging limits are recorded in the decision documents; release distribution needs a separate license and notices pass.
