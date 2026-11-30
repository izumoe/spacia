# Development changelog

## Bootstrap

- Added a shared project and Fabric and NeoForge loader entry points for Minecraft 26.3 and Java 25.
- Added a Gradle wrapper and CI build.
- Built both loader jars with Java 25 and launched both development clients on macOS arm64.
- Started the NeoForge development server. The Fabric development server loaded the mod and stopped at the Minecraft EULA prompt; a full startup remains to be verified.
- No audio or gameplay features are implemented. Dependency selection and the phase 0 exit criteria remain open.
