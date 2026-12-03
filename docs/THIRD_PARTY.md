# Third-party components

- jlibtorrent 2.1.3.0 ? https://github.com/frostwire/frostwire-jlibtorrent (MIT); bundled native libtorrent ? https://github.com/arvidn/libtorrent (BSD). Included notices are in [third-party/torrent](third-party/torrent/).
- yt-dlp ? https://github.com/yt-dlp/yt-dlp. The packaged executable is retained as a build input.
- youtubedl-android and FFmpeg Android artifacts ? https://github.com/JunkFood02/youtubedl-android. Gradle dependency versions are pinned in app/build.gradle.kts.
- Inter ? https://github.com/rsms/inter; Cairo ? https://github.com/Gue3bara/Cairo. Both font families have SIL Open Font License upstream.
- AndroidX, Coil, jsoup, Kotlin and Gradle dependencies are specified in the build scripts.

This private development snapshot preserves existing build inputs. Before public binary distribution, verify exact upstream artifact provenance and include all applicable license texts, copyright notices and corresponding-source obligations, including FFmpeg, bundled executable dependencies and fonts. This document is not a completed redistribution compliance audit.
