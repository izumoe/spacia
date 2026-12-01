# Rebuilding and replacing the AAC connector

The source bundle contains the complete Lavaplayer 2.2.7 source tree and the
sources for its connector's non-system libraries. The native connector still
contains its upstream Opus and mpg123 code even though Spatial Radio uses
Concentus for Opus and JLayer for MP3.

| Source archive in `dependencies/` | Version |
| --- | --- |
| `lavaplayer-2.2.7.zip` | 2.2.7, commit `943194644f4025f7e753c2a8b6a246a5c2460a35` |
| `fdk-aac-2.0.0.zip` | 2.0.0, commit `2326faaf8f2cdf2c3a9108ccdaf1d7551aec543e` |
| `libsamplerate-0.1.9.zip` | 0.1.9, commit `f6730d03c3e7660bb6ecad8816f1b09c5825142a` |
| `mpg123-1.25.10.tar.bz2` | 1.25.10 |
| `opus-1.3.tar.gz` | 1.3 |
| `libvorbis-1.3.6.tar.gz` | 1.3.6 |
| `libogg-1.3.3.tar.gz` | 1.3.3 |

`dependencies.json` pins each download and its SHA-256 checksum. The archives
include their upstream license files; copies of the native dependency notices
also appear under `notices/`. These libraries retain their own licenses.

## Prepare the source tree

Unzip the source bundle, then run the following from the directory containing
`dependencies/`. This uses Python 3.12 or newer. It assembles the same layout
expected by the included upstream CMake files, without downloading source at
build time.

```sh
python3 - <<'PY'
from pathlib import Path
import shutil
import tarfile
import zipfile

work = Path("native-work")
work.mkdir(exist_ok=True)
archives = [
    "lavaplayer-2.2.7.zip", "fdk-aac-2.0.0.zip",
    "libsamplerate-0.1.9.zip", "mpg123-1.25.10.tar.bz2",
    "opus-1.3.tar.gz", "libvorbis-1.3.6.tar.gz", "libogg-1.3.3.tar.gz",
]
for name in archives:
    source = Path("dependencies") / name
    if name.endswith(".zip"):
        with zipfile.ZipFile(source) as archive:
            archive.extractall(work)
    else:
        with tarfile.open(source) as archive:
            archive.extractall(work, filter="data")

native = work / "lavaplayer-943194644f4025f7e753c2a8b6a246a5c2460a35/natives"
shutil.copytree(work / "fdk-aac-2326faaf8f2cdf2c3a9108ccdaf1d7551aec543e",
                native / "fdk-aac", dirs_exist_ok=True)
shutil.copytree(work / "libsamplerate-f6730d03c3e7660bb6ecad8816f1b09c5825142a/src",
                native / "samplerate/src", dirs_exist_ok=True)
for name, parent in [("opus-1.3", "opus"), ("mpg123-1.25.10", "mp3"),
                     ("libvorbis-1.3.6", "vorbis"), ("libogg-1.3.3", "vorbis")]:
    shutil.copytree(work / name, native / parent / name, dirs_exist_ok=True)
print(native)
PY
```

Keep the upstream files in `natives/fdk-aac/` and `natives/samplerate/` when
overlaying the dependency sources. They provide the connector-specific CMake
files and libsamplerate configuration. To change mpg123, edit the assembled
`natives/mp3/mpg123-1.25.10/` tree before building.

## Build on macOS or Linux

Install a C/C++ compiler, Make, CMake and a JDK. Set `JAVA_HOME` to the JDK so
CMake can find its JNI headers. Run these commands in the prepared source tree:

```sh
cd native-work/lavaplayer-943194644f4025f7e753c2a8b6a246a5c2460a35/natives

(cd opus/opus-1.3 && ./configure --disable-shared --enable-static --with-pic --disable-asm --disable-rtcd && make -j4)
(cd mp3/mpg123-1.25.10 && ./configure --disable-shared --enable-static --with-pic --with-cpu=generic && make -j4)
(cd vorbis/libogg-1.3.3 && ./configure --disable-shared --enable-static --with-pic)

mkdir -p libs/64
cp opus/opus-1.3/.libs/libopus.a libs/64/
cp mp3/mpg123-1.25.10/src/libmpg123/.libs/libmpg123.a libs/64/

export DIST_DIR="$PWD/dist/local"
cmake -S . -B build/local -DCMAKE_BUILD_TYPE=Release -DCMAKE_POLICY_VERSION_MINIMUM=3.5
cmake --build build/local --parallel 4
```

The output is `dist/local/libconnector.dylib` on macOS or
`dist/local/libconnector.so` on Linux. CMake compiles FDK AAC, libsamplerate,
libvorbis and libogg directly from the assembled sources and links them with
the static Opus and mpg123 libraries.

This uses portable C implementations rather than the upstream Gradle tasks'
hardcoded x86 build arguments. It produces a functional replacement, rather
than a byte-for-byte reproduction of an upstream binary. The CMake policy
argument lets CMake 4 configure the upstream files that declare a 3.0 minimum.

For Windows, the bundle includes the upstream Windows connector sources and
build configuration. A replacement can be built with a Windows C/C++ toolchain
and JNI headers, plus compatible Opus and mpg123 libraries. The supplied Unix
commands have not been verified with MSYS2 or MSVC; they are not a tested
Windows build recipe.

## Use a replacement library

Lavaplayer's existing native loader accepts an explicit library path. Add this
JVM argument to the process ingesting AAC: the dedicated server, or the client
when playing singleplayer.

```text
-Dlava.native.connector.path=/absolute/path/to/libconnector.dylib
```

Use the `.so` or `.dll` filename on the corresponding platform. This loads the
replacement directly, without changing the Spatial Radio jar or the nested
Lavaplayer jar. Rebuild the connector together with the library when changing
its ABI; the connector and all of its non-system dependencies are supplied as
source for this purpose.

The source-based relinking materials correspond to the route described in
mpg123's LGPL 2.1 section 6(a), with equivalent access alongside the binaries
as described in section 6(d). Retain the notices and the supplied license terms
when redistributing modifications. FDK AAC's separate source and modification
notice conditions still apply; its license grants no patent license.

## Verification

The preparation and build above were executed on macOS arm64 with the supplied
source versions. The resulting connector depended dynamically only on the
system C++ library and libSystem. It was loaded through the explicit-path
property and exercised with Spatial Radio's production AAC-to-Concentus path:
mono/stereo AAC-LC, 22.05 kHz AAC-LC, HE-AAC and HE-AACv2 all produced audible
PCM with the expected channels, pitch and 20 ms Opus timeline.

Linux and Windows native rebuilds have not been verified by this check. The
release's ordinary tests still exercise the packaged upstream binaries on
their respective CI platforms.
