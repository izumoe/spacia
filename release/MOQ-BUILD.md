# moq native sources and rebuilding

`dev.moq:moq-ffi-jvm:0.4.27` contains generated Kotlin bindings and four native
libraries. Its Maven sources jar contains only the bindings. The release source
bundle also supplies the complete native workspace as `dependencies/moq-0.4.27.tar.gz`,
from commit `49bde3ea0bad9df966a89a93136f788252ca0ae6` (`moq-ffi-v0.4.27`).
`dependencies.json` records the exact archive checksums.

The native workspace includes its `Cargo.lock`, Rust sources, build scripts,
and upstream release workflows. The bundle's `.crate` files are the complete
registry source archives for the union of the locked normal and build dependency
graphs for these shipped targets:

| Target | Native resource in the JVM jar |
| --- | --- |
| `aarch64-apple-darwin` | `darwin-aarch64/libmoq_ffi.dylib` |
| `x86_64-unknown-linux-gnu` | `linux-x86-64/libmoq_ffi.so` |
| `aarch64-unknown-linux-gnu` | `linux-aarch64/libmoq_ffi.so` |
| `x86_64-pc-windows-msvc` | `win32-x86-64/moq_ffi.dll` |

There are 386 registry packages and 16 workspace packages in that union.
Symphonia's AAC implementation and UniFFI components retain MPL-2.0; other
packages retain the licenses recorded in their source archives. Full preserved
notices, including OpenH264 and AWS-LC notices, are in
`notices/spatial-radio-moq/NOTICE.txt` and in each mod jar at
`META-INF/licenses/spatial-radio-moq/NOTICE.txt`.

## Build for the current host

Extract the archive, enter `moq-49bde3ea0bad9df966a89a93136f788252ca0ae6`, and
install the Rust toolchain pinned in its `rust-toolchain.toml` (1.98.1), together
with a native C/C++ compiler and linker. macOS needs Xcode command-line tools;
Windows needs the MSVC C++ build tools. Linux builds use a C/C++ toolchain,
CMake and libclang for the enabled native codec dependencies.

```sh
cargo build --locked --release --package moq-ffi
```

Keep the default `audio` and `video` features when rebuilding this published
artifact. The upstream `.github/workflows/release-shared-ffi.yml` and
`release-ffi.yml` record the publication configuration. The resulting library is
under `target/release/`. A target-specific build adds `--target <target>` and
places it under `target/<target>/release/`. Cross-compilation also requires that
target's C/C++ linker and Rust standard library.

Cargo can obtain the locked dependency versions from its registry. The matching
source archives are supplied in `dependencies/` so those sources are available
independently of the registry. The bundle does not include Rust, platform SDKs
or an offline copy of the registry index.

## Use a rebuilt native library

The published Kotlin binding supports an absolute-path override. Add this JVM
argument to the game or dedicated-server launch before the library is first used:

```text
-Duniffi.component.moq.libraryOverride=/absolute/path/to/libmoq_ffi.dylib
```

Use the `.so` or `.dll` path on Linux or Windows. This replaces the native
component without changing either mod jar. Keep the exported UniFFI API compatible
with the bundled Kotlin bindings. If changing that API, rebuild the bindings too
using the workspace's `rs/moq-ffi/build.sh` and the Kotlin packaging instructions
in its release workflows, then rebuild the mod against that replacement artifact.

The source inventory was checked with `cargo tree --locked --package moq-ffi
--target <target> --edges normal,build --prefix none --format '{p} {l}'` for
each target above. A native macOS ARM64 build with Rust 1.100.0 completed and
passed the packaged mod's native-loading smoke check through the override above,
including starting a moq server with the unmodified published Kotlin bindings.
Rebuilds for the other native targets were not performed locally. These source
and notice records do not grant additional patent rights or change any
dependency's license.
