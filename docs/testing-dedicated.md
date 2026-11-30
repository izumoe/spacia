# Dedicated playback tests

These tests run packaged mods in a separate dedicated-server process with two production Fabric clients. They observe decoded PCM returned to native sound channels. No integrated server or development class directories supply the mod implementation.

Set `JAVA_HOME` to Java 25, then install the matching server runtimes from the repository root:

```sh
mkdir -p build/dedicated/fabric-server build/dedicated/neoforge-server
curl -fL https://meta.fabricmc.net/v2/versions/loader/26.3/0.19.5/1.1.2/server/jar \
  -o build/dedicated/fabric-server/fabric-server-launch.jar
curl -fL https://maven.neoforged.net/releases/net/neoforged/neoforge/26.3.0.1-beta/neoforge-26.3.0.1-beta-installer.jar \
  -o build/dedicated/neoforge-installer.jar
"$JAVA_HOME/bin/java" -jar build/dedicated/neoforge-installer.jar \
  --installServer build/dedicated/neoforge-server
```

The runner builds both jars and its separate client probe, downloads Minecraft assets through Gradle, and starts the clients automatically. It writes `eula=true` for these test instances. Run it only if you accept Minecraft's EULA. A graphical desktop is required.

```sh
python3 scripts/test_dedicated.py --loader fabric
python3 scripts/test_dedicated.py --loader neoforge \
  --stream-url https://icecast.radiofrance.fr/fip-hifi.aac
python3 scripts/test_dedicated.py --loader fabric \
  --stream-url https://icecast.radiofrance.fr/fip-lofi.aac --skip-build
```

Use `--skip-build` only when jars and launch metadata match the source. These commands use live public streams, so availability affects the result. Deterministic codec/HTTP/transport tests remain in `:common:test`.

Each run creates fresh worlds and client profiles under `build/dedicated/runs`. Minecraft's TCP listener binds loopback in offline mode on a randomly chosen port. Audio uses the same port number over UDP with game-issued capabilities, without a port override. Personal launcher profiles and development saves are untouched. Clients use names RadioTest1 and RadioTest2. Logs, status snapshots and a successful `passed.json` remain in the run directory; processes stop on success or failure.

The checks cover:

- Actual native audio connections using the configured Minecraft port number while both TCP clients remain connected.
- Both clients hearing a private station that stays hidden from the other owner's picker.
- Linked speakers sharing power while retaining individual volume.
- Another owner selecting the public station without receiving its source URL.
- Forced native media closure, a new authenticated connection and fresh PCM on all speakers.
- Player disconnect/rejoin while the other listener continues playing.

MP3 on Fabric, AAC-LC on NeoForge and HE-AAC on Fabric pass on macOS arm64. The NeoForge run also verifies its module-loader access to the pinned AAC native-format query. The matrix uses Fabric clients; packaged NeoForge client playback, remote hosting/NAT, hardware synchronization, subjective listening, long-duration memory measurements and other operating systems remain separate checks.
