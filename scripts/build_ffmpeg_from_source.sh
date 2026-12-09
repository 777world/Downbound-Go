#!/usr/bin/env bash
# Build a self-contained Android FFmpeg/FFprobe pair from pinned source.
# Evaluation only: network access and optional external codecs are intentionally excluded.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ndk="${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to NDK r28c}"
tool="$ndk/toolchains/llvm/prebuilt/linux-x86_64"
rev=bfc1195a2bc9b3d88cd4d1fddfb23193a6ef08ee
src="${FFMPEG_SOURCE:?Set FFMPEG_SOURCE to a clean checkout of the pinned revision}"
out="${1:?Specify a new output directory}"
test "$(git -C "$src" rev-parse HEAD)" = "$rev"
test -z "$(git -C "$src" status --porcelain)"
test "$(cat "$src/RELEASE")" = "7.1.6"
release_version="$(cat "$src/RELEASE")"
grep -Eq '^Pkg.Revision *= *28\.2\.13676358$' "$ndk/source.properties"
test ! -e "$out"
mkdir -p "$out"
out="$(cd "$out" && pwd)"
mkdir "$out/build" "$out/bin" "$out/records" "$out/source"
# Build from an archived source tree, not a shallow Git worktree. FFmpeg's
# version.sh uses VERSION in preference to git describe. Record this generated
# build input explicitly and include it in the corresponding-source archive.
git -C "$src" archive --format=tar "$rev" | tar -xf - -C "$out/source"
src="$out/source"
printf '%s\n' "$release_version" > "$src/VERSION"
test "$(sh "$src/ffbuild/version.sh" "$src")" = "$release_version"
tar -C "$out" --transform='s,^source,ffmpeg-7.1.6,' -czf "$out/ffmpeg-7.1.6-source.tar.gz" source
abi="${ANDROID_ABI:-arm64-v8a}"
case "$abi" in
 arm64-v8a) arch=aarch64; triple=aarch64-linux-android;;
 armeabi-v7a) arch=arm; triple=armv7a-linux-androideabi;;
 x86_64) arch=x86_64; triple=x86_64-linux-android;;
 *) echo "Unsupported ABI: $abi" >&2; exit 1;;
esac
cc="$tool/bin/${triple}25-clang"
test -x "$cc"
cd "$out/build"
flags=(
 --target-os=android --arch="$arch" --enable-cross-compile
 --cc="$cc" --cxx="$tool/bin/${triple}25-clang++"
 --ar="$tool/bin/llvm-ar" --nm="$tool/bin/llvm-nm"
 --ranlib="$tool/bin/llvm-ranlib" --strip="$tool/bin/llvm-strip"
 --sysroot="$tool/sysroot"
 --disable-autodetect --enable-gpl --enable-version3
 --enable-static --disable-shared --enable-pic
 --disable-network --disable-avdevice --disable-ffplay
 --disable-doc --disable-debug --enable-small --disable-x86asm
 --extra-cflags=-fPIE --extra-ldflags='-pie -Wl,-z,max-page-size=16384'
)
printf '%q ' "${flags[@]}" > "$out/records/configure-flags.txt"
printf '\n' >> "$out/records/configure-flags.txt"
"$src/configure" "${flags[@]}" 2>&1 | tee "$out/records/configure.log"
make -j"${BUILD_JOBS:-2}" ffmpeg ffprobe 2>&1 | tee "$out/records/build.log"
for name in ffmpeg ffprobe; do
 cp "$name" "$out/bin/lib$name.so"
 "$tool/bin/llvm-strip" --strip-unneeded "$out/bin/lib$name.so"
 "$tool/bin/llvm-readelf" -h -l -d "$out/bin/lib$name.so" > "$out/records/$name.elf.txt"
done
cp config.h ffbuild/config.mak ffbuild/config.log "$out/records/"
cp "$ndk/source.properties" "$out/records/ndk-source.properties"
"$cc" --version > "$out/records/compiler.txt"
cp "$src/VERSION" "$out/records/VERSION"
cp "$src/COPYING.GPLv3" "$out/records/"
cp "$root/scripts/build_ffmpeg_from_source.sh" "$out/records/"
printf '%s\n' "$rev" > "$out/records/source-revision.txt"
printf '%s\n' "$release_version" > "$out/records/reported-version.txt"
if ! grep -Fx '#define FFMPEG_VERSION "7.1.6"' libavutil/ffversion.h; then
    cat libavutil/ffversion.h >&2
    echo "Unexpected generated FFmpeg version header" >&2
    exit 1
fi
cp libavutil/ffversion.h "$out/records/"
python3 - "$out/bin" <<'PY'
import pathlib,struct,sys
for p in pathlib.Path(sys.argv[1]).glob("*.so"):
    b=p.read_bytes()
    assert b[:4]==b"\x7fELF" and b[5]==1, p
    if b[4]==2:
        phoff=struct.unpack_from("<Q",b,32)[0]
        entsize,num=struct.unpack_from("<HH",b,54)
        for i in range(num):
            off=phoff+i*entsize
            typ,flags,offset,vaddr,paddr,filesz,memsz,align=struct.unpack_from("<IIQQQQQQ",b,off)
            if typ==1:
                assert align>=16384 and offset%16384==vaddr%16384,(p,align)
    print("ELF alignment checked:",p.name)
PY
(cd "$out" && sha256sum bin/*.so ffmpeg-7.1.6-source.tar.gz records/* > SHA256SUMS.txt)
echo "Source-built FFmpeg experiment complete; runtime acceptance still required."
