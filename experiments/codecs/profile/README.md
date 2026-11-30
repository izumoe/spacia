# In-game codec profiling

This opt-in test mod compares native Opus and Concentus in separate real Fabric
server/client JVMs. The production FDK AAC decoder, HTTP ingest, moq-lite,
playback clock and OpenAL path remain in use. Concentus is the production Opus
codec. The native reference libraries, profiling classes and codec-selection
properties remain confined to the comparison tools.

## Run

Prerequisites: Java 25, Python 3, FFmpeg, the listening inputs, and a working
Fabric 26.3 server installation under `build/dedicated/fabric-server`. The tested
installation uses Fabric Loader 0.19.5 and installer 1.1.2. Run that installation
once to populate its libraries and `.fabric` files. The profiler reuses those
files, but creates fresh worlds, configs and client profiles under ignored
`build/codec-profile/runs`; it does not use personal launcher profiles.

From the repository root, set `JAVA_HOME` to the Java 25 JDK, then:

```sh
bash experiments/codecs/listening/prepare.sh
ffmpeg -v error -y -i build/codec-listening/piano.wav -c:a aac -b:a 128k -f adts build/codec-listening/profile.aac
./gradlew :fabric:codecProfileTest :fabric:prepareCodecProfile
python3 scripts/profile_codecs.py --skip-build --seconds 45 --warmup 20 --repeats 2
python3 scripts/analyze_codec_jfr.py build/codec-profile/runs/RUN_ID
```

Keep the test client in the world, without menus or overlays. Switching to
another app is fine; minimizing or pausing invalidates the frame sample. Keep
the computer awake and avoid other heavy workloads during measurement. A short
smoke check can use `--scenario native-1 --seconds 5 --warmup 5`.

Both processes use a 1 GiB maximum heap. The client renders at 640x480, capped at
60 FPS, with VSync off and AFK limiting disabled. Each condition starts fresh
JVMs and a flat world with seed 18793. The runner creates one or four stations
through the real client/server radio controls, with one speaker per station.
Each receives the same repeating AAC piano fixture over local HTTP. Two repeats
reverse codec order: native/Concentus, then Concentus/native.

## Measurements and checks

The runner retains JFR recordings, GC/safepoint logs, exact measurement windows,
game audio state and raw results. It requires the expected number of active
speakers, sustained nonsilent PCM, stable media connections and sound sources,
zero timeline clears, and actual codec-call counters matching the selected
backend. A timeline underrun clears the production clock and fails this check.
Menus, overlays, pauses, throttling and sample overflow invalidate frame data.
Bad frame times remain in valid results; they are not filtered out.

Frame intervals run from one real `Minecraft.runTick` start to the next, so they
include frame pacing and presentation. Heap peaks are sampled once per second.
GC MXBean totals are retained, but can include concurrent collection time.
The JFR analyzer separately extracts actual `jdk.GCPhasePause` events that
intersect the measured window. It records full pause duration and the portion
inside the window, and does not count concurrent GC duration as a pause.

The diagnostic also records `radio.spacia.FramePresentation` around the exact
`GlSurface.present()` call to `SDL_GL_SwapWindow`. It reuses one JFR event object
per surface, records without stack traces and adds no event allocation per
frame. The analyzer reports presentation percentiles separately from frame
intervals and GC. A zero presentation-event count in an older recording means
that timing was unavailable, not that presentation took zero time.

Managed mode uses the production codec directly. Native mode redirects calls to
the test-only `NativeOpusCodec`, while the managed production wrapper initializes
and closes normally. Those one-time managed allocations remain in native
reference runs. `prepareCodecProfile` exports native reference libraries for the
runner's classpaths; they are not dependencies of the production mod. The older
recordings below predate this inversion and retain their original artifact
hashes. A test-only address-policy
mixin permits loopback for the HTTP fixture; other addresses retain the
production checks. Neither override is part of the distributable mods.

This small flat-world workload is a local comparison, not a modpack benchmark,
long-term leak test or guarantee for other hardware. JFR and the test controller
add overhead to both codec paths.

Measurement helpers are checked with:

```sh
./gradlew :fabric:codecProfileTest
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s scripts/tests -p 'test_*codec*.py'
```

The Python GC tests use selected events from an actual JDK 25 G1 recording.
Presentation parsing uses events serialized by the real reusable-event test.

The recorded local comparison and warmed diagnostic pair are in
[RESULTS.md](RESULTS.md).
