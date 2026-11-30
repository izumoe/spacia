# 0006: Built-in wall muffling with optional Sound Physics

Status: implemented; automated Fabric world checks verified on macOS arm64

The radio samples five paths from its source to the listener every five client ticks, within the existing 48-block audible radius. Minecraft's block traversal and actual collision shapes determine whether a path is open, crosses ordinary blocks or crosses wool. The source and listener cells are excluded. Traversal continues through ordinary blocks so wool behind stone still blocks the path.

Open paths transmit unchanged PCM. Ordinary blocked paths contribute 35% gain through a 1,200 Hz low-pass filter. Wool paths contribute zero, using Minecraft's wool, carpet, wool slab and wool stair tags. The five contributions are averaged, so gaps transmit sound and a complete wool barrier reaches exact silence. This is a gameplay rule requested for wool; ordinary wall thickness and material differences are not modeled.

Each emitter filters its own mono PCM on Minecraft's sound executor. Geometry stays on the client thread and publishes an immutable gain target. Gains ramp over approximately 100 ms to avoid clicks; a new source starts at its initial occlusion immediately. Existing queued audio can finish before a changed wall becomes silent. Clear audio bypasses filtering. Music ducking uses the same occlusion gain, restoring background music when wool silences the radio.

When Sound Physics Remastered is present and enabled, it handles ordinary environmental acoustics. Built-in PCM filtering retains only wool attenuation. A small optional bridge calls its public processSound API on Minecraft's sound executor, refreshing only the radio source every five position updates when Sound Physics's global moving-sound updates are disabled. Its enabled and moving-sound settings are read without changing them. Missing or incompatible integration falls back to built-in muffling. No Sound Physics implementation or binary is bundled.

The bridge was exercised against Sound Physics Remastered 1.5.4 for Minecraft 26.3. Its public API is a compatibility boundary to recheck on upgrades. Basic occlusion approximates transmission along nearby direct paths; it does not calculate diffraction or reflections. Optional environmental acoustics still need a subjective listening pass.

Evidence: tests load Minecraft's own wool tags and use real block states and collision shapes for stone, all wool colors, slabs, doors, gaps and vertical paths. PCM tests check unchanged clear samples, treble reduction, exact wool silence, initial source silence and transitions across audio buffers. The real PcmAudioStream adapter is included.

The Fabric client game test creates an integrated world, starts a real sound channel, changes walls and checks radio audibility, music recovery and cleanup. It passes with and without Sound Physics. Its opt-in live mode runs the actual stream command, receives a public MP3 station through the embedded moq-lite pipeline, verifies wool blocking and reopening, and stops the stream. Automated state and PCM checks establish the wiring; subjective sound quality, NeoForge world acoustics and other platforms remain unverified.
