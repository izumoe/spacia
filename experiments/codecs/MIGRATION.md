# Production Opus migration

Concentus `io.github.jaredmdobson:concentus:1.0.2` is now the production Opus
encoder and decoder. FDK AAC through Lavaplayer 2.2.7 remains unchanged.

`OpusCodec` retains its existing API and wire format: 48 kHz, 20 ms packets,
960 samples per channel, mono or stereo. The production encoder uses complexity
10, constrained VBR and music analysis, matching the tested prototype. Working
buffers are reused, while published packets and decoded PCM own their arrays.
The production path selects Concentus directly.

Both loader jars bundle Concentus and the complete published-source notices.
The mod no longer bundles LWJGL core, LWJGL Opus or their platform-native jars.
Minecraft still provides its own graphics libraries. FDK and moq-lite remain
native dependencies. NeoForge retains the Java 25 multi-release package view;
the obsolete LWJGL native-resource merging was removed.

The former native codec is preserved as `NativeOpusCodec` in the comparison
source set. Interoperability, listening and benchmarking compare it with the
actual production `OpusCodec`. Profiling native mode uses the same isolated
reference; managed mode exercises production without a codec delegate.

## Verification

- 181 common tests, including AAC LC/HE/HE-v2 regression fixtures and production
  Opus boundaries, malformed payloads, packet duration, array ownership and
  lifecycle checks.
- 20 comparison/listening cases, including both native/managed interoperability
  directions, stereo separation and real authenticated moq-lite delivery.
- Five profile tests and 22 Python tests.
- Fabric and NeoForge builds and isolated packaged-jar smoke checks. Each jar
  has 13 embedded dependencies, includes all nine notice blocks, preserves AAC
  native resources and excludes prototype/reference classes. Opus mono/stereo
  tone round trips succeed with LWJGL classes absent from the smoke classpath.
- All 12 regenerated listening WAVs are byte-identical to the accepted prototype
  files, including both reference clips and native-then-Concentus pairs.
- The updated benchmark completes both complexity settings. Native-reference
  and production-managed game profile smoke runs both validate their actual
  codec routes and continuous decoded audio.
- Full packaged Fabric and NeoForge dedicated-server tests stream live
  Deutschlandfunk Nova AAC to two real clients. Stereo roles, private/public
  station selection, personal volume, redstone, grilles, power and automatic
  media reconnection all pass.

CI includes the native interoperability suite in its Linux, Windows and macOS
build matrix. These recorded checks were performed locally on the Mac.

An initial NeoForge run timed out opening the second client's editor while
audio was playing. The diagnostic repeat passed the full sequence without a
gameplay change; the original timeout's cause was not established. Test-only
screen and panel-channel observations are retained for future failures.

Local evidence:

```text
build/logs/opus-migration-final-build.log
build/logs/opus-migration-artifacts.log
build/logs/opus-migration-listening.log
build/logs/opus-migration-benchmark-smoke.log
build/logs/opus-profile-reference-smokes.log
build/dedicated/runs/fabric-1796079679627870000/passed.json
build/dedicated/runs/neoforge-1796080112299283000/passed.json
```

The earlier [listening and GC measurements](profile/RESULTS.md), including their
unresolved frame outlier, retain their original source and artifact hashes.
