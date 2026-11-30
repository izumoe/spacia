# Spatial Radio

Radios and speakers for Minecraft 26.3 on Fabric and NeoForge. Play MP3 or AAC internet radio from placed blocks, save stations and link speakers across rooms.

Includes a radio, multiroom speaker, bookshelf speaker, floorstanding speaker and a separate speaker stand.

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
## Use a radio

Craft a radio or speaker, or find it in Functional Blocks. Place it and right-click to choose a station, switch power or adjust volume. Add a station with its name and direct MP3 or AAC stream URL.

Pick up a note block to unlock the radio and speaker recipes; an iron ingot unlocks the stand. With cheats or operator permission, you can also use:

```text
/give @s spatial_radio:radio
/give @s spatial_radio:multiroom_speaker
/give @s spatial_radio:bookshelf_speaker
/give @s spatial_radio:floorstanding_speaker
/give @s spatial_radio:speaker_stand
```

Private stations can only be selected by their owner; public stations appear in everyone's picker. Nearby players can hear either. Station edits and radio controls belong to their owner, and settings save with the world.

Choose **Link speakers** to create or join a group. Station and power are shared; each speaker keeps its own volume. **Unlink** keeps its current settings.

Aim speakers while placing them, with 16 angles like player heads. Radios and hi-fi speakers are louder in front and quieter behind. Multiroom speakers spread sound evenly. Place a bookshelf speaker on a stand to raise it.

Audio fades over 48 blocks and follows Minecraft's Blocks and master volume settings. Background music fades down while a radio is audible and returns as it becomes silent; the saved Music slider stays unchanged.

Walls lower and muffle the radio. A solid wool barrier silences it, including wool behind other blocks. Openings and partial block shapes let sound through. Optional Sound Physics Remastered handles environmental acoustics when enabled; the wool rule still applies.

## Development commands

In a world with commands enabled:

```text
/radiotone start
/radiotone stop
/spatialradio stream https://icecast.radiofrance.fr/fip-midfi.mp3
/spatialradio streamstop
```

The tone and command stream anchor at your position. Stream commands require gamemaster permission and expire after roughly five minutes.

Dedicated servers use the Minecraft server's port number for audio too: gameplay uses TCP and radio uses UDP. Open or forward both protocols. For example, `server-port=35565` uses TCP and UDP 35565. `-Dspatialradio.port=...` overrides the audio port; `-Dspatialradio.host=...` sets an advertised host when it differs from the Minecraft connection host. Singleplayer chooses a free loopback UDP port automatically.

Gameplay shares one server ingest per saved station and one client subscription, decoder and playback clock per station. It supports four active gameplay stations, 32 nearby speakers per client and 64 total listener/speaker pairs. Streams idle for ten seconds before stopping; active gameplay leases renew automatically. Dropped media connections retry automatically while the station remains eligible. Direct public HTTP(S) MP3 and AAC/ADTS streams are supported, including AAC-LC, HE-AAC and HE-AACv2 with mono/stereo output at 8 to 48 kHz. Playlists, HLS, MP4 files and private-network streams are unsupported.

## Verification and limits

[GitHub CI](https://github.com/izumoe/spacia/actions/workflows/build.yml) builds both loaders, runs tests and checks packaged native loading on Linux x64, Windows x64 and macOS arm64. Linux also runs the client game tests under Xvfb. Test reports, game logs and screenshots are retained for seven days. Live-station tests remain opt-in.

The deterministic suite covers PCM behavior, codec round trips, HTTP restrictions and cancellation, real moq-lite authorization and packet loss, and the complete HTTP-to-decoded-PCM path. The optional `SPATIAL_RADIO_LIVE_SMOKE=true ./gradlew :common:test --tests '*LiveIngestTest' --rerun-tasks` fetches and encodes a short live stream and discards its output.

Run `./gradlew :fabric:runClientGameTest` for real world checks: station/group screens, ownership, saving and reopening, crafting, drops, all 16 angles, directional audio, 32 sound channels, wool and cleanup. `SPATIAL_RADIO_LIVE_SMOKE=true ./gradlew :fabric:runClientGameTest` also plays a live station through six linked speakers and checks pause recovery, exhausted sound-handle recovery and wool blocking. The game opens and closes automatically; its temporary worlds and screenshots live under `fabric/build/run/clientGameTest`. Completion checks reject interrupted runs.

Packaged Fabric and NeoForge dedicated servers pass local playback checks with two production Fabric clients on macOS arm64. These verify actual nonzero PCM, private/public stations, linked controls, forced media reconnect and player disconnect/rejoin. MP3, live AAC-LC and live HE-AAC paths pass. See [dedicated-server testing](docs/testing-dedicated.md) for reproduction and limits.

Both development clients start. Fabric world checks pass with and without Sound Physics Remastered 1.5.4, including the live stream path. Subjective listening, reload/device switching, packaged NeoForge client playback, remote hosting and long-running resource measurements remain unverified. The Fabric game-test launcher emits upstream development warnings, including unavailable Realms authentication. The moq-lite binding has no macOS Intel binary.

Shared Java code lives in `common`. A small Kotlin bridge wraps the coroutine-based moq-lite binding. Loader-specific hooks live in `fabric` and `neoforge`. See the [implementation plan](docs/implementation-plan.md), [gameplay decisions](docs/decisions/0007-radio-gameplay.md) and [playback decisions](docs/decisions/0008-shared-speaker-playback.md).

The project license has not been chosen. Dependency licenses and packaging limits are recorded in the decision documents. AAC dependency notices are included in `META-INF/licenses/spatial-radio-aac`; release distribution still needs the required corresponding source and relinking materials, plus the project's license and remaining dependency notices.
