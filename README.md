# Spatial Radio

Spatial Radio is a Minecraft 26.3 mod in early development. The goal is to play server-fetched internet radio as positional audio. The current project only initializes on Fabric and NeoForge; it does not play audio yet.

## Development

Install a Java 25 JDK, set `JAVA_HOME` to it, and run:

```sh
./gradlew build
./gradlew :fabric:runClient
./gradlew :neoforge:runClient
```

The loader jars are written to `fabric/build/libs` and `neoforge/build/libs`. Run the corresponding `runServer` task for a dedicated development server. The Fabric server requires accepting the Minecraft EULA in `fabric/runs/server/eula.txt` before it will start.

Shared code belongs in `common`; loader-specific integration belongs in `fabric` or `neoforge`. See the [architecture decision](docs/decisions/0001-multiloader.md) and [implementation plan](docs/implementation-plan.md).

The project license has not been chosen. NeoForge metadata uses `All Rights Reserved` as a placeholder.
