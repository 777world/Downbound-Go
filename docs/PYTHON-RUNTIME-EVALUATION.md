# Python and QuickJS replacement evaluation

The first source-built FFmpeg integration passed all three ABI builds. The existing 0.18.1 Python archive includes GNU Readline, GDBM and other native libraries without included license records, so replacing FFmpeg alone does not clear redistribution.

This branch evaluates the publisher's CPython 3.14.10 Android packages (ARM64 and x86-64) with pinned SHA-256 checksums and a new minimal C CLI launcher built with Android NDK r28. The ZIP layout matches the existing extractor wrapper's PYTHONHOME, library path and CA bundle locations. The CA bundle comes from the publisher's bundled pip wheel. No Python binaries from the old archive are copied into this evaluation runtime.

QuickJS-ng 0.18.0 is built from pinned upstream source on all three ABIs, with source archive, license, configuration, ELF records and checksums.

References:
- https://www.python.org/downloads/release/python-31410/
- https://github.com/python/cpython/tree/b703b2c5e704341d61e367b9b940b77ed11dded0/Android
- https://github.com/beeware/cpython-android-source-deps
- https://github.com/quickjs-ng/quickjs/tree/d7215b0ad3fc2c562e8317fd9bca058fd4863804

Outstanding: CPython ARMv7 source build, third-party dependency notices and source records, optional Python packages (Mutagen and PyCryptodomex), in-app wrapper integration, runtime imports and HTTPS verification, yt-dlp extraction/merge tests, actual Android devices and final packaging. This branch does not publish or sign an APK. The existing app and main remain unchanged.

## Combined application build

The app now compiles the pinned youtubedl-android Kotlin sources directly instead of importing the old native AAR. The replacement uses CPython 3.14.10, QuickJS-ng 0.18.0 and source-built FFmpeg 7.1.6. ARM64 and x86-64 evaluation APKs compiled locally; 277 tests passed, lint had zero errors (95 warnings, 5 hints), and both passed APK/ELF alignment and byte-exact packaged-runtime verification. Sizes were 62,031,843 and 62,329,440 bytes respectively. The new ARMv7 build uses six pinned dependency archives, with the older libffi/xz hashes computed from the publisher's release assets. This three-architecture CI pipeline and installed-app emulator test still require execution. No device was connected at this check. The 64-bit-only Gradle switch is explicitly for local evaluation; normal builds require all three runtime sets. Production signing is unchanged and remains restricted to main.

The existing source-only v0.28.8 release refers to an older source commit. Do not attach binaries built from this branch to that immutable release tag without correcting the version and source association. Full dependency notice review, permanent corresponding-source distribution for FFmpeg, and end-to-end media/network compatibility are not yet complete. No release clearance is asserted.
