# Listening and in-game GC pass

Recorded 2026-11-30 on the Apple M4 Max, Java 25.0.5.1+2-LTS, Minecraft 26.3
and Fabric Loader 0.19.5. FDK AAC remains the production AAC decoder.

These measurements predate the [production Concentus migration](../MIGRATION.md).
Their original source and artifact hashes remain unchanged. Production now
selects Concentus; the statements below describe the captured experiment.

## Finding

The listening pass found **no obvious difference** on the piano and speech
comparisons. The Concentus runs maintained live audio through the actual server,
FDK AAC ingest, moq-lite, decoder, playback clock and OpenAL path.

GC did not show a blocking problem at the tested one- and four-station loads.
Across the Concentus samples, the longest measured client GC pause was 6.215 ms
and the longest server pause was 9.774 ms. Managed encoding caused more frequent
server collections. That allocation cost is real even though pauses were small
in this scene.

Frame timing needs a qualified result: the warmed controls matched at about
17.1 ms p99, but one earlier Concentus four-station sample had much larger
hitches. Its exact cause was not established. It is preserved below; the clean
control does not erase it. Concentus remains an isolated prototype, with native
Opus still selected in production.

## Listening

The two 41-second pairs play native/native for 20 seconds, one second of silence,
then Concentus/Concentus for the same 20 seconds. The reported human result was
"no obvious difference." This was a small, fixed-order comparison, not a blind
ABX test or broad perceptual validation.

All codec paths used 96 kbit/s, 48 kHz stereo and 20 ms packets. Each standalone
clip retains the exact input duration after removing the declared 312-sample
lookahead and flushing the tail. There was no gain normalization, no clipped
sample, and RMS levels stayed within about 0.02 dB of the references. The
[metrics CSV](../listening/metrics.csv) records all four encoder/decoder
combinations. Its waveform SNR is not an audibility score.

[Source recordings, rights and reproduction commands](../listening/SOURCES.md)
are retained. Generated WAVs stay under `build/codec-listening/results`.

## Main comparison

Each condition used separate fresh server/client JVMs, 1 GiB maximum heaps,
a fixed flat-world seed, one speaker per station, 640x480 rendering capped at
60 FPS, and VSync off. Each row measures 45 seconds after 20 seconds of warmup.
The codec order was reversed on the second repeat. All eight rows passed
backend-route, active-world and audio-continuity checks, including zero timeline
clears, source restarts and media reconnects.

| Codec | Stations | Repeat | Frame p99 ms | Frame max ms | Frames >33 ms | Client max GC ms | Server max GC ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Native | 1 | 1 | 27.268 | 63.594 | 5 | 5.331 | 2.717 |
| Native | 4 | 1 | 21.007 | 83.276 | 6 | 10.710 | 9.916 |
| Concentus | 1 | 1 | 20.962 | 47.600 | 1 | 4.908 | 5.983 |
| Concentus | 4 | 1 | 19.907 | 44.329 | 1 | 3.353 | 6.286 |
| Concentus | 1 | 2 | 19.586 | 33.531 | 1 | 4.569 | 6.522 |
| Concentus | 4 | 2 | 61.232 | 115.540 | 271 | 4.257 | 3.182 |
| Native | 1 | 2 | 18.647 | 36.116 | 2 | 6.081 | 10.227 |
| Native | 4 | 2 | 17.146 | 20.594 | 0 | 10.585 | 11.908 |

The four-station Concentus outlier also had 146 frames over 50 ms. Its total JVM
safepoint time was only 83.382 ms, with a 4.379 ms maximum, which cannot account
for the roughly ten seconds of lost frame time. CPU was not saturated, and the
recording did not show a matching JIT, Java lock or recorded file-I/O stall.
Native samples commonly showed presentation, but sampled stacks cannot prove
how long an individual swap call blocked. No definitive cause was assigned.

## Warmed presentation controls

To investigate, a test-only JFR probe was added around native frame presentation.
Both codecs were rerun with four stations, 60 seconds of warmup and 45 seconds
of measurement. Both used the same instrumented test-mod binary. Their event
counts matched the measured frame counts within one call.

| Codec | Frame p99 ms | Frame max ms | Present p99 ms | Present max ms | Frames >33 ms | Client max GC ms | Server max GC ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Native | 17.107 | 42.030 | 8.232 | 41.099 | 2 | 8.308 | 16.740 |
| Concentus | 17.057 | 20.651 | 6.233 | 17.135 | 0 | 6.215 | 9.774 |

The Concentus outlier did not reproduce in this control. A native presentation
call did take 41.099 ms, demonstrating a separate source of frame stalls in this
environment. This does not establish the cause of the earlier outlier, whose
recording predates direct presentation timing.

Actual total server GC pause time was 20.860 ms for the native control and
46.425 ms for Concentus over their measured windows. Peak sampled heap across
all ten windows was about 472 MiB on the client and 450 MiB on the server.
These are one-second samples of used heap, not retained-heap or leak results.

## Evidence and limits

The [full CSV](m4-max-results.csv) retains all ten valid samples. Empty
presentation fields mean the original probe did not record those timings.
[Metadata](m4-max-metadata.json) records the exact stream hash and probe-jar
hashes. Every copied probe jar matched within its comparison phase. The
presentation probe changed the test artifact between the eight-row comparison
and the two controls.

Local raw measurements, JFR files and logs remain under:

```text
build/codec-profile/runs/1796072984747216000
build/codec-profile/runs/1796074256105981000
build/codec-profile/runs/1796074387630531000
```

Interrupted setup runs and a run with the pause menu open were rejected and are
excluded from this comparison. The valid slow Concentus sample was retained.

This is a small desktop flat-world workload with one listener and a looping AAC
piano fixture. It does not establish modpack performance, long-term memory
behavior or results on other hardware. Frame intervals include presentation and
FPS pacing. JFR and the test controller add overhead to both paths.

Verification: 178 existing common tests, 20 codec/listening tests, five profile
tests, 18 Python measurement tests, and both packaged native-dependency checks
passed at capture time. Production artifacts then retained FDK AAC and native
Opus, with the managed prototype excluded. Current packaging is described in the
[migration checks](../MIGRATION.md).

[Profiling instructions and measurement definitions](README.md) describe how to
repeat the experiment.
