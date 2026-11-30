# Listening sources

Both recordings are CC0. Downloads and derived clips stay under ignored
`build/codec-listening`; no audio binaries are added to the mod or repository.

| Clip | Recording | Source and rights |
| --- | --- | --- |
| Piano | First 20 seconds of J.S. Bach's Goldberg Variations, Aria, performed by Kimiko Ishizaka | [Open Goldberg project](https://opengoldbergvariations.org/) describes the recording as public domain. [SoniqTools](https://soniqtools.com/test-audio-files) supplies a lossless 30-second excerpt and identifies its CC0 release. |
| Speech | First 20 seconds of Greg Shapiro introducing himself; recorded by 1Veertje | [Original uploader's file page](https://commons.wikimedia.org/wiki/File:Greg_Shapiro_-_voice_-_en_-151127_184009.flac) dedicates the recording to the public domain under CC0. |

The download script checks SHA-256 before use. The 44.1 kHz source recordings
are converted once with FFmpeg to 48 kHz, signed 16-bit stereo PCM. The mono
speech source is duplicated into both channels. Every codec uses that exact
same input. Source gain is preserved; there is no per-file normalization.
Original and converted input hashes and FFmpeg's version are recorded locally.

The piano excerpt covers sparse attacks and long decays. The speech clip covers
natural voice and sibilants. They are a small initial listening set, not a broad
perceptual codec validation. No human listening verdict is implied by automated
signal measurements.

From the repository root, with Java 25, FFmpeg, curl and shasum installed:

```sh
bash experiments/codecs/listening/prepare.sh
./gradlew :common:codecListeningComparison --args='build/codec-listening/results build/codec-listening/piano.wav build/codec-listening/speech.wav'
```

The comparison writes a reference plus native/native, Concentus/native,
native/Concentus and Concentus/Concentus WAVs for each source. All use 96 kbit/s,
48 kHz stereo and 20 ms packets. Declared encoder lookahead is removed and the
tail is flushed, so each WAV has the exact input sample count. The CSV records
the resulting clipping, levels and a simple waveform error metric. These do not predict
audibility or replace listening. Start at a comfortable listening volume.

The convenience `*-native-then-concentus.wav` files contain 20 seconds of native
encoder/native decoder output, one second of silence, then the same 20 seconds
with Concentus encoding and decoding. These retain the exact samples from the
separate WAVs. Their fixed order is disclosed; this is an A/B comparison, not a
blind ABX test.
