#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."

classpath_file="${1:-build/codec-prototypes/common-runtime-classpath.txt}"
if [[ ! -s "$classpath_file" ]]; then
    echo "Run ./gradlew :common:codecPrototypeClasspath first." >&2
    exit 2
fi
if [[ -n "${JAVA_HOME:-}" ]]; then
    javac="$JAVA_HOME/bin/javac"
    java="$JAVA_HOME/bin/java"
elif [[ -x build/tools/java25/bin/javac ]]; then
    javac=build/tools/java25/bin/javac
    java=build/tools/java25/bin/java
else
    javac=javac
    java=java
fi

mkdir -p build/codec-prototypes/jaad
work="$(mktemp -d build/codec-prototypes/jaad/run.XXXXXX)"
classpath="$(cat "$classpath_file")"
mkdir -p "$work/probe"
"$javac" -cp "$classpath" -d "$work/probe" experiments/jaad/JaadFixtureProbe.java

fetch_fork() {
    local name="$1" repository="$2" revision="$3"
    local source="$work/$name/source"
    git clone --quiet --depth=1 --filter=blob:none --no-checkout "https://github.com/$repository.git" "$source"
    git -C "$source" sparse-checkout set src/main/java
    git -C "$source" fetch --quiet --depth=1 origin "$revision"
    git -C "$source" checkout --quiet --detach "$revision"
    test "$(git -C "$source" rev-parse HEAD)" = "$revision"
    printf '%s %s %s\n' "$name" "$repository" "$revision" >> "$work/revisions.txt"
    mkdir -p "$work/$name/classes"
}

fetch_jar() {
    local name="$1" artifact="$2" checksum="$3"
    curl --fail --silent --show-error --location "https://repo.maven.apache.org/maven2/$artifact" -o "$work/$name.jar"
    echo "$checksum  $work/$name.jar" | shasum -a 256 --check
    printf '%s %s %s\n' "$name" "$artifact" "$checksum" >> "$work/revisions.txt"
}

fetch_fork dieter dieterstueken/JAADec 87fcec667e7ea17dea869627432f2a07f418914f
fetch_fork vavi umjammer/vavi-sound-aac e4dcdaf272a8ec8ce4c598d2df105f85e437b9cb
fetch_fork jcodec jcodec/jcodec 4ba922aca445c4df59f99e183c79d0538e5cb53f
fetch_jar sfuhrm de/sfuhrm/jaad/0.8.7/jaad-0.8.7.jar f6a179169c390e939d737435268406ff6d681af6c6e50a219ce473318174037f
fetch_jar jse io/github/jseproject/jse-spi-aac/1.1.0/jse-spi-aac-1.1.0.jar 93589fc06584baaaddd6eb3c0ea1afd1d833dd308d176bb7dfa63262442316a1

for name in dieter vavi; do
    source="$work/$name/source/src/main/java"
    rg --files "$source/net/sourceforge/jaad/aac" -g '*.java' > "$work/$name/sources.txt"
    if [[ "$name" = vavi ]]; then
        echo "$source/net/sourceforge/jaad/SampleBuffer.java" >> "$work/$name/sources.txt"
    fi
    "$javac" -d "$work/$name/classes" "@$work/$name/sources.txt" > "$work/$name/compile.log" 2>&1
done
source="$work/jcodec/source/src/main/java"
"$javac" -d "$work/jcodec/classes" -sourcepath "$source" "$source/net/sourceforge/jaad/aac/Decoder.java" > "$work/jcodec/compile.log" 2>&1

failures=0
for name in dieter vavi jcodec sfuhrm jse; do
    candidate="$work/$name/classes"
    if [[ "$name" = sfuhrm || "$name" = jse ]]; then candidate="$work/$name.jar"; fi
    if "$java" --enable-native-access=ALL-UNNAMED -Dorg.lwjgl.system.memoryBackend=ffm -Djoml.nounsafe=true \
            -cp "$work/probe:$candidate:$classpath" \
            radio.spacia.server.ingest.JaadFixtureProbe "$name" > "$work/$name-results.log" 2>&1; then
        :
    else
        failures=$((failures + 1))
    fi
    rg '^(PASS|FAIL|SUMMARY)' "$work/$name-results.log"
done
echo "Full metrics, errors and pinned revisions: $work"
echo "Candidates failing at least one fixture gate: $failures"
test "$failures" = 0
