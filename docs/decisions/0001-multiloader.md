# 0001: Support Fabric and NeoForge

Status: accepted for bootstrap

The implementation plan targets Fabric. The project also needs NeoForge support. Use a shared `common` project for loader-independent code and separate loader projects for entry points and integrations. Build a jar for each loader using Fabric Loom and NeoForge ModDevGradle. This structure follows the [MultiLoader Template, 26.3 branch](https://github.com/jaredlll08/MultiLoader-Template/tree/26.3), whose build files are dedicated to the public domain under CC0.

This avoids maintaining two copies of the audio engine, while loader-specific registration and networking still require separate implementations and tests. Building both jars does not establish cross-loader multiplayer compatibility; payload registration and end-to-end behavior must be verified on mixed client/server pairs.

The template's 26.3 versions are the initial tested baseline. The NeoForge version is a beta. Audio, codec, transport, native packaging and license decisions remain open until tested prototypes exist.
