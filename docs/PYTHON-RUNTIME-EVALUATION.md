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
