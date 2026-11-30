# 0002: Stream mono PCM through Minecraft's sound channels

Status: implemented; in-world listening checks pending

Use a stationary vanilla `SoundInstance` for each positional PCM source. Supply 48 kHz signed 16-bit mono samples through `PcmBuffer`, which bounds unread audio and drops old samples on overflow. Its consumer pads underruns with silence and never waits for a producer. PCM generation and decoding belong on workers.

Both loaders expose stream replacement hooks. Fabric API's `FabricSoundInstance.getAudioStream` and NeoForge's `SoundInstance.getStream` dispatch to methods on `PcmSound`. A second redirect on Fabric's stream-loading call conflicts with Fabric Sound API; the implementation uses the existing hook instead.

Minecraft owns the OpenAL context, source pool, sound executor, listener orientation and category/master volume. `PcmSound` applies a smoothstep fade over 48 blocks and disables the built-in distance attenuation. Its fixed position remains stable as the listener moves. Vanilla sound stopping and reload close the stream and its PCM buffer. World changes and explicit stopping also close the source.

The channel normally queues four one-second buffers. A client-only mixin changes the read size to 100 ms for `PcmAudioStream` alone; the stream also caps reads at that size. This bounds its native prebuffer to roughly 400 ms. The PCM producer queue has a separate capacity and contributes additional latency.

Tests cover sample order, bounded overflow, underrun silence, closure, epoch clearing, coherent test-tone production and attenuation boundaries. Both Fabric and NeoForge started successfully with the stream hooks, client payload handlers and OpenAL initialized on macOS arm64. In-world playback, movement, pause, device switching and reload still require manual verification: the available computer-use interface cannot select the running Java game window.

Optional Sound Physics Remastered remains an experiment. Its [26.3 source](https://github.com/henkelmax/sound-physics-remastered/tree/3d10807d95167fd81960de070121d54bb3518764) observes vanilla `SoundEngine` and `Channel` playback, which this design retains. An initial Fabric startup experiment with the official 1.5.4+26.3 binary reached Sound Physics EFX initialization and the vanilla sound engine startup without a mixin conflict. In-world occlusion and reverb behavior still require listening tests. The temporary test binary was removed afterward. No Sound Physics implementation is copied or bundled.
