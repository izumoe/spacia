#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../../.."

directory=build/codec-listening
mkdir -p "$directory/sources"
curl --fail --silent --show-error --location \
    https://soniqtools.com/assets/audio/test-audio-flac-16bit-44khz.flac \
    -o "$directory/sources/goldberg-aria.flac"
curl --fail --silent --show-error --location \
    'https://commons.wikimedia.org/wiki/Special:Redirect/file/Greg_Shapiro_-_voice_-_en_-151127_184009.flac' \
    -o "$directory/sources/greg-shapiro.flac"
echo 'e34f03f95e803a9ab3c5ff147ba7e710e6512a939784832df1991ea2e6f83583  build/codec-listening/sources/goldberg-aria.flac' | shasum -a 256 --check
echo '2a77d2a599aa24a20b899c320d645136ac7507debc024e4c47a27d69accc0c67  build/codec-listening/sources/greg-shapiro.flac' | shasum -a 256 --check

# Every codec receives this same resampling and mono-to-stereo conversion.
# Preserve source gain; there is no loudness normalization or per-codec gain.
ffmpeg -v error -y -i "$directory/sources/goldberg-aria.flac" -t 20 -ar 48000 -ac 2 -c:a pcm_s16le "$directory/piano.wav"
ffmpeg -v error -y -i "$directory/sources/greg-shapiro.flac" -t 20 -ar 48000 -ac 2 -c:a pcm_s16le "$directory/speech.wav"
ffmpeg -version > "$directory/sources/ffmpeg-version.txt"
shasum -a 256 "$directory/piano.wav" "$directory/speech.wav" > "$directory/sources/input-wav-sha256.txt"
echo "Prepared $directory/piano.wav and $directory/speech.wav"
