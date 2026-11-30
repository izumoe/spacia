# Minecraft Spatial Radio — Technical Implementation Plan

**Document status:** Initial implementation specification  
**Target:** Minecraft Java Edition 26.3 / Fabric  
**Language:** Java 25  
**Architecture:** Client/server Fabric mod with integrated QUIC-based audio distribution  
**Version:** Planning draft 1.0  
**Date:** November 29, 2026

Implementation now includes Fabric and NeoForge radio/speaker blocks, saved private/public stations, linked groups, listener-driven MP3/AAC ingest, automatic media recovery, shared client playback clocks and directional 16-angle speakers. Packaged dedicated servers for both loaders pass playback with two Fabric clients. The roadmap below remains the full target specification. See the [current behavior and verification](../README.md) and [gameplay decisions](decisions/0007-radio-gameplay.md) for implemented scope and remaining acceptance checks.

---

# 1. Project Overview

## 1.1 Vision

Build a standalone Minecraft mod that allows players to place radios in the world, configure arbitrary internet radio streams, and hear those streams as spatially positioned audio.

Audio should behave naturally within Minecraft's world, fading gradually with distance and supporting multiple radios playing the same station.

The system must operate independently of Simple Voice Chat.

Instead of using a voice chat mod to transport audio, the Minecraft server will fetch internet streams, decode and transcode them into Opus, and distribute them to nearby players using an integrated QUIC-based media transport.

The client will decode the received audio and render it through a positional audio system.

The architecture should eventually support other audio devices, such as speakers, headphones, PA systems, and transmitters, without redesigning the streaming pipeline.

## 1.2 Primary goals

1. Provide reliable playback of internet radio stations inside Minecraft.
2. Support arbitrary user-supplied streaming URLs.
3. Perform all upstream internet audio fetching on the server.
4. Distribute audio efficiently using QUIC/MoQ.
5. Ensure each unique station is fetched and encoded only once per server.
6. Support multiple radios playing a shared, synchronised stream.
7. Play audio spatially with natural distance attenuation.
8. Only activate streaming infrastructure when players are within listening range.
9. Work independently of Simple Voice Chat.
10. Allow optional integration with Sound Physics Remastered.
11. Keep audio processing off Minecraft's main game threads.
12. Make the streaming engine reusable for future devices.

## 1.3 Non-goals for v0.1

The initial version will not attempt to implement:

- Real-world RF propagation or frequency simulation.
- A complete replacement for Minecraft's sound engine.
- A replacement for Simple Voice Chat.
- Voice broadcasting or microphone input.
- Complex speaker wiring networks.
- Full environmental acoustics simulation.
- User-hosted public MoQ relay networks.
- Recording, archiving, or rebroadcast history.
- Support for every possible internet media format.
- Perfect sample-accurate synchronisation across physically separate computers.

These are either future features or outside the intended scope.

---

# 2. Technology Stack

| Component | Proposed technology |
|---|---|
| Minecraft | Java Edition 26.3 |
| Loader | Fabric |
| Language | Java 25 |
| Build system | Gradle 9.6 / Fabric Loom 1.17 |
| Mod networking | Minecraft/Fabric custom payloads |
| Audio transport | QUIC with MoQT preferred |
| Audio codec | Opus |
| Radio ingest | HTTP/HTTPS streaming |
| Initial input format | MP3 |
| Optional input formats | AAC, Ogg, HLS |
| Audio playback | OpenAL using Minecraft's active audio context |
| Acoustics | Optional Sound Physics Remastered integration |
| Configuration | TOML or JSON |
| Permissions | Vanilla permissions with optional permission API integration |

**Important:** Exact dependency versions must be validated against the current Fabric 26.3 development environment before implementation.

Do not invent or hardcode unverified library coordinates.

## 2.1 QUIC implementation selection

Evaluate an actively maintained QUIC implementation suitable for embedding in a JVM-based Minecraft server and client.

Selection criteria:

- Java 25 compatibility.
- Linux and Windows support, with macOS desirable.
- Reliable packaging inside a Fabric mod.
- Acceptable native dependency requirements.
- TLS 1.3 support.
- Streaming and congestion control support.
- Support for the chosen MoQT protocol revision.
- Clean shutdown and connection cancellation.
- Reasonable memory and CPU requirements.

Prefer an established protocol library over implementing QUIC or MoQT from scratch.

A Rust/native implementation accessed through a controlled Java binding is acceptable if a suitable JVM implementation is unavailable.

**Decision gate:** Implement a standalone QUIC/MoQ client/server interoperability prototype before integrating transport into Minecraft.

If a compliant MoQT implementation cannot be embedded reliably, provide a temporary QUIC transport adapter with the same application-level interface. Document that adapter as proprietary rather than MoQT-compliant.

Do not silently implement a custom protocol and call it MoQT.

---

# 3. System Architecture

## 3.1 High-level architecture

```mermaid
flowchart TD
    A["Radio Block Entity"] --> B["Listener Tracker"]
    B --> C["Station Manager"]

    C --> D["HTTP Ingest"]
    D --> E["Audio Decoder"]
    E --> F["Opus Encoder"]
    F --> G["Integrated MoQ Publisher / Relay"]

    G --> H["Authenticated Client"]

    H --> I["Opus Decoder"]
    I --> J["Shared PCM Timeline"]
    J --> K["Spatial Audio Emitters"]
    K --> L["Minecraft Audio Output"]

    C --> M["Station State"]
    M --> H
```

The server is authoritative over radio configuration, station lifecycle, subscriptions, and listener eligibility.

Clients are responsible for decoding and rendering audio, not fetching original radio URLs.

## 3.2 Separation of responsibilities

### Minecraft gameplay layer

Responsible for:

- Radio blocks and block entities.
- Player interaction.
- Configuration GUI.
- Persistent station selection.
- Radio position and dimension.
- Redstone power state.
- Listener range detection.
- Ownership and permissions.

### Server audio layer

Responsible for:

- Station identity.
- Active station tracking.
- URL validation.
- HTTP fetching.
- Media decoding.
- Audio transcoding.
- Opus encoding.
- Stream lifecycle.
- Shared station timelines.
- Error recovery.

### Transport layer

Responsible for:

- QUIC connectivity.
- Session authentication.
- Station subscriptions.
- Audio packet delivery.
- Flow control.
- Congestion handling.
- Connection management.

### Client audio layer

Responsible for:

- Receiving Opus audio.
- Jitter buffering.
- Timestamp-based playback.
- Audio decoding.
- PCM distribution.
- Positional sound emitters.
- Volume attenuation.
- Resource management.

None of these layers should depend directly on the implementation details of another layer beyond clearly defined interfaces.

---

# 4. Project Structure

Recommended initial module structure:

```text
spatial-radio/
├── common/
│   ├── radio/
│   ├── station/
│   ├── protocol/
│   ├── config/
│   └── security/
│
├── server/
│   ├── listener/
│   ├── station/
│   ├── ingest/
│   ├── decoder/
│   ├── encoder/
│   ├── transport/
│   └── lifecycle/
│
├── client/
│   ├── transport/
│   ├── decoder/
│   ├── buffer/
│   ├── audio/
│   ├── spatial/
│   └── gui/
│
├── fabric/
│   ├── block/
│   ├── blockentity/
│   ├── networking/
│   ├── registration/
│   └── integration/
│
└── tests/
    ├── unit/
    ├── integration/
    ├── transport/
    └── performance/
```

This is a logical structure, not a strict requirement for separate Gradle modules.

For an initial implementation, a single Fabric project with clear Java package boundaries is acceptable.

Only introduce multiple build modules when they provide a measurable development or testing benefit.

---

# 5. Radio Block System

## 5.1 RadioBlock

Implement a custom Minecraft block representing a functional radio.

Initial functionality:

- Placeable in the world.
- Breakable using normal Minecraft mechanics.
- Right-click interaction.
- Configurable internet stream URL.
- Power toggle.
- Volume adjustment.
- Redstone control.
- Visual powered state.
- Persistent configuration.

Rendering may initially use a simple custom block model.

A complex animated model is not required for v0.1.

## 5.2 RadioBlockEntity

The block entity stores persistent gameplay state.

Suggested fields:

```java
public final class RadioState {
    private String streamUrl;
    private float volume;
    private boolean enabled;
    private boolean redstoneControlled;
    private UUID owner;
}
```

This is conceptual code, not a requirement to use this exact class definition.

Minecraft position and dimension are provided through the block entity and world context.

The server may maintain additional transient state, such as:

- Current station identifier.
- Active listener count.
- Stream status.
- Error information.

Transient runtime state should not automatically be persisted to disk.

## 5.3 Block entity responsibilities

The block entity should:

1. Store configuration.
2. Validate player interaction requests.
3. Persist changes.
4. Register or unregister itself with the server radio registry.
5. Notify the registry when its station or enabled state changes.

The block entity must not:

- Fetch internet streams.
- Decode audio.
- Create Opus encoders.
- Manage QUIC connections.
- Block the Minecraft server tick thread.

## 5.4 Persistence

Persist:

- Station URL or canonical station reference.
- Volume.
- Enabled state.
- Redstone configuration.
- Ownership, if enabled.

Do not persist:

- Open sockets.
- Audio buffers.
- Decoder state.
- Active subscriptions.
- QUIC session identifiers.

On world loading, radios should be registered as available but remain dormant until an eligible listener is detected.

On chunk unloading, unregister the radio and reconcile affected subscriptions.

---

# 6. Station Registry

## 6.1 Station identity

A station represents one unique upstream internet audio source.

Multiple radios may refer to the same station.

The station manager should deduplicate upstream connections and encoding work.

Example:

```text
Station: example-radio

Upstream HTTP connections: 1
Audio decoders:            1
Opus encoders:             1

Active radios:             12
Subscribed players:        8
```

Each player receives one copy of the station audio, regardless of how many nearby radios are tuned to it.

## 6.2 Canonical station keys

Use a deterministic station identity derived from a validated, canonical URL.

Canonicalisation should be conservative.

Do not merge URLs merely because they have similar hostnames or paths. Query parameters may identify different streams or carry access tokens.

Avoid exposing sensitive URL query parameters in logs, public status messages, or protocol identifiers.

A stable opaque identifier can be derived internally.

## 6.3 Station states

Recommended state machine:

```text
DORMANT
CONNECTING
BUFFERING
PLAYING
RECONNECTING
IDLE_GRACE
FAILED
STOPPING
```

The manager should own all transitions.

Block entities should only receive the resulting public station state.

## 6.4 Station sharing

All radios tuned to one station share:

- HTTP ingest.
- Decoder.
- Encoder.
- Encoded audio timeline.
- Stream sequence identifiers.

They do not share:

- Position.
- Dimension.
- Volume.
- Powered state.
- Individual listener range.
- Spatial emitter state.

---

# 7. Listener Detection

## 7.1 Core requirement

**No eligible listeners means no active upstream streaming pipeline after the configured idle grace period.**

This is fundamental to the mod's efficiency.

A radio that is powered on but has no nearby listeners remains logically active without consuming ongoing internet streaming bandwidth.

## 7.2 Listener tracking

Introduce a server-side `ListenerTracker`.

It should periodically determine which players are close enough to hear each radio.

Recommended initial settings:

| Setting | Initial value |
|---|---|
| Audible radius | 48 blocks |
| Subscription entry radius | 50 blocks |
| Subscription exit radius | 54 blocks |
| Evaluation interval | 5 ticks |
| Station idle grace | 10 seconds |

These are tunable starting values, not final acoustic constants.

The larger subscription radius allows buffering before the player enters the fully audible region.

The separate exit radius creates hysteresis, preventing repeated subscription changes at the boundary.

## 7.3 Listener eligibility

A listener is eligible when:

- The player is connected.
- The radio is enabled.
- The radio exists in a loaded world region.
- The player is in the same dimension.
- The player is inside the subscription range.
- The station is permitted and valid.
- The player's audio session is available.

Spectator behaviour should be configurable later.

## 7.4 Performance

Avoid scanning every block entity against every player on every tick.

Use Minecraft's existing world and chunk structures, or an explicit spatial index.

Suggested approach:

1. Maintain registered radios grouped by dimension.
2. Index radio positions spatially.
3. Query nearby radios for each player.
4. Reconcile listener membership.
5. Compute the station subscription set for each player.
6. Apply only changes since the previous evaluation.

For an initial implementation, simple spatial partitioning is sufficient.

## 7.5 Subscription reconciliation

Maintain two relationships:

```text
Radio -> Set<Player>

Player -> Set<Station>
```

The second relationship must be deduplicated.

If one player can hear five radios tuned to one station, that player should require one station subscription.

If they leave four radios' range but remain near the fifth, their station subscription must continue uninterrupted.

---

# 8. Stream Lifecycle Management

## 8.1 Lifecycle

```mermaid
flowchart TD
    A["Station dormant"] --> B{"Listener appears?"}
    B -->|No| A
    B -->|Yes| C["Start ingest"]
    C --> D["Decode and encode"]
    D --> E["Publish audio"]
    E --> F{"Listeners remain?"}
    F -->|Yes| E
    F -->|No| G["Idle grace"]
    G --> H{"Listener returns?"}
    H -->|Yes| E
    H -->|No| I["Stop pipeline"]
    I --> A
```

## 8.2 Starting a stream

When a station transitions from zero to one eligible listener:

1. Validate the station URL.
2. Resolve the target securely.
3. Establish the HTTP connection.
4. Inspect headers and stream format.
5. Initialise the decoder.
6. Initialise the Opus encoder.
7. Begin buffering audio.
8. Establish the media timeline.
9. Publish encoded audio to the relay.
10. Notify eligible clients when usable audio is available.

Every potentially blocking step must execute outside the server tick thread.

## 8.3 Stopping a stream

When the final listener leaves:

1. Enter `IDLE_GRACE`.
2. Continue the existing pipeline temporarily.
3. Cancel shutdown if a listener returns.
4. Otherwise stop receiving upstream audio.
5. Flush or cancel decoder and encoder work.
6. Close transport publication resources.
7. Release memory and native handles.
8. Return to `DORMANT`.

The idle grace period intentionally permits temporary continued activity.

After it expires, there should be no ongoing upstream fetch, transcoding, or publication for that station.

## 8.4 Reference counting

Station lifecycle should be based on effective listeners, not the number of radios.

Avoid relying solely on mutable integer counters.

Maintain an authoritative listener/subscription set and derive counts from it to prevent mismatched increment/decrement operations.

## 8.5 Failure handling

Implement recovery for:

- DNS failures.
- Connection timeouts.
- HTTP failures.
- Invalid stream data.
- Decoder errors.
- Encoder failures.
- Upstream stream termination.
- Transport failures.

Use capped exponential backoff with jitter.

Example sequence:

```text
1 second
2 seconds
4 seconds
8 seconds
16 seconds
30 seconds
```

The actual delay should contain random jitter.

After repeated failures, enter a temporary failed or cooldown state rather than retrying indefinitely at a high frequency.

---

# 9. HTTP Audio Ingest

## 9.1 Supported input

Initial support:

- HTTP MP3 streams.
- HTTPS MP3 streams.
- Common continuous internet radio responses.
- ICY-style metadata where practical.

Future support:

- AAC.
- Ogg/Vorbis.
- Opus streams.
- HLS.
- Additional streaming containers.

Do not attempt to implement all formats in the first milestone.

## 9.2 Streaming behaviour

The ingest system must handle continuously arriving data.

It should not attempt to download an entire audio file before playback.

Use bounded buffers and asynchronous I/O or dedicated worker threads.

Handle:

- Chunked transfer encoding.
- Long-lived responses.
- Unknown content lengths.
- Metadata interleaving.
- Connection interruptions.

## 9.3 Stream metadata

Where available, extract:

- Station name.
- Stream title.
- Artist/title metadata.
- Bitrate.
- Audio format.

Treat metadata as untrusted text.

Do not let metadata affect gameplay or run commands.

Limit string lengths and sanitise displayed text.

## 9.4 Stream deduplication

Only one upstream connection should exist per active canonical station.

Use appropriate lifecycle synchronisation to prevent two players entering range simultaneously from triggering duplicate connections.

---

# 10. Audio Decoding and Encoding

## 10.1 Server processing

The server-side pipeline is:

```text
HTTP bytes
    |
    v
Input demux / parser
    |
    v
Audio decoder
    |
    v
Normalised PCM
    |
    v
Opus encoder
    |
    v
Timestamped audio frames
```

## 10.2 Audio format

Recommended initial internal audio format:

- 48 kHz sample rate.
- Stereo where supported.
- Floating-point or signed PCM internally.
- Opus output.
- 20 ms Opus frames.

Suggested starting encoder bitrate: 64–96 kbps per station.

Use configurable bitrate settings, subject to sensible server-wide limits.

Stereo should be preserved through ingest and encoding where appropriate.

For positional output, however, initial playback should support converting to mono or spatialising a mono downmix.

**Important:** Conventional OpenAL positional sources generally expect mono audio. Do not assume attaching stereo PCM to an OpenAL source produces correct 3D positioning.

Preserve the option for later stereo spatialisation using a dedicated processing strategy.

## 10.3 Threading

Audio decoding and encoding must not execute on:

- Minecraft server tick thread.
- Minecraft client render thread.
- Minecraft client main thread.

Use dedicated workers with bounded queues.

Avoid creating one unrestricted thread per radio.

Share workers and pipelines per station.

## 10.4 Native resources

If native codecs are used:

- Package binaries per supported platform.
- Validate architecture compatibility.
- Release handles deterministically.
- Handle failed initialisation.
- Prevent native memory leaks.
- Avoid extracting executable libraries to unsafe locations.

---

# 11. QUIC / MoQ Transport

## 11.1 General model

The integrated server component acts as a media publisher and, where appropriate, a local relay.

Clients subscribe to station tracks.

The media system must be independent of Minecraft's normal custom payload networking.

Minecraft networking remains responsible for game state, radio configuration, session bootstrap and relevant audio control metadata.

QUIC handles continuous audio delivery.

## 11.2 Transport abstraction

Define an interface that separates the rest of the mod from the particular MoQ library.

Conceptual interface:

```java
public interface AudioTransport {

    void start();

    void stop();

    void publish(
        StationId station,
        EncodedAudioFrame frame
    );

    void closeStation(StationId station);
}
```

Client and server transport interfaces may be separate.

Additional implementation methods will be required for authentication, subscription management and connection status.

Do not model transport delivery directly inside block entity classes.

## 11.3 Frame metadata

Each encoded frame should be associated with:

- Station identifier.
- Publication epoch or stream generation identifier.
- Monotonic sequence number.
- Media presentation timestamp.
- Duration.
- Codec configuration identity.
- Encoded payload.

The exact wire mapping must follow the selected MoQ streaming format and protocol implementation.

Avoid inventing custom MoQT object semantics unless explicitly documented as an extension.

## 11.4 Stream generations

Every restart of an upstream station pipeline should generate a new publication epoch.

This allows clients to distinguish:

- New audio sessions.
- Old packets arriving late.
- Decoder resets.
- Timeline discontinuities.

A new generation must reset the appropriate decoder and jitter-buffer state.

## 11.5 Reliability and latency

Prioritise continuity and bounded latency over recovering every missing audio frame.

Do not allow old audio to accumulate indefinitely during network congestion.

Investigate:

- QUIC streams.
- QUIC datagrams.
- MoQ object delivery modes.
- Deadlines and partial reliability.
- Subscriber backpressure.

The exact delivery mode should be selected based on actual loss and latency testing.

## 11.6 Network configuration

The integrated relay should expose:

```text
enabled = true
bind_address = "0.0.0.0"
udp_port = configurable
advertised_host = configurable
advertised_port = configurable
```

Exact configuration syntax can be decided during implementation.

The relay should start and stop alongside the Minecraft server.

It must not require an independently managed external service.

Remote clients need a reachable UDP endpoint. Normal Minecraft TCP port forwarding does not automatically expose the QUIC UDP listener.

## 11.7 Integrated server support

Singleplayer must be considered explicitly.

Since singleplayer runs an integrated Minecraft server, choose either:

- The same local QUIC media path as multiplayer.
- A controlled in-process transport adapter.

The implementation must not require public internet port forwarding for singleplayer use.

---

# 12. Authentication and Connection Security

## 12.1 Authentication principle

The normal Minecraft session establishes player identity.

The audio system should use that authenticated game session to authorise access to the media transport.

Do not introduce a separate login system.

## 12.2 Session bootstrap

Recommended sequence:

1. Player connects to Minecraft.
2. Server identifies the authenticated player session.
3. Server generates a short-lived audio capability token.
4. Server transmits relay connection information over the Minecraft connection.
5. Client establishes a QUIC connection using TLS 1.3.
6. Client presents its capability token through the selected transport authentication mechanism.
7. Server validates the token.
8. Connection becomes associated with the Minecraft player session.
9. Server authorises station subscriptions based on listener eligibility.

Tokens should be generated using a cryptographically secure random source or a properly authenticated token scheme.

## 12.3 Token requirements

Tokens must be:

- Short-lived.
- Bound to the intended server.
- Bound to one authenticated Minecraft player session.
- Revocable on disconnect.
- Resistant to replay.
- Unpredictable.
- Excluded from logs.

Token expiry and renewal should be supported.

Do not use Minecraft usernames as authentication secrets.

## 12.4 TLS trust

The implementer must specify a real certificate validation strategy.

Possible approaches include:

- A trusted certificate for a configured relay hostname.
- Certificate or public-key pinning bootstrapped securely through the authenticated Minecraft connection.

Do not disable TLS verification.

The game connection itself must provide a trustworthy bootstrap for the chosen threat model. An unauthenticated or compromised Minecraft connection cannot establish an independently trustworthy relay identity merely by sending a certificate fingerprint.

## 12.5 Subscription enforcement

The server must independently verify every requested station subscription.

Do not trust a client-provided station ID simply because the client supplies a valid token.

The authorised station set should be derived from the server-side listener tracker.

When the player moves out of range, the server must revoke the corresponding subscription.

---

# 13. URL Security

## 13.1 Arbitrary URLs

Players may configure arbitrary public HTTP/HTTPS internet radio URLs by default.

A permission system can restrict this capability later.

However, server-side URL validation is mandatory from the first version.

## 13.2 SSRF protection

The server must reject connections to restricted destinations by default.

This includes:

- Loopback addresses.
- Private network addresses.
- Link-local addresses.
- Cloud metadata endpoints.
- Unspecified and multicast addresses.
- IPv4-mapped or equivalent restricted IPv6 addresses.
- Other non-public or special-purpose ranges according to policy.

Validate every resolved address.

DNS validation must not rely exclusively on an initial hostname check.

Prevent DNS rebinding and time-of-check/time-of-use problems by ensuring that the address actually connected to remains allowed.

## 13.3 Redirect policy

For redirects:

1. Limit redirect depth.
2. Validate the target scheme.
3. Resolve and validate the new destination.
4. Reapply all connection restrictions.
5. Prevent redirects to blocked networks.
6. Prevent protocol changes to unsupported schemes.

## 13.4 Resource limits

Implement limits for:

- Maximum simultaneous active stations.
- Maximum streams created per player.
- Connection timeout.
- HTTP header size.
- Metadata size.
- Upstream bandwidth.
- Decoder memory.
- Audio buffer memory.
- Redirect count.
- Failed connection attempts.
- Maximum stream bitrate.
- CPU consumption where practical.

The server should reject excess work gracefully rather than exhausting resources.

## 13.5 Permissions

Initial conceptual permissions:

```text
radio.use
radio.configure
radio.custom_url
radio.admin
```

Default behaviour:

- Everyone may use and configure permitted radios.
- Custom URLs are enabled by default for ordinary players, subject to server configuration.
- Administrative operations require elevated privileges.

Use vanilla permission levels as a fallback.

Expose integration points for permission systems without requiring one.

---

# 14. Client Audio Engine

## 14.1 Client responsibilities

The client should:

1. Connect to the integrated relay.
2. Authenticate.
3. Receive authorised station subscriptions.
4. Buffer Opus frames.
5. Decode them to PCM.
6. Maintain shared station timelines.
7. Create positional emitters for nearby radios.
8. Feed appropriate PCM into the audio backend.
9. Remove emitters when no longer needed.
10. Release unused decoders and buffers.

## 14.2 Shared station decoder

Each client should decode a station once.

Example:

```text
Station A
    |
    v
Opus Decoder
    |
    v
Shared PCM Timeline
    |
    +---- Radio 1
    |
    +---- Radio 2
    |
    +---- Radio 3
```

Multiple radios tuned to the same station must share the same decoded content.

The resulting audio can then be spatialised independently for each emitter.

## 14.3 PCM buffer model

Use a bounded time-indexed PCM buffer.

Each emitter should read from the appropriate point in the shared station timeline.

Buffer entries may be released once no active emitter needs them.

Memory growth must be bounded even if a client stops consuming audio.

## 14.4 Jitter buffering

Provide a configurable jitter buffer.

Recommended initial target:

- 300–500 ms for stable playback.
- Adaptive expansion under moderate jitter.
- Bounded maximum latency.

Distinguish between:

- Initial buffering.
- Temporary network jitter.
- Sustained packet loss.
- Upstream interruption.
- Station restart.

A brief silence or controlled rebuffer is preferable to indefinitely falling behind live audio.

## 14.5 Decoder lifecycle

A decoder is created when the station becomes subscribed and usable.

It should be disposed when:

- The player no longer needs the station.
- The server revokes the subscription.
- The player disconnects.
- The station enters an unrecoverable failure state.
- The world changes and the station is no longer relevant.

---

# 15. Spatial Audio

## 15.1 Positional playback

Each radio is represented as an audio emitter at a world position.

Emitter parameters:

- Dimension.
- Position.
- Base volume.
- Audible radius.
- Attenuation model.
- Active station.
- Optional orientation for future directional speakers.

## 15.2 Distance attenuation

Use a smooth falloff curve.

An initial candidate is smoothstep-based attenuation.

For distance `d` and attenuation range `R`:

```text
t = clamp(d / R, 0, 1)

volume = 1 - (3t² - 2t³)
```

This is a proposed initial curve, not a claim that it perfectly models real-world sound propagation.

The implementer should compare it with inverse-distance or inverse-square-inspired alternatives and evaluate by listening.

The final design should avoid abrupt changes near the listening boundary.

## 15.3 Fade behaviour

When a player approaches:

- Audio should begin quietly.
- Volume should increase smoothly.
- No sudden full-volume pop should occur.

When moving away:

- Audio should become progressively quieter.
- Playback should fade into silence.
- Subscription removal should occur only after the client has left the configured range.

## 15.4 Source updates

Audio position should remain stable for stationary radios.

Listener position and orientation should follow Minecraft's listener state.

Do not update OpenAL source properties unnecessarily when nothing has changed.

## 15.5 OpenAL integration

Prefer using Minecraft's active OpenAL context.

Do not create an independent competing OpenAL context without a strong technical reason.

All OpenAL resource creation, updates and deletion must occur through the correct audio thread or context-owning execution mechanism.

Investigate Minecraft 26.3's sound engine internals before choosing an integration method.

## 15.6 Sound Physics Remastered

Compatibility should be optional.

First investigate whether custom OpenAL sources are automatically processed by Sound Physics Remastered.

If not, investigate whether a supported compatibility hook exists.

Do not copy or embed another mod's implementation without reviewing its licence and distribution requirements.

The radio mod must remain functional when Sound Physics Remastered is absent.

Enhanced environmental effects should be treated as a separate compatibility milestone, not a dependency for core playback.

---

# 16. Audio Synchronisation

## 16.1 Synchronisation goal

All radios playing the same station should use one logical media timeline.

This prevents nearby radios from playing unrelated points in the same broadcast.

## 16.2 Shared playback timestamps

Every station should have a monotonic media timeline.

Frames must contain sufficient timing information for a client to reconstruct presentation order and playback duration.

Clients should use a common playout target per station rather than creating independent audio clocks for each radio.

## 16.3 Emitter synchronisation

If two radios use one station, both emitters should render corresponding samples from the same PCM timeline.

Independent playback cursors may be needed internally, but their target presentation times must align.

This should reduce doubled or delayed audio when standing between radios.

## 16.4 Clock considerations

Do not assume server and client wall clocks are perfectly synchronised.

Implement a bounded playback clock model using:

- Media presentation timestamps.
- Monotonic local time.
- Buffer occupancy.
- Optional server/client clock offset estimation.

Where needed, use small drift corrections.

Avoid sudden audible jumps unless the buffer has become substantially misaligned.

## 16.5 Limitations

Synchronisation within one client should be prioritised first.

Perfect simultaneous playback across different physical clients is more difficult because of device latency and network variation.

Initial success criteria should focus on:

- No obvious echo between multiple radios on the same client.
- Stable media timing.
- Controlled long-term drift.
- Consistent playback after station changes.

---

# 17. Minecraft Networking

Use Minecraft's normal networking for low-bandwidth control state.

Examples:

- Radio placement/removal notifications.
- Radio station changes.
- Power state changes.
- Radio volume changes.
- Player audio session bootstrap.
- Relay endpoint information.
- Station availability.
- Station failure messages.
- Emitter location updates.

Do not send continuous Opus audio through ordinary Minecraft custom payload packets.

## 17.1 Server authority

Clients should not be able to:

- Invent radios.
- Change another player's radio without permission.
- Force subscriptions to distant stations.
- Override server-side URL validation.
- Cause arbitrary upstream connections without validation.

## 17.2 State reconciliation

On join, teleport, dimension change, chunk load and reconnect, clients must receive a coherent snapshot of the radios they are allowed to hear.

Incremental updates should then maintain the state.

The implementer should ensure that dropped, duplicated or out-of-order control events cannot permanently desynchronise the client.

---

# 18. User Interface

## 18.1 Radio configuration screen

The initial GUI should contain:

- Stream URL field.
- Play/stop toggle.
- Volume slider.
- Current connection status.
- Apply button.

Possible statuses:

```text
Idle
Connecting
Buffering
Playing
Reconnecting
Unavailable
Invalid URL
```

## 18.2 Configuration behaviour

Changing station URLs should:

1. Submit the requested change to the server.
2. Validate permissions.
3. Validate the URL.
4. Persist accepted configuration.
5. Update the station registry.
6. Reconcile subscriptions.
7. Transition to the new audio source.
8. Report errors in the GUI.

Do not assume that an accepted URL necessarily points to a supported or working audio stream.

## 18.3 Volume controls

Provide two independent levels of volume:

**Radio volume:** Configured per block, controlled by gameplay state.

**Client master radio volume:** Local player setting that affects all radio audio.

The client master volume should be exposed through the mod configuration UI, and integrated with Minecraft's sound settings where feasible.

Radio audio should not depend on the Simple Voice Chat volume setting.

## 18.4 Stream title

Show station and track metadata when available.

Do not require metadata for playback.

---

# 19. Redstone Behaviour

Initial implementation:

- Radio can be configured to respond to redstone power.
- Powered state determines whether the radio is logically enabled.
- Redstone changes trigger listener/subscription reconciliation.

Choose one default behaviour and document it clearly.

Recommended default:

**Redstone control is optional.**

When disabled, the radio uses its manual power toggle.

When enabled, a redstone signal controls the radio's enabled state.

This avoids making radios unexpectedly turn off when no redstone is connected.

---

# 20. Threading and Concurrency

## 20.1 Main principle

No blocking network I/O or audio transcoding on Minecraft's main threads.

## 20.2 Server execution contexts

Suggested separation:

- Minecraft server thread: gameplay state.
- Listener tracking: server-side world access, preferably coordinated with server tick.
- HTTP workers: upstream ingest.
- Decode/encode workers: audio processing.
- QUIC event loops: media transport.
- Lifecycle coordinator: stream state management.

Never access mutable Minecraft world state directly from arbitrary I/O workers.

Take snapshots or dispatch state changes onto the appropriate thread.

## 20.3 Client execution contexts

Separate:

- Minecraft game state.
- QUIC transport I/O.
- Opus decoding.
- Jitter buffer and timeline management.
- OpenAL source management.

Use bounded queues and explicit ownership.

## 20.4 Cancellation

Every long-running operation needs cancellation.

Examples:

- Player disconnects while a stream is connecting.
- Station changes before decoding starts.
- Server shuts down during a network timeout.
- Player switches dimensions.
- Stream fails during encoder initialisation.

Cancellation must not leak threads, sockets, audio buffers or native resources.

---

# 21. Resource Management

## 21.1 Server budgets

Recommended configurable limits:

| Resource | Proposed initial limit |
|---|---|
| Active unique stations | 16 |
| Active stations per player | 4 |
| Radio listening radius | 48 blocks |
| Idle grace period | 10 seconds |
| Encoder bitrate | 64–96 kbps |
| Opus frame duration | 20 ms |
| Reconnection maximum backoff | 30 seconds |
| Maximum redirects | 5 |

These values should be tuned using actual server benchmarks.

## 21.2 Client budgets

Limit:

- Concurrent station subscriptions.
- Opus decoders.
- Active positional emitters.
- PCM buffer memory.
- Maximum jitter buffer duration.
- Audio source update frequency.

If too many emitters are nearby, favour the most audible ones.

Avoid letting large builds containing hundreds of radios exhaust OpenAL source limits.

## 21.3 Priority

Audio emitter selection can use estimated loudness and listener distance.

This provides a basis for a future audio voice-priority or virtualisation system.

v0.1 may impose a simpler hard cap as long as excess emitters are handled gracefully.

---

# 22. Configuration

Provide separate server and client configuration.

## 22.1 Server options

Conceptual configuration:

```toml
[audio]
max_active_stations = 16
max_stations_per_player = 4
opus_bitrate = 96000
idle_grace_seconds = 10
reconnect_max_seconds = 30

[radio]
default_range = 48
subscription_enter_range = 50
subscription_exit_range = 54
listener_update_ticks = 5
allow_custom_urls = true

[transport]
enabled = true
bind_address = "0.0.0.0"
udp_port = 25566
advertised_host = ""
advertised_port = 25566

[security]
block_private_networks = true
max_redirects = 5
allow_insecure_http = true
```

This illustrates the intended configuration surface; exact keys and formats may change.

## 22.2 Client options

```toml
[audio]
master_volume = 1.0
target_buffer_ms = 400
max_buffer_ms = 1500
max_active_emitters = 32

[spatial]
enable_positional_audio = true
enable_distance_attenuation = true
```

The implementer should validate ranges and ensure malformed configuration values cannot crash the mod.

---

# 23. Observability and Diagnostics

A streaming system needs good diagnostics.

Expose useful metrics without overwhelming logs.

## 23.1 Station diagnostics

Track:

- Station identifier.
- State.
- Number of active radios.
- Number of subscribed players.
- Input codec.
- Input bitrate where known.
- Opus output bitrate.
- Current buffer duration.
- Last failure category.
- Reconnect attempt count.

## 23.2 Transport diagnostics

Track:

- Connected media clients.
- Active station subscriptions.
- Bytes sent.
- Packet or object delivery failures.
- Approximate RTT.
- Buffer underruns.
- Audio discontinuities.

## 23.3 Debug commands

Suggested administrative commands:

```text
/radio debug stations
/radio debug listeners
/radio debug transport
/radio debug station <id>
```

These commands should be permission-protected.

## 23.4 Logging

Never log:

- Authentication tokens.
- Full sensitive streaming URLs.
- Credential-bearing URL parameters.
- Private client credentials.

Use structured, rate-limited logging for repeated failures.

---

# 24. Implementation Roadmap

The project should be built incrementally, proving the difficult technical assumptions before investing heavily in gameplay features.

## Phase 0 — Research and foundation

**Goal:** Establish a working Minecraft 26.3 Fabric development environment and validate key dependencies.

Tasks:

- [ ] Create Fabric 26.3 project.
- [ ] Configure Java 25 and Gradle.
- [ ] Verify client and dedicated server launches.
- [ ] Research Minecraft 26.3 audio internals.
- [ ] Evaluate suitable Opus libraries.
- [ ] Evaluate MP3 decoding libraries.
- [ ] Evaluate QUIC/MoQT implementations.
- [ ] Verify packaging and native library compatibility.
- [ ] Document licensing implications.
- [ ] Set up CI builds and basic tests.

**Exit criteria:** The project builds and runs, and an implementation strategy exists for each major external dependency.

## Phase 1 — Audio playback proof of concept

**Goal:** Prove that decoded PCM audio can be played positionally inside Minecraft.

Tasks:

- [ ] Create an isolated client audio engine.
- [ ] Feed generated test PCM into the playback system.
- [ ] Create a positional source.
- [ ] Attach it to a fixed world coordinate.
- [ ] Apply distance attenuation.
- [ ] Verify correct OpenAL thread/context ownership.
- [ ] Release all resources cleanly.
- [ ] Test alongside vanilla game audio.
- [ ] Conduct an initial Sound Physics compatibility experiment.

No internet streaming is necessary in this phase.

**Exit criteria:** A player can walk around a fixed test sound source and hear smooth, stable spatial audio.

## Phase 2 — HTTP ingest and Opus transcoding

**Goal:** Convert a live internet MP3 stream into timestamped Opus audio.

Tasks:

- [ ] Implement secure URL validation.
- [ ] Implement continuous HTTP ingest.
- [ ] Support MP3 decoding.
- [ ] Convert audio to a standard PCM format.
- [ ] Encode Opus frames.
- [ ] Add timestamps and sequence numbers.
- [ ] Implement bounded buffers.
- [ ] Handle broken or interrupted streams.
- [ ] Add cancellation and resource cleanup.
- [ ] Verify no work occurs on the server tick thread.

**Exit criteria:** A standalone server-side test can continuously fetch and encode a live station without unbounded memory growth.

## Phase 3 — QUIC media delivery

**Goal:** Deliver encoded audio from a local server to a client.

Tasks:

- [ ] Implement integrated QUIC endpoint.
- [ ] Implement selected MoQ transport semantics.
- [ ] Add station publication and subscription.
- [ ] Build session authentication.
- [ ] Receive Opus frames on the client.
- [ ] Implement jitter buffering.
- [ ] Decode frames on the client.
- [ ] Connect received audio to the playback engine.
- [ ] Test packet loss, jitter and reconnection.
- [ ] Document required network port configuration.

**Exit criteria:** One client hears a server-fetched live station through the QUIC transport.

## Phase 4 — Radio gameplay

**Goal:** Introduce the actual radio block.

Tasks:

- [ ] Implement RadioBlock.
- [ ] Implement RadioBlockEntity.
- [ ] Implement basic model and textures.
- [ ] Implement block registration.
- [ ] Implement GUI.
- [ ] Implement URL configuration.
- [ ] Implement power toggle.
- [ ] Implement block volume.
- [ ] Implement persistent storage.
- [ ] Implement radio registry.
- [ ] Synchronise radio state.

**Exit criteria:** A placed radio plays a configured internet station through the complete server/client pipeline.

## Phase 5 — Listener-driven subscriptions

**Goal:** Ensure the server only performs streaming work when necessary.

Tasks:

- [ ] Implement dimension-aware listener tracking.
- [ ] Implement subscription entry/exit ranges.
- [ ] Implement station deduplication.
- [ ] Implement shared ingest.
- [ ] Implement reference-based lifecycle.
- [ ] Implement idle grace.
- [ ] Stop pipelines with no listeners.
- [ ] Handle disconnects and teleports.
- [ ] Handle chunk unloading.
- [ ] Handle station switching.

**Exit criteria:** Multiple radios share one station pipeline, and streams stop automatically after all listeners leave.

## Phase 6 — Synchronisation and spatial polish

**Goal:** Make the listening experience natural and coherent.

Tasks:

- [ ] Implement shared station PCM timelines.
- [ ] Implement multiple positional emitters.
- [ ] Prevent duplicate decoding.
- [ ] Synchronise emitters.
- [ ] Tune fade curve.
- [ ] Improve buffer management.
- [ ] Add client radio master volume.
- [ ] Test rapid movement and station switching.
- [ ] Test source limits and cleanup.
- [ ] Improve optional Sound Physics compatibility.

**Exit criteria:** Moving between two radios tuned to the same station produces continuous, reasonably synchronised audio without obvious doubled playback.

## Phase 7 — Hardening and release

**Goal:** Make the mod suitable for real servers.

Tasks:

- [ ] Complete URL security review.
- [ ] Implement configurable resource limits.
- [ ] Test malformed and hostile stream responses.
- [ ] Test transport authentication and revocation.
- [ ] Test server shutdown and restart.
- [ ] Test unexpected client disconnects.
- [ ] Test repeated world loading.
- [ ] Benchmark CPU and memory usage.
- [ ] Test Linux and Windows.
- [ ] Test singleplayer.
- [ ] Test dedicated servers.
- [ ] Write user-facing configuration documentation.
- [ ] Write administrator deployment instructions.
- [ ] Package release artifacts.

**Exit criteria:** The mod meets the acceptance criteria below and does not exhibit known resource leaks or critical security vulnerabilities.

---

# 25. Testing Plan

## 25.1 Functional testing

Test at minimum:

1. One radio, one listener.
2. One radio, multiple listeners.
3. Multiple radios, same station.
4. Multiple radios, different stations.
5. One player hearing multiple radios.
6. Player entering and leaving range.
7. Player switching dimensions.
8. Radio block removal during playback.
9. Radio chunk unloading.
10. Radio power toggling.
11. Invalid stream URL.
12. Temporarily unavailable upstream station.
13. Server restart.
14. Client reconnect.
15. Singleplayer integrated server.
16. Multiplayer dedicated server.

## 25.2 Network testing

Simulate:

- High latency.
- Variable jitter.
- Packet loss.
- Short network outages.
- Sustained congestion.
- Unexpected QUIC closure.
- Authentication token expiration.
- Reconnection.
- UDP endpoint unavailability.

Playback should fail gracefully instead of crashing.

## 25.3 Security testing

Include tests for:

- Localhost URLs.
- Private IP addresses.
- IPv6 restricted destinations.
- IPv4-mapped IPv6 addresses.
- DNS rebinding.
- Redirects to blocked addresses.
- Oversized headers.
- Malformed streaming responses.
- Malicious metadata.
- Subscription requests without authorisation.
- Expired and replayed tokens.
- Excessive station creation.

## 25.4 Performance testing

Benchmark scenarios:

| Scenario | Radios | Unique stations | Players |
|---|---:|---:|---:|
| Minimal | 1 | 1 | 1 |
| Shared station | 20 | 1 | 10 |
| Mixed stations | 20 | 5 | 10 |
| Larger server | 100 | 10 | 40 |
| Idle world | 100 | 0 active | 10 |

Measure:

- Server CPU usage.
- Client CPU usage.
- JVM heap.
- Native memory.
- Number of HTTP connections.
- Opus encoder instances.
- Audio bandwidth.
- QUIC connection counts.
- Audio latency.
- Buffer underruns.
- Server tick impact.

The number of active HTTP ingest connections must scale with active unique stations, not radio count.

---

# 26. Acceptance Criteria

## 26.1 Functional requirements

- [ ] Players can place and configure a radio.
- [ ] Radios support valid public HTTP/HTTPS MP3 streams.
- [ ] Radio state persists across world saves.
- [ ] Audio is fetched by the server.
- [ ] Clients receive audio using the integrated QUIC media transport.
- [ ] Clients hear spatially positioned audio.
- [ ] Volume fades smoothly with distance.
- [ ] Multiple radios can play the same station.
- [ ] A player receives one stream subscription per unique station.
- [ ] Client decoding is shared between same-station emitters.
- [ ] The mod does not require Simple Voice Chat.
- [ ] Playback works on dedicated servers.
- [ ] Playback works in singleplayer.

## 26.2 Performance requirements

- [ ] Idle radios perform no continuous audio processing.
- [ ] No active upstream fetch remains after the idle grace period without listeners.
- [ ] A station is ingested and encoded once regardless of how many radios use it.
- [ ] No blocking HTTP operations occur on Minecraft's tick thread.
- [ ] Audio buffers are bounded.
- [ ] Audio resources are released after use.
- [ ] Long-running tests show no persistent resource growth attributable to leaked streams.

## 26.3 Reliability requirements

- [ ] Stream interruptions do not crash the server.
- [ ] Client transport failures do not crash the game.
- [ ] Recovery uses bounded retries.
- [ ] Radio removal cleans up subscriptions.
- [ ] Dimension changes correctly update listeners.
- [ ] Server shutdown releases transport and audio resources.
- [ ] Duplicate or stale packets do not corrupt playback state.

## 26.4 Security requirements

- [ ] Blocked network targets cannot be fetched through player-provided URLs.
- [ ] Redirects are revalidated.
- [ ] Relay subscriptions require authentication.
- [ ] Relay subscriptions require server-side authorisation.
- [ ] Tokens expire and can be revoked.
- [ ] Resource limits are enforced.
- [ ] TLS validation is not disabled.

---

# 27. Future Features

These are desirable extensions after the core system is stable.

## 27.1 Radio experience

- Station presets.
- Saved favourites.
- Current song display.
- Animated tuning dials.
- Radio tuning sounds.
- Custom radio models.
- Crafting progression.
- Additional radio variants.

## 27.2 Speaker networks

- Separate speaker blocks.
- Multiple speakers connected to one receiver.
- Directional speakers.
- Wall-mounted speakers.
- Large PA systems.
- Redstone-controlled audio networks.

## 27.3 Portable audio

- Handheld radios.
- Vehicle-mounted radios.
- Personal headphones.
- Player-following audio sources.

## 27.4 Advanced audio

- Realistic sound occlusion.
- Environmental reverb.
- Audio equalisation.
- Radio distortion effects.
- Signal interference.
- Crossfading between stations.
- Better stereo spatialisation.

## 27.5 Streaming formats

- AAC.
- Ogg/Vorbis.
- Native Opus ingest.
- HLS.
- Additional container support.

## 27.6 Infrastructure

- Optional external MoQ relays.
- Cross-server radio station sharing.
- Dynamic bitrate selection.
- More advanced congestion control.
- Server-side stream administration.
- Web-based diagnostics.

---

# 28. Important Engineering Decisions

The implementer should explicitly document these before final integration.

| Decision | Preferred direction |
|---|---|
| Stream ownership | Server |
| Upstream connections | One per unique active station |
| Transcoding | Shared server-side |
| Radio state authority | Minecraft server |
| Listener tracking | Minecraft server |
| Transport | Integrated QUIC/MoQ |
| Transport authentication | Minecraft-session-derived capability |
| Client decoding | One decoder per station |
| Spatial emitters | One per active audible radio, subject to limits |
| Attenuation | Smooth gradual fade |
| Stream lifecycle | Listener-driven |
| Idle grace | Configurable, default 10 seconds |
| URL input | Arbitrary public HTTP/HTTPS URLs |
| URL validation | Mandatory |
| Voice chat dependency | None |
| Sound Physics compatibility | Optional |
| Separate relay process | Not required |
| Mod installation | Client and server |

## Open engineering questions

The implementer is expected to investigate and resolve:

1. Which embeddable QUIC/MoQ library provides the best compatibility and maintainability?
2. Which MP3 decoding and Opus encoding implementations are appropriate for a distributable Fabric mod?
3. How can custom streaming audio be integrated with Minecraft 26.3's OpenAL source lifecycle safely?
4. Can Sound Physics Remastered process these audio sources without invasive compatibility changes?
5. What mono/stereo spatialisation approach gives the best balance between audio quality and performance?
6. What authentication and TLS certificate strategy is appropriate for both public dedicated servers and singleplayer?
7. What MoQ object packaging and delivery mode best suit continuous Opus audio?
8. How can shared PCM timelines be consumed by multiple emitters without drift or excessive copying?
9. What resource limits best protect servers from expensive or malformed upstream streams?
10. Which changes are needed to make transport work well under restrictive hosting environments?

These should be resolved through small prototypes and documented decisions rather than assumptions.

---

# 29. Implementation Guidelines

The following principles should guide development.

**Keep components independent.** The gameplay system should not know the details of the Opus encoder, and the audio relay should not know how Minecraft block entities are implemented.

**Prove high-risk systems first.** Spatial audio and QUIC delivery are higher-risk than implementing the radio GUI. Validate those before investing in polish.

**Avoid unnecessary abstraction.** Use interfaces where they protect meaningful module boundaries, not for every class.

**Prefer established libraries.** Do not implement custom codecs, cryptography or low-level QUIC internals when reliable alternatives exist.

**Do not block game threads.** All blocking media work must run in controlled background execution contexts.

**Make resource ownership explicit.** Every stream, decoder, encoder, socket, buffer and OpenAL source needs a clear lifecycle.

**Design for multiple radios.** A single-player, single-radio prototype is not enough to prove the final architecture.

**Support graceful degradation.** Sound Physics integration must be optional, and failures in upstream audio must not destabilise Minecraft.

**Keep configuration manageable.** Start with sensible defaults, expose important settings, and avoid unnecessary complexity for ordinary server owners.

**Document deviations.** If a proposed architecture proves impractical, implementers should record the reason and the replacement design.

---

# 30. Definition of Done

The initial implementation is complete when a player can install the mod on a Minecraft 26.3 Fabric server and client, place a radio, paste a valid internet radio URL, and hear that station spatially in-game.

As the player approaches, audio should fade in naturally. As they walk away, it should fade out.

Other players standing nearby should hear the same broadcast.

Multiple radios playing the same station should reuse one upstream stream and one server-side encoder, while clients independently position each radio's sound using a shared audio timeline.

When nobody is close enough to hear a station, its streaming pipeline should shut down after the configured grace period.

The entire system must work without Simple Voice Chat, without a separately deployed audio relay, and without noticeable degradation to normal Minecraft server operation under the documented supported workload.

**The intended result is not merely a Minecraft radio block. It is a reusable, efficient, spatial streaming-audio foundation on which more sophisticated in-game audio devices can be built.**

---

# 31. Instructions to the Implementer

Implement this project in phases, following the roadmap above.

Prioritise working, testable vertical slices rather than building all components simultaneously.

Before committing to any substantial dependency or audio backend strategy:

1. Verify Minecraft 26.3 compatibility.
2. Validate Java and native packaging requirements.
3. Build the smallest meaningful proof of concept.
4. Record the technical decision and its tradeoffs.

Maintain a development changelog and an architecture decision record.

At the end of each implementation phase, provide:

- What was implemented.
- What was tested.
- What works.
- Known limitations.
- Any deviations from this specification.
- Remaining risks.
- The next implementation milestone.

Do not add unrelated features or significantly expand scope before the v0.1 core is functional.

The highest-priority milestone is a complete server-to-client streaming path:

**HTTP MP3 ingest → server-side decoding → Opus encoding → QUIC/MoQ delivery → client decoding → positional playback.**

Once that path works reliably, build the gameplay systems around it.
