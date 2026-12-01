Spatial Radio AAC dependency notices

The bundled dev.arbjerg:lavaplayer, lava-common and lavaplayer-natives
artifacts are version 2.2.7. Only the low-level AAC decoder is used; their
HTTP, track-player and source-manager dependencies are excluded.

Lavaplayer Java/JNI wrapper: Apache License 2.0, reproduced in lavaplayer.txt.
Source: https://github.com/lavalink-devs/lavaplayer/tree/2.2.7

The connector binaries contain additional libraries with separate licenses.
Versions below are the upstream 2.2.7 native build's declared versions:
https://github.com/lavalink-devs/lavaplayer/blob/2.2.7/natives/build.gradle

FDK AAC 2.0.0: Fraunhofer FDK AAC license, reproduced in fdk-aac.txt.
Source: https://github.com/mstorsjo/fdk-aac/tree/v2.0.0
Archive: https://github.com/mstorsjo/fdk-aac/archive/refs/tags/v2.0.0.zip
This license has source-availability requirements and grants no patent license.

mpg123 1.25.10: LGPL 2.1, upstream COPYING reproduced in mpg123.txt.
Source: https://www.mpg123.de/download/mpg123-1.25.10.tar.bz2

libsamplerate 0.1.9: BSD 2-Clause, reproduced in libsamplerate.txt.
Source: https://github.com/libsndfile/libsamplerate/tree/0.1.9

Opus 1.3: BSD 3-Clause, reproduced in opus.txt, with its upstream notices.
Source: https://github.com/xiph/opus/tree/v1.3

libvorbis 1.3.6: BSD 3-Clause, reproduced in vorbis.txt.
Source: https://github.com/xiph/vorbis/tree/v1.3.6

libogg 1.3.3: BSD 3-Clause, reproduced in ogg.txt.
Source: https://github.com/xiph/ogg/tree/v1.3.3

The connector binaries and these dependencies are used without modification.
Their authors do not endorse Spatial Radio. Complete sources and rebuild/relink
instructions accompany the mod jars in spatial-radio-<version>-sources.zip at:
https://github.com/izumoe/spacia/releases

The source bundle's dependencies.json identifies the exact archives and hashes.
NATIVE-BUILD.md explains source assembly, a verified macOS arm64 rebuild and the
existing native-library path override for replacement without modifying the mod.
Dependency licenses and FDK AAC's separate patent terms remain in effect.
