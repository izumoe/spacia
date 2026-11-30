# Codec prototype results

Tested 2026-11-30 on `natb-c/codec-prototypes`, based on `6085e2d`.

## Decision

Concentus is now the production codec for the radio's 48 kHz, 20 ms Opus path.
FDK remains the AAC decoder. The [migration checks](MIGRATION.md) cover packaging,
native interoperability and live playback on both loaders.

The [listening and in-game GC pass](profile/RESULTS.md) found no obvious audible
difference on the two clips. Concentus GC pauses stayed below 10 ms in the
measured game windows.
The warmed four-station controls matched at about 17.1 ms p99 frame intervals.
One earlier four-station frame outlier remains unexplained and is retained in
the results. Its Java heap allocation remains substantially higher than native.

None of the inspected JAAD candidates passes every AAC fixture gate. Keep FDK
AAC in production. Dieter's fork is the closest, passing 5 of 6 fixtures, but
HE-v2 still fails the existing pitch threshold after the real PCM-to-Opus path.

Concentus and its notices are packaged in both mod jars. The old native Opus
implementation is retained only as `NativeOpusCodec` in the opt-in comparison
tools. AAC ingest and the root README remain unchanged.

## Concentus

Exact artifact: `io.github.jaredmdobson:concentus:1.0.2`.

The 12 codec-contract test cases cover native/native, Java/native, native/Java and
Java/Java encode/decode combinations in mono and stereo at 96 kbit/s. They check
20 ms frames, pitch, energy, stereo separation, packet limits, invalid inputs,
configuration boundaries, closure and real authenticated moq-lite delivery.
They establish interoperability for these cases, not perceptual equivalence or
exhaustive conformance to Opus.

The encoder explicitly requests music analysis. Its actual upstream getter is
checked by a configuration test. Native analysis remains at its library default;
matching bitrate, complexity and VBR does not establish quality parity. The
upstream Java implementation is based on libopus 1.1.2, while our native library
reports `libopus unknown` through its version API. The native dependency is
`org.lwjgl:lwjgl-opus:3.4.3`.

### Measurement

Apple M4 Max, macOS aarch64, 14 processors visible to Java,
Eclipse Adoptium Java `25.0.5.1+2-LTS`. Deterministic nonstationary stereo
harmonics, noise and transients at 48 kHz, 96 kbit/s, 960 samples/frame. Both
encoders use constrained VBR. Each independent worker warms up for 1,000 frames
and measures another 1,000. Runs use 1, 4 and 16 concurrent workers at complexity
10 and 5. Workers run as fast as possible, without realtime pacing.

Representative single-worker results at complexity 10:

| Operation | Native CPU/frame | Concentus CPU/frame | Native heap/frame | Concentus heap/frame |
| --- | ---: | ---: | ---: | ---: |
| Encode | 88.6 us | 126.0 us | 381 B | 134.6 kB |
| Decode | 20.1 us | 48.3 us | 3,976 B | 38.1 kB |

This workload fits well within a 20 ms budget on this machine. At 50 packets per
second, managed encoding alone allocates about 6.7 MB of Java heap per station
per second. This is a cost to assess in Minecraft, even when average CPU is low.

Full measurements: [CSV](concentus-m4-max.csv). CPU and allocation counters are
per-thread. Allocation counts include wrapper output arrays and codec internals,
but exclude setup, warmup and precomputed input. They count Java heap bytes, not
native memory. Timing percentiles include scheduler and GC stalls. Decode uses
the same native-generated packets for both implementations. These are local
engineering measurements, not JMH results or a listening test.

### Reproduce

Use Java 25, then run from the repository root:

```sh
./gradlew :common:codecPrototypeTest
./gradlew :common:codecPrototypeBenchmark
```

An optional measured frame count can be supplied with `--args=2000` to the
benchmark. Thread CPU and allocation counters require a supported JVM. The
tests and benchmark still need the native Opus libraries for the comparison,
and the network test needs moq-lite's native transport.

### Provenance

The exact binary and source hashes and all nine published-source notice
variants are retained in the [production notice resource](../../common/src/main/resources/META-INF/licenses/spatial-radio-opus/concentus.txt). The
published POM's fork URL currently returns 404; an exact artifact-to-Git commit
mapping was not established. Do not substitute the current upstream C# or native
port's licensing/version details for this Java artifact.

## JAAD

The [standalone probe](../jaad/JaadFixtureProbe.java) decodes the checked-in AAC
fixtures, then uses the production `PcmOpusEncoder` and native `OpusCodec`.
It applies the existing duration, timeline, channel, energy and pitch assertions
to both channels, including the split-channel fixture. HE-v2 must remain within
10 Hz of 330 Hz. Expected failures stay visible and do not become passing tests.

This gate does not certify the full `AudioTranscoderTest` suite: the rejected
forks did not advance to malformed-input, ID3, interruption or format-change
integration. No production adapter or selectable backend was added.

Dieter's fork duplicates mono in its public `SampleBuffer`. The probe accesses
its internal decoded channel count to distinguish mono from implicit PS stereo;
a real integration would need a proper public API for this. Its HE-v2 output
produces about 344.3 Hz under the existing zero-crossing assertion after Opus,
against 330 +/- 10 Hz. Independent PCM spectral inspection also found a strong
extra component near 358 Hz. The failure survives the actual resampler and Opus
path.

Older candidates' LC corruption was traced to a malformed PNS random-number
update. SBR parsing failures are separate; Dieter's fixes address these but do
not resolve the HE-v2 distortion. See the pinned candidate matrix and commands
in [the JAAD experiment](../jaad/README.md).

The Dieter and Vavi repository-level public-domain statements do not describe
every file in their complete jars: nine MP4 sample-entry classes retain LGPL
headers. A decoder-only AAC/ADTS build excludes those classes. Historical
provenance still needs clarification before making a broad licensing claim.
Replacing Opus would not remove JLayer or moq-lite's existing obligations.

Primary sources: [Concentus lineage](https://github.com/lostromb/concentus/blob/master/README.md),
[Dieter source and license](https://github.com/dieterstueken/JAADec/tree/87fcec667e7ea17dea869627432f2a07f418914f),
[original JAAD author](https://jaadec.sourceforge.net/),
[MP4 LGPL notice example](https://github.com/dieterstueken/JAADec/blob/87fcec667e7ea17dea869627432f2a07f418914f/src/main/java/net/sourceforge/jaad/mp4/boxes/impl/sampleentries/SampleEntry.java).

## Production regression checks

All 181 common tests pass, along with 20 codec/listening tests, five profile
tests and 22 Python tests. Both loaders pass packaged dependency checks and
live dedicated-server AAC playback. Concentus is bundled; native Opus reference,
JAAD and profiling classes are excluded from production artifacts. The separate
test mod and the limits of the earlier measurements are documented in the
[pass report](profile/RESULTS.md).
