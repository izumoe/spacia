# 0004: Embedded moq-lite transport

Status: implemented prototype; production transport tuning remains open.

Use `dev.moq:moq-ffi-jvm:0.4.27`, the Rust moq-dev implementation exposed through UniFFI. The user selected moq-lite. The small Kotlin bridge calls the binding's suspend functions and unsigned parameters; gameplay and media processing remain Java. The ergonomic `dev.moq:moq` wrapper adds no necessary behavior for this prototype and is omitted.

The pinned source release advertises moq-lite-06 first among its native protocol versions. The binding also supports other protocol revisions and does not expose the negotiated revision to this bridge. Our endpoint tests connect the pinned implementation to itself over QUIC with WebSocket fallback disabled. This demonstrates actual native network publication and subscription, not an in-memory substitute. It does not establish interoperability with every independent relay.

## Publication and authorization

Each accepted connection receives an origin containing only its authorized station. The server validates a short-lived, single-use capability against the authenticated game session before accepting the native request. Revocation invalidates both pending capabilities and claimed leases, then closes active sessions. The server rechecks station authorization while publishing. A client subscribes to the station broadcast's `opus` track after its announcement arrives.

One 20 ms Opus frame forms one moq-lite group. The application payload preserves epoch, sequence, sample time and channel count using the bounded `FrameWire` format. This payload is specific to Spatial Radio; it is not a Hang media catalog or a universal Opus interchange format. Transport negotiation and delivery use the library's moq-lite implementation.

The per-session origin cache is capped at 1 MiB, with a 500 ms track/subscriber age limit. The bridge adds no unbounded media queue. The current prototype uses one station per connection and copies publication into each authorized session origin. Shared station encoding still happens once. Sharing native publication across selectively authorized multi-station sessions is future work.

## Trust and lifecycle

Dedicated servers bind radio UDP to the Minecraft server's configured TCP port number by default. The protocols use separate sockets, so hosting/firewall rules must allow both TCP and UDP. The existing `spatialradio.port` property overrides this selection. Singleplayer binds loopback on a free UDP port. Dedicated tests verify the real client media endpoint matches the active game port, and integrated-world tests exercise the singleplayer default without forcing a test port.

The native server generates an ephemeral self-signed certificate. Its SHA-256 fingerprint travels over the Minecraft bootstrap payload and is installed as the native client's pin. Verification is never disabled. This trust requires an authenticated, trustworthy game connection. Capabilities are carried in the native request query; exception diagnostics redact the token before exposure, and the bridge does not enable native request tracing.

Native handle shutdown, coroutine cancellation, capability expiry, server closure and client closure are explicit. Automatic native reconnect is disabled because a consumed capability cannot safely be replayed; reconnect requires a fresh capability from the game session.

The client requests recovery with a station-only StationRetry payload over the Minecraft connection. The server refreshes listener eligibility, validates the player/dimension/current station demand and rate-limits each eligible pair before revoking its old lease and issuing a fresh single-use capability. The client retains its station session and emitters, clears stale PCM and retries after 1, 2, 4, 8, 16 and then at most every 30 seconds while eligible. A single-slot renewal queue and per-attempt revisions reject stale frames and callbacks. Stops, world changes and disconnects cancel recovery. Operator streams keep their original position and five-minute expiry.

Tests force actual native media closure, require a new authenticated connection and fresh nonzero PCM, and verify player disconnect/rejoin while another listener continues. These run with packaged Fabric clients against separate packaged Fabric and NeoForge dedicated servers.

## Packaging and checks

The Maven Central JVM jar contains native libraries for macOS arm64, Linux arm64/x86-64 and Windows x86-64. It does not contain macOS x86-64. Native codec/transport tests and packaged dependency checks pass on macOS arm64, Linux x86-64 and Windows x86-64 in GitHub CI. Linux arm64 execution remains unverified. The binding requests JNA 5.19.1; Minecraft's JNA 5.17.0 is used to avoid two JNA runtimes, and the native endpoint smoke tests pass with that version.

The binding is MIT OR Apache-2.0. Its transitive Kotlin, coroutines, JNA and bundled Rust dependencies require retained notices when distributing jars. Dependencies are resolved from the published artifacts without copying upstream source.

Tests cover frame bounds and metadata, one-use/expired/revoked capabilities, capacity limits, certificate pin rejection, real network frame delivery, station authorization, reconnect with a fresh capability, UDP listener release and delivery through a real UDP proxy with deterministic packet loss and delay. Sustained congestion, packaged dedicated-server gameplay on Windows/Linux and prolonged native memory measurements remain release gates.

References:

- [Pinned UniFFI implementation](https://github.com/moq-dev/moq/tree/moq-ffi-v0.4.27/rs/moq-ffi)
- [Kotlin binding documentation](https://github.com/moq-dev/moq/blob/moq-ffi-v0.4.27/kt/README.md)
- [Published JVM dependency](https://repo.maven.apache.org/maven2/dev/moq/moq-ffi-jvm/0.4.27/moq-ffi-jvm-0.4.27.pom)
