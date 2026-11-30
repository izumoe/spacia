# JAAD fixture investigation

No tested fork passes every AAC fixture gate. Production keeps FDK-AAC.

Run from the repository root with JDK 25, Git, curl, and ripgrep:

```sh
./gradlew :common:codecPrototypeClasspath
experiments/jaad/run.sh
```

The script downloads pinned sources or checksum-verified Maven jars, compiles
decoder sources, and runs each candidate in a separate Java process. It uses
the existing `PcmOpusEncoder` and native `OpusCodec`; candidate dependencies
stay outside production. Logs and source checkouts go under ignored
`build/codec-prototypes/jaad/run.*` directories. Exit 1 means a candidate
failed a fixture gate. Compilation and download failures also stop the script.

The checked-in [results](results.txt) were reproduced on November 30, 2026.

| Candidate | Pinned revision or artifact | Passed |
| --- | --- | --- |
| [dieterstueken/JAADec](https://github.com/dieterstueken/JAADec/tree/87fcec667e7ea17dea869627432f2a07f418914f) | `87fcec667e7ea17dea869627432f2a07f418914f` | 5/6 |
| [umjammer/vavi-sound-aac](https://github.com/umjammer/vavi-sound-aac/tree/e4dcdaf272a8ec8ce4c598d2df105f85e437b9cb) | `e4dcdaf272a8ec8ce4c598d2df105f85e437b9cb` | 0/6 |
| [jcodec/jcodec](https://github.com/jcodec/jcodec/tree/4ba922aca445c4df59f99e183c79d0538e5cb53f) | `4ba922aca445c4df59f99e183c79d0538e5cb53f` | 0/6 |
| [sfuhrm JAAD](https://repo.maven.apache.org/maven2/de/sfuhrm/jaad/0.8.7/) | `de.sfuhrm:jaad:0.8.7` | 0/6 |
| [JSE AAC](https://repo.maven.apache.org/maven2/io/github/jseproject/jse-spi-aac/1.1.0/) | `io.github.jseproject:jse-spi-aac:1.1.0` | 0/6 |

The gates cover LC mono/stereo, LC at 22.05 kHz, implicit HE-AAC SBR,
implicit HE-AACv2 parametric stereo, and distinct left/right tones. They check
the decoded sample rate, channel count, duration, energy, and pitch through
real AAC → PCM → resampling → Opus → PCM. Timeline, energy, and pitch assertions
match `AudioTranscoderTest`, with the stereo checks extended to both channels.
This experiment does not certify malformed-input handling or replace the
production ingest tests.

Dieter decodes LC and HE correctly in these fixtures, but its HEv2 output
measures **344.2857 Hz against 330 ± 10 Hz** after Opus. Independent inspection
of the raw PCM found a strong unwanted component near 359 Hz. Its public
`SampleBuffer` always duplicates mono into two channels; the probe reads
internal channel data to preserve actual mono while retaining implicit PS
stereo. Adopting it would require a supported API for this distinction.

The other candidates produce LC silence or incorrect mono audio. The sfuhrm,
JCodec, and JSE decoders also reject HE/HEv2 with `FIL element overread: -700`.
Vavi reports 22.05 kHz for the 44.1 kHz HE fixtures.

A diagnostic one-line correction confirmed the older decoder's LC failure:
`ICStream` uses `randomState *= 1664525 + 1013904223` instead of the PNS noise
generator's `randomState = 1664525 * randomState + 1013904223`. Correcting that
line in isolation restores all four LC fixture gates before Opus; HE remains
broken. These diagnostic patches remain outside the tracked experiment.

Source license and packaging findings are recorded in the
[codec report](../codecs/RESULTS.md).
