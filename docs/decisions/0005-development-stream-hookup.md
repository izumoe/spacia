# 0005: Connect the prototypes with development commands

Status: integrated prototype; automated Fabric world smoke verified

Use `/spatialradio stream <url>` on the game server to start one operator-controlled stream anchored at the requesting player's position. The game connection carries a private bootstrap payload containing the UDP endpoint, native certificate fingerprint, station identifier and single-use capability. The client performs the moq-lite connection and Opus decoding on a worker; it never receives the upstream URL. `/spatialradio streamstop` cancels the stream.

The shared pipeline is HTTP MP3/AAC ingest, 48 kHz Opus encoding, moq-lite delivery, client decoding, stereo-to-mono downmix, bounded PCM and Minecraft's positional sound source. Server publication is paced against the media sample clock. Client reception has a bounded queue and starts playback after 500 ms of decoded PCM is available. Epoch changes reset decoding and discard queued PCM; duplicate or late sequence numbers are ignored.

Server control work is serialized outside the game thread. Pending starts have generation guards so a stop, replacement or shutdown cannot deliver a stale bootstrap. Disconnect, upstream EOF/error, explicit stopping and a five-minute command capability deadline revoke authorization and dispose the pipeline. Client world/player changes, disconnect and sound closure cancel playback. Development commands retain four server streams and one command source per client.

Gameplay station sharing, listener tracking, synchronized emitters and renewing leases are specified in [radio gameplay](0007-radio-gameplay.md) and [shared playback](0008-shared-speaker-playback.md). Media subscriptions use the game's authenticated identity; an offline or compromised game connection cannot supply an independently trusted certificate pin. Packaged Fabric clients pass playback against both dedicated-server loaders; NeoForge client pairs remain acceptance checks.

Evidence: the combined test fetches an actual local chunked HTTP MP3 response, encodes it, sends frames through native moq-lite, decodes them and checks the bounded PCM output. Separate tests exercise real UDP loss/delay and transport authorization. Both development clients and the NeoForge dedicated server start on macOS arm64. The artifact checker also loads Opus and starts a moq-lite endpoint in an independent JVM using only each distributable jar and its embedded dependencies.

The Fabric client game test now creates an integrated world and optionally runs the actual stream and streamstop commands against a public MP3 station. Live playback, wool blocking, reopening and music recovery pass with and without Sound Physics Remastered 1.5.4. This exercises the game-session bootstrap and native media path inside Minecraft; no UI automation is required.

Automatic media recovery obtains fresh credentials without restarting command ingest or extending its original five-minute deadline. Dedicated gameplay playback, forced media closure and player rejoining are covered by the [two-client harness](../testing-dedicated.md). Subjective listening, device changes, packaged NeoForge client playback, longer memory measurements and Linux/Windows execution remain acceptance gates. See [block occlusion](0006-block-occlusion.md) for the acoustics contract and test coverage.
