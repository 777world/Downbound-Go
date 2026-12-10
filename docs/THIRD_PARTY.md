# Third-party source and notices

The rebuilt Android distribution replaces both native archives from the earlier youtubedl-android AARs. The old 0.28.8 source-only tag remains historical; do not attach the old runtime APK to it.

## Rebuilt distribution (0.28.9)

- FFmpeg/FFprobe 7.1.6, revision bfc1195a2bc9b3d88cd4d1fddfb23193a6ef08ee, built from source with Android NDK r28. GPL version 3; the full producing source and build configuration are included in the release source bundle for each ABI. No legacy FFmpeg AAR or external codec package is used. FFmpeg networking is disabled; media requiring external codecs or FFmpeg network input may be unavailable.
- CPython 3.14.10: official Python Software Foundation Android packages for ARM64 and x86-64, and pinned CPython source build for ARMv7. Source revision b703b2c5e704341d61e367b9b940b77ed11dded0. Python's PSF license and the licenses of its dependencies (bzip2, libffi, OpenSSL, SQLite, liblzma, zstd, Expat and bundled Python packages) accompany the distribution. The upstream source versions and Android dependency recipes are locked in scripts/release-source-lock.json and scripts/python-armv7-deps.json. The runtime also carries the original CA bundle license (MPL 2.0); its source-form certificate bundle is in the runtime ZIP.
- QuickJS-ng 0.18.0, d7215b0ad3fc2c562e8317fd9bca058fd4863804, compiled from pinned source; MIT. Source archive, configuration and license included.
- youtubedl-android 0.18.1 Kotlin wrapper, d725d5c9a18c3a99a13ee0308bf78275dc310760, compiled from the source retained in this repository, with GPL-3.0 and modification notices.
- yt-dlp 2026.12.06 (8e2116f51251506f0f041f089695a375b528ed4b) and yt-dlp-ejs 0.9.0 (5af8de3bb853104ef77f0718d3f08cd75e7735f6), upstream source and licenses supplied. The bundled yt-dlp ZIP hash is pinned by AVYtdlpUpdates.
- jlibtorrent 2.1.3.0/libtorrent: MIT/BSD notices in app/src/main/assets/third-party/torrent and docs/third-party/torrent. Existing torrent binaries remain unchanged.
- Android C++ runtime: Apache-2.0 with LLVM exceptions; docs/third-party/llvm-libcxx-NOTICE.txt.
- Cairo and Inter: SIL OFL notices in app/src/main/assets/third-party/fonts.

The release workflow verifies the staged runtime bytes, archives the exact application revision and pinned upstream source archives, and supplies the per-ABI native producing-source records in Downbound-Go-0.28.9-Sources.zip. The sources and APKs are distributed together, not through temporary CI links. The scripts and checksums are included for inspection and rebuilding.

The historical source-provenance uncertainty for the previous native AAR is not a compliance assertion for that older binary. The new source collection replaces the old AAR rather than removing its warning without evidence. Distribution review here documents source and notice packaging; it is not a formal legal opinion.
