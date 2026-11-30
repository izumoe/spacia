# 0001: Support Fabric and NeoForge

Status: accepted for bootstrap

The implementation plan targets Fabric. The project also needs NeoForge support. Use a shared `common` project for loader-independent code and separate loader projects for entry points and integrations. Build a jar for each loader using Fabric Loom and NeoForge ModDevGradle. This structure follows the [MultiLoader Template, 26.3 branch](https://github.com/jaredlll08/MultiLoader-Template/tree/26.3), whose build files are dedicated to the public domain under CC0.

This avoids maintaining two copies of the audio engine, while loader-specific registration and networking still require separate implementations and tests. Building both jars does not establish cross-loader multiplayer compatibility; payload registration and end-to-end behavior must be verified on mixed client/server pairs.

The template's 26.3 versions are the initial tested baseline. The NeoForge version is a beta. Audio, codec, transport, native packaging and license decisions remain open until tested prototypes exist.

Production NeoForge packaging requires more than a development launch. FML scans root packages when constructing module descriptors, so Java 25-only packages in LWJGL's multi-release jar were missing during discovery. JarJar now receives the equivalent Java 25 view while retaining Maven coordinates and notices. LWJGL native resources are merged into their respective core/Opus jars: library plugins load above game content, so native files placed in the mod's root were invisible to the library class loader. Artifact checks verify all platform resources and their original checksums in the owning modules.

Packaged dedicated servers for both loaders now pass actual MP3/AAC playback with two production Fabric clients, including station controls, fresh-token media recovery and player rejoining. This establishes those mixed pairs. Packaged NeoForge client playback and remote hosting remain acceptance checks. See [dedicated-server testing](../testing-dedicated.md).
