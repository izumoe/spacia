# Development changelog

## 0.1.0-beta.2 (Minecraft 26.1.2)

- Target Fabric and NeoForge on Minecraft 26.1.2 with Java 25; retain the existing radio, speaker and audio features.
- Adapt block registration, recipes, grilles, screens and sound hooks to the 26.1.2 APIs, with native game coverage.
- Reuse the game connection's resolved IP for audio so NeoForge's IPv6 preference cannot redirect playback to another address. Verify packaged NeoForge playback with a real client alongside two Fabric listeners.

## 0.1.0-beta.1 release preparation

- Apply EUPL 1.2 to the project and include the license and source location in both mod jars. Keep dependency licenses separate.
- Supply matching project sources, 406 pinned dependency source archives and full JVM/native notices alongside the installable jars and SHA-256 checksums.
- Document source-based rebuilds and native-library replacement; verify rebuilt AAC, MP3 and moq components on macOS arm64.
- Publish tagged beta releases only after Linux, Windows and macOS CI pass, with version and checksum checks before uploading assets.
- Keep fresh test-server installation logs inside the server directory so source packaging can require a clean checkout; report dirty paths when that check fails.

## Now playing and favourites

- Broadcast ICY track titles to listeners, including the current title when joining a playing station. Decode UTF-8 or legacy Latin-1 metadata without changing the audio stream.
- Briefly show the strongest audible station's track above the hotbar, in the selected-item name position. Give item names priority, fade the announcement and hide it when the radio cannot be heard.
- Add personal favourite stars to the existing station picker. Put favourites first within My stations or Public and save them locally.
- Cover metadata framing, sanitizing, lifecycle, packet limits, announcement timing and settings persistence with unit tests. Exercise real HTTP AAC through the broadcast and HUD, plus favourite controls and audible selection in native game tests.

## Radio controls and server settings

- Add a personal Radio slider to Minecraft's sound settings, saved locally and applied to existing sources. Muting radio restores background music without stopping shared playback.
- Show short playback status in the speaker screen, including buffering, recovery and mute.
- Add opt-in redstone power per speaker while preserving manual and linked power settings. Defer redstone checks until chunks finish loading to keep world reloads safe.
- Load `config/spatial_radio-server.json` at server startup on both loaders. Configure active stations, stations and emitters per player, total emitters, audible range and idle grace; synchronize range and station limits to clients.
- Share ingest admission between placed speakers and operator playback so both respect the server's station budget. Invalid configuration fields use defaults without rewriting the file.
- Cover persistence and selection limits with unit tests; exercise sound controls, actual levers, world reloads, startup settings and playback recovery in eleven native game checks.
- Verify configured range, personal mute, local redstone power and shared-station recovery with two clients on packaged Fabric and NeoForge servers, using live MP3 and redirected AAC streams.

## Hi-fi cabinets, grilles and wall aiming

- Add a black hi-fi tower with recessed drivers, a separate tweeter and floor spikes, craftable by upgrading a floorstanding speaker.
- Add removable fabric grilles for every radio and speaker, covering broad panels rather than individual drivers. Dye or mix colours in crafting; use to fit or swap a grille, and sneak with an empty hand to remove it.
- Preserve grille colours through saves, chunk updates and drops; keep fitting and removal restricted to the speaker owner.
- Aim wall speakers up or down in 22.5-degree steps, through placement or compact Up/Down controls. Models, collision and the audio beam follow the angle.
- Verify hi-fi/wall stereo playback, aiming, grille colour swaps and recovery with two clients on packaged Fabric and NeoForge servers, including redirected AAC streams.
- Check compound model geometry in CI and exercise crafting, permissions, persistence, rendering and tilted audio through native game tests.

## NeoForge player joins

- Fix spawn crashes when Fabric players join NeoForge by handling configuration handshakes on the server thread.
- Add real two-client joins and simultaneous reconnects to Linux CI, with server-side thread checks and retained logs.
- Install isolated NeoForge test servers automatically; verify AAC playback, stereo pairs and recovery on 26.3.0.1-beta and 26.3.0.118.

## Ingest cancellation

- Serialize HTTP shutdown and close the connection pool before cancelling a request, preventing concurrent cleanup from releasing a lease into a closing pool.
- Report cancelled opens as I/O failures and cover concurrent closes and cancellation during DNS checks with real HTTP tests.

## Stereo pairs and wall speakers

- Add Mono, Left and Right controls per speaker. Linked speakers retain their own channel and volume.
- Preserve stereo through the shared station decoder and playback clock; mono sources play at full level on either channel.
- Add a directional wall speaker with 16 aiming angles, solid wall support and a bookshelf-speaker-plus-iron recipe.
- Verify distinct left/right audio through AAC, Opus, moq and native sound channels; cover mounting, crafting, persistence and permissions in the game tests.
- Verify paired bookshelf/wall playback, channel changes, group power, reconnects and support removal with two clients on packaged Fabric and NeoForge servers.
- Disable vsync in isolated dedicated test profiles to avoid SDL's macOS display-link wait during startup.

## Shared server port

- Default dedicated-server audio to the configured Minecraft port number over UDP, alongside TCP gameplay. Keep the explicit audio-port override.
- Use a free loopback UDP port in singleplayer and test it without a forced port override.
- Verify shared-port playback and reconnects on packaged Fabric and NeoForge servers with two clients; document crafting unlocks and give commands.

## GitHub CI

- Skip Markdown-only pushes so copy edits do not rebuild jars or cancel an active artifact build.
- Upload installable Fabric and NeoForge jars as separate seven-day downloads after successful Linux checks.
- Build both loaders, run tests and verify packaged native loading on Linux x64, Windows x64 and macOS arm64.
- Run client game tests under Xvfb on Linux and retain test reports, screenshots and logs.
- Verify the first public repository run on all three platforms, including all five Linux game checks.

## AAC and automatic recovery

- Accept direct AAC/ADTS streams alongside MP3, including LC, HE-AAC and HE-AACv2.
- Check real decoded pitch and channels, reject malformed frames and implicit format changes, and retain bounded HTTP ingest and cancellation.
- Recover media connections with fresh game-session credentials and capped backoff while listeners remain eligible.
- Preserve shared station sessions and speaker definitions during media renewal; cancel obsolete recovery work on stop or world change.
- Correct ID3/CRC skipping through ICY metadata and count skipped metadata against upstream bandwidth limits.
- Complete failed ingest futures on native linkage errors and release their admission slots.
- Fix production NeoForge module discovery and native resource placement; retain the Java 25 library view and each codec's platform resources together.
- Add an isolated two-client harness and verify packaged Fabric/NeoForge dedicated playback, private/public stations, linked controls, media recovery and player rejoining.
- Include AAC dependency notices; release source/relinking and project licensing work remains.

## Radios and linked speakers

- Add a craftable radio, multiroom speaker, bookshelf speaker, floorstanding speaker and stand on both loaders.
- Support 16 placement angles, directional hi-fi playback and omnidirectional multiroom speakers.
- Save private/public stations, enforce ownership on the server and keep other owners' stream URLs out of picker packets.
- Link speakers with shared station and power while retaining each speaker's volume.
- Share server ingest and client decoding/playback clocks by station; late speakers join the same timeline.
- Stop listening outside range, renew active leases and release idle streams. Preserve separate readers for per-speaker muffling.
- Verify real game screens, persistence, crafting, drops, clone identities, all angles, 32 channels and live six-speaker playback.
- Fix cancelled ingest slot leaks, producer-closure cleanup, shutdown races and rapid retries under native source pressure.

## Block occlusion

- Muffle radio audio through ordinary blocks with a per-source low-pass filter and smooth transitions.
- Silence paths blocked by wool, including wool behind stone; openings and actual partial block shapes leak sound.
- Delegate environmental acoustics to optional Sound Physics Remastered while preserving wool silencing.
- Add real Minecraft geometry and PCM tests, plus an automated Fabric world check for walls, music recovery and source cleanup.
- Exercise live HTTP-to-moq-lite playback and wool blocking in the integrated world, with and without Sound Physics Remastered 1.5.4. Subjective listening remains a manual check.

## Music ducking

- Fade background music according to the loudest audible radio, down to 20% near a full-volume source.
- Restore normal music on silence, pause and world exit without changing saved volume settings.
- Verified envelope tests and both loader client startups; in-world listening remains a manual check.

## Audio and transport prototypes

- Added bounded PCM playback, smooth distance attenuation and a generated test tone on Fabric and NeoForge.
- Added secure public HTTP(S) MP3 ingest, ICY metadata stripping, 48 kHz normalization and 20 ms Opus packets.
- Added embedded moq-lite through pinned native bindings and a small Kotlin bridge, with certificate pinning and scoped, expiring capabilities.
- Connected the components with operator stream commands and loader-specific game-session bootstrap payloads.
- Added deterministic tests, an optional live-station smoke test, native artifact checks and Linux/Windows CI coverage.
- Verified the HTTP-to-decoded-PCM path over real moq-lite, packet-loss recovery, both client startups and NeoForge server startup on macOS arm64. Fabric startup also succeeds with Sound Physics Remastered.
- In-world listening and lifecycle QA, packaged loader installation, mixed-loader multiplayer, long-running resource measurements and other-platform execution remain unverified. This remains a prototype; radio gameplay and listener-driven sharing are next.

## Bootstrap

- Added a shared project and Fabric and NeoForge loader entry points for Minecraft 26.3 and Java 25.
- Added a Gradle wrapper and CI build.
- Built both loader jars with Java 25 and launched both development clients on macOS arm64.
- Started the NeoForge development server. The Fabric development server loaded the mod and stopped at the Minecraft EULA prompt; a full startup remains to be verified.
