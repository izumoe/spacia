# 0008: One station timeline, independent speaker readers

Status: implemented prototype

The client has one moq-lite subscription and Opus decoder per station. Received timestamps feed a bounded mono PCM timeline of 72,000 samples. Every speaker reads through its own cursor and filter, so wool and local volume affect only that emitter. Closing one cursor leaves the station and other readers alive. The server sends station credentials separately from speaker positions, volume and direction; entering another room needs no extra station connection.

Playback arms after 24,000 samples, or 500 ms. The first actual sound-thread read anchors a monotonic 48 kHz clock. Later readers start at that clock's current sample, independently of samples already prefetched for another channel. Sparse packet gaps retain their media offsets. Epoch changes, overwritten history and underruns invalidate all readers and rebuffer the station. Resuming a paused game also re-buffers all channels together to avoid inheriting a clock offset from native pause timing. Hardware phase, device changes and long-running drift still need listening measurements.

Direction is a 16-step horizontal beam, with -1 for omnidirectional playback. Gain stays full within 60 degrees, falls smoothly to 15% by 120 degrees and remains at that level behind the cabinet. It multiplies distance and local volume before Minecraft's positional panning. This approximates a broad speaker cone; it does not model frequency-dependent cabinet radiation. Output remains mono per speaker.

Minecraft normally limits its streaming source pool to at most eight handles. Radio channels use the ordinary static handle budget while retaining streaming PCM attachment and the existing 100 ms buffers. A narrowly scoped SoundEngine mixin changes pool selection only for PcmSound; vanilla streaming sources keep their pool. Failed speaker allocations retry at most once a second, and a failed reader never closes the shared station.

Deterministic tests cover late joins after prefetch, media gaps, bounded overflow, epoch resets, pause clocks, reader independence, all beam angles and real Opus timestamps. Actual Fabric tests check directional and omnidirectional channels, 32 simultaneous sources, and live six-speaker playback. The opt-in live journey also exhausts real native handles, verifies retry cadence and recovery, pauses/resumes the group, blocks it with wool and travels to the Nether and back while a development stream coexists. Game tests emit completion markers; interrupted runs fail even when the client exits with status zero. Tests use an ephemeral media port to isolate them from running development clients.

Media renewal and automatic reconnect retain the station session and emitter definitions while rebuffering PCM with fresh credentials; see [transport recovery](0004-transport.md). Packaged dedicated tests require a new native connection and fresh PCM after forced closure.

Remaining limits include cross-client hardware synchronization, stereo speaker roles, other-platform execution, packaged NeoForge client acoustics and subjective Sound Physics quality. Shared playback clocks establish the client behavior; they do not replace an ear pass.
