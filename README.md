# Spatial Radio

Play live internet radio in Minecraft 26.3 on Fabric and NeoForge through placeable radios and speakers!

## Cool features

- Radios and speakers: Craft a radio, bookshelf speaker (with an optional stand), floorstanding speaker, or omnidirectional multiroom speaker.
- Saved stations: Add direct public MP3 or AAC stream URLs as private or public stations (note that playlists, HLS, and MP4 files are unsupported).
- Multiroom linking: Group speakers across rooms to sync music.
- Room-aware audio: Sound goes where you point, is muffled behind a wall, stops completely behind wool, and can duck Minecraft's music automatically. Works with Sound Physics Remastered.

Requires Fabric API on Fabric. Supports Windows (x64), Linux (x64), and Apple Silicon macOS (Intel Macs are unsupported).

## Dedicated Servers

Singleplayer works out of the box. On a dedicated server, radio audio uses **UDP** on the same port as Minecraft's **TCP** `server-port`, so open or forward both protocols (for example, TCP and UDP `25565`).

To use a different audio port or public address, pass these JVM flags:

```sh
-Dspatialradio.port=25566
-Dspatialradio.host=radio.example.com
```

## Building from Source

Requires a Java 25 JDK:

```sh
./gradlew build
```

Gradle will output the loader jars to `fabric/build/libs` and `neoforge/build/libs`.
