# Release sources

Each release includes the Fabric and NeoForge mod jars, `SHA256SUMS`, and
`spatial-radio-<version>-sources.zip`. Download them from the same release:
https://github.com/izumoe/spacia/releases

Verify the downloads with `sha256sum --check SHA256SUMS` (or
`shasum -a 256 --check SHA256SUMS` on macOS), then extract the source bundle.

The bundle contains:

- `spatial-radio-<version>-project.zip`: the complete tracked project at the
  release commit, including its build scripts and EUPL 1.2 license. The Git
  archive's ZIP comment records that commit. Extract it and run `./gradlew build`
  with Java 25 to build both loaders. Minecraft and its dependencies are obtained
  by Gradle and retain their own terms.
- `dependencies.json`: exact source URLs, SHA-256 hashes and the source archives
  corresponding to every embedded JVM dependency. moq's native sources include
  the locked registry crates used across its four bundled desktop targets.
- `dependencies/`: the actual source archives named by that manifest. These are
  copies of the source, rather than a list of links or a promise to supply it.
- `notices/`: dependency copyright and license texts, also included in the mod
  jars. Dependencies keep their original licenses; the project's EUPL does not
  replace them.
- `NATIVE-BUILD.md` and `MOQ-BUILD.md`: native rebuild and replacement instructions.

JLayer's MP3 decoder is used under LGPL 2.1, selected under its published
version-2-or-later permission. To modify it, extract
`dependencies/jlayer-1.0.1-sources.jar` into a working directory and edit the
`javazoom/jl` Java sources. Compile them with Java 25's `javac --release 8`:

```sh
find javazoom -name '*.java' > java-sources.txt
javac --release 8 -d classes @java-sources.txt
jar --create --file jlayer-1.0.1-modified.jar -C classes .
```

Retain any non-Java resources from the source archive in the same paths inside
the rebuilt jar. The published sources compile with this command and the rebuilt
decoder has been checked against the supplied MP3 fixture.

Install the replacement into a local Maven repository with Maven's
`install:install-file`, using group `javazoom`, artifact `jlayer`, version
`1.0.1-modified` and packaging `jar`. In the extracted project's
`build-logic/src/main/groovy/multiloader-common.gradle`, add `mavenLocal()` before
`mavenCentral()` and change the JLayer coordinate to
`javazoom:jlayer:1.0.1-modified`. Run `./gradlew build` to rebuild both mods;
the existing Fabric and NeoForge embedding loops continue to handle the Maven
artifact. The complete project and dependency sources are supplied for this
rebuild; recipients may modify those LGPL components and debug their changes.
Before redistributing a changed dependency, update the source manifest and
artifact verification expectations to identify the replacement version and source.

For AAC, follow the tested native-library replacement route in `NATIVE-BUILD.md`;
it does not require modifying the mod jar. The FDK license includes no patent
license. This distribution does not grant patent rights beyond those provided
by the individual dependencies.
