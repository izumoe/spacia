The AAC fixtures contain generated sine tones, not third-party recordings.
Generated with FFmpeg 9.0.1 and macOS AudioToolbox, in ADTS framing:

ffmpeg -f lavfi -i sine=frequency=440:sample_rate=44100:duration=1 -ac 2 -c:a aac -b:a 96k -f adts tone-stereo.aac
ffmpeg -f lavfi -i sine=frequency=440:sample_rate=44100:duration=1 -f lavfi -i sine=frequency=880:sample_rate=44100:duration=1 -filter_complex '[0:a][1:a]join=inputs=2:channel_layout=stereo[out]' -map '[out]' -c:a aac -b:a 96k -f adts tone-split.aac
ffmpeg -f lavfi -i sine=frequency=880:sample_rate=32000:duration=1 -ac 1 -c:a aac -b:a 48k -f adts tone-mono.aac
ffmpeg -f lavfi -i sine=frequency=660:sample_rate=22050:duration=1 -ac 2 -c:a aac -b:a 64k -f adts tone-stereo-22050.aac
ffmpeg -f lavfi -i sine=frequency=660:sample_rate=44100:duration=1 -ac 2 -c:a aac_at -profile:a 4 -b:a 48k -f adts tone-he.aac
ffmpeg -f lavfi -i sine=frequency=330:sample_rate=44100:duration=1 -ac 2 -c:a aac_at -profile:a 28 -b:a 32k -f adts tone-he-v2.aac

ffprobe verifies these as AAC-LC stereo, AAC-LC mono, HE-AAC and HE-AACv2.
Tests check decoded energy and pitch after the actual AAC-to-Opus path;
valid framing alone cannot establish correct audio decoding.
