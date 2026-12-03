#!/usr/bin/env python3
from __future__ import annotations

import argparse
import copy
import hashlib
import io
import os
import re
import shutil
import stat
import struct
import subprocess
import tempfile
import urllib.request
import zipfile
from pathlib import Path

VERSION = "0.18.1"
SOURCE_AAR_SHA256 = "0a87ffa6cf912b0fe76c1a99b9107f543ee2f247935fae2c71f0822eb7bc5f49"
LIBWEBP_COMMIT = "4fa21912338357f89e4fd51cf2368325b59e9bd9"
REPLACEMENTS = (
    "libsharpyuv.so",
    "libwebp.so",
    "libwebpdecoder.so",
    "libwebpdemux.so",
    "libwebpmux.so",
)
ABIS = ("arm64-v8a", "x86_64")
MAVEN_URL = (
    "https://repo.maven.apache.org/maven2/io/github/junkfood02/"
    f"youtubedl-android/ffmpeg/{VERSION}/ffmpeg-{VERSION}.aar"
)


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def run(args: list[str], *, capture: bool = False) -> str:
    print("+", " ".join(str(x) for x in args), flush=True)
    result = subprocess.run(
        [str(x) for x in args],
        check=True,
        capture_output=capture,
        text=capture,
    )
    return result.stdout if capture else ""


def elf_load_alignments(data: bytes) -> list[int]:
    if data[:4] != bytes([127, 69, 76, 70]):
        raise ValueError("Not an ELF shared library")
    if len(data) < 64 or data[5] not in (1, 2):
        raise ValueError("Invalid ELF header")
    endian = "<" if data[5] == 1 else ">"
    if data[4] == 2:
        phoff = struct.unpack_from(endian + "Q", data, 32)[0]
        entsize, count = struct.unpack_from(endian + "HH", data, 54)
        fmt = endian + "IIQQQQQQ"
    elif data[4] == 1:
        phoff = struct.unpack_from(endian + "I", data, 28)[0]
        entsize, count = struct.unpack_from(endian + "HH", data, 42)
        fmt = endian + "IIIIIIII"
    else:
        raise ValueError("Unsupported ELF class")
    expected_size = struct.calcsize(fmt)
    if entsize < expected_size or phoff + entsize * count > len(data):
        raise ValueError("Invalid ELF program-header table")
    alignments = []
    for index in range(count):
        values = struct.unpack_from(fmt, data, phoff + index * entsize)
        if values[0] == 1:  # PT_LOAD
            alignments.append(values[-1])
    return alignments


def require_16k_elf(data: bytes, label: str) -> None:
    alignments = elf_load_alignments(data)
    if not alignments or any(value < 16384 for value in alignments):
        raise RuntimeError(f"{label} is not 16 KB ELF-aligned: {alignments}")


def source_revision(source: Path) -> str:
    if (source / ".git").exists():
        return subprocess.run(
            ["git", "-C", str(source), "rev-parse", "HEAD"],
            check=True,
            capture_output=True,
            text=True,
        ).stdout.strip()
    marker = source / "UPSTREAM.txt"
    if marker.is_file():
        match = re.search(
            r"(?im)^Commit:\s*([0-9a-f]{40})\s*$",
            marker.read_text(encoding="utf-8"),
        )
        if match:
            return match.group(1)
    raise RuntimeError(
        "Cannot verify libwebp source revision; use a pinned Git checkout "
        "or provide UPSTREAM.txt."
    )


def llvm_tools(ndk: Path) -> tuple[Path, Path]:
    host = "windows-x86_64" if os.name == "nt" else "linux-x86_64"
    suffix = ".exe" if os.name == "nt" else ""
    bindir = ndk / "toolchains" / "llvm" / "prebuilt" / host / "bin"
    readelf = bindir / f"llvm-readelf{suffix}"
    nm = bindir / f"llvm-nm{suffix}"
    if not readelf.is_file() or not nm.is_file():
        raise RuntimeError(f"NDK LLVM inspection tools not found under {bindir}")
    return readelf, nm


def dynamic_metadata(path: Path, readelf: Path, nm: Path) -> tuple[str, tuple[str, ...], set[str]]:
    dynamic = run([readelf, "--dynamic", "--wide", path], capture=True)
    soname_match = re.search(r"\(SONAME\).*?\[(.*?)\]", dynamic)
    if not soname_match:
        raise RuntimeError(f"{path.name}: DT_SONAME is missing")
    needed = tuple(sorted(re.findall(r"\(NEEDED\).*?\[(.*?)\]", dynamic)))
    symbols = run(
        [nm, "--dynamic", "--defined-only", "--format=posix", path],
        capture=True,
    )
    exports = set()
    for line in symbols.splitlines():
        fields = line.split()
        if len(fields) >= 2:
            exports.add(fields[0])
    return soname_match.group(1), needed, exports


def verify_abi_compatibility(
    original: bytes,
    replacement: bytes,
    name: str,
    readelf: Path,
    nm: Path,
    scratch: Path,
) -> None:
    original_path = scratch / f"original-{name}"
    replacement_path = scratch / f"replacement-{name}"
    original_path.write_bytes(original)
    replacement_path.write_bytes(replacement)
    original_meta = dynamic_metadata(original_path, readelf, nm)
    replacement_meta = dynamic_metadata(replacement_path, readelf, nm)
    if original_meta[0] != name or replacement_meta[0] != name:
        raise RuntimeError(
            f"{name}: SONAME mismatch: original={original_meta[0]}, "
            f"replacement={replacement_meta[0]}"
        )
    missing_dependencies = set(original_meta[1]) - set(replacement_meta[1])
    extra_dependencies = set(replacement_meta[1]) - set(original_meta[1])
    allowed_extra = {"libdl.so", "libm.so", "libsharpyuv.so"}
    if missing_dependencies or not extra_dependencies.issubset(allowed_extra):
        raise RuntimeError(
            f"{name}: incompatible dependency change: "
            f"missing={sorted(missing_dependencies)}, "
            f"extra={sorted(extra_dependencies)}"
        )
    missing = original_meta[2] - replacement_meta[2]
    if missing:
        sample = ", ".join(sorted(missing)[:20])
        raise RuntimeError(f"{name}: replacement dropped exported symbols: {sample}")


def build_webp(
    source: Path,
    ndk: Path,
    root: Path,
    abi: str,
    readelf: Path,
    nm: Path,
    scratch: Path,
    original_inner: bytes,
) -> Path:
    build = root / f"build-{abi}"
    prefix = root / f"install-{abi}"
    if build.exists():
        shutil.rmtree(build)
    if prefix.exists():
        shutil.rmtree(prefix)

    cmake = shutil.which("cmake")
    ninja = shutil.which("ninja")
    if not cmake or not ninja:
        raise RuntimeError("CMake and Ninja must be installed and on PATH")

    run([
        cmake, "-S", source, "-B", build, "-G", "Ninja",
        f"-DCMAKE_MAKE_PROGRAM={ninja}",
        f"-DCMAKE_TOOLCHAIN_FILE={ndk / 'build/cmake/android.toolchain.cmake'}",
        f"-DANDROID_ABI={abi}", "-DANDROID_PLATFORM=android-24",
        "-DCMAKE_BUILD_TYPE=Release", "-DBUILD_SHARED_LIBS=ON",
        "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384",
        f"-DCMAKE_INSTALL_PREFIX={prefix}",
        "-DWEBP_BUILD_CWEBP=OFF", "-DWEBP_BUILD_DWEBP=OFF",
        "-DWEBP_BUILD_GIF2WEBP=OFF", "-DWEBP_BUILD_IMG2WEBP=OFF",
        "-DWEBP_BUILD_VWEBP=OFF", "-DWEBP_BUILD_WEBPINFO=OFF",
        "-DWEBP_BUILD_ANIM_UTILS=OFF", "-DWEBP_BUILD_EXTRAS=OFF",
        "-DWEBP_BUILD_LIBWEBPMUX=ON", "-DWEBP_BUILD_WEBPMUX=OFF",
    ])
    run([cmake, "--build", build, "--target", "install", "--parallel", "4"])

    lib = prefix / "lib"
    with zipfile.ZipFile(io.BytesIO(original_inner), "r") as original_zip:
        for name in REPLACEMENTS:
            replacement = (lib / name).read_bytes()
            require_16k_elf(replacement, f"{abi}/{name}")
            original = original_zip.read(f"usr/lib/{name}")
            verify_abi_compatibility(original, replacement, name, readelf, nm, scratch)
    return lib


def patch_inner_zip(
    data: bytes,
    replacements: dict[str, bytes],
    abi: str,
) -> bytes:
    output = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(data), "r") as source_zip:
        names = set(source_zip.namelist())
        for name in REPLACEMENTS:
            if f"usr/lib/{name}" not in names:
                raise RuntimeError(f"{abi}: missing usr/lib/{name}")
        with zipfile.ZipFile(output, "w") as target_zip:
            for info in source_zip.infolist():
                base = info.filename.rsplit("/", 1)[-1]
                payload = (
                    replacements.get(base)
                    if info.filename.startswith("usr/lib/")
                    else None
                )
                if payload is None:
                    payload = source_zip.read(info.filename)
                target_zip.writestr(copy.copy(info), payload)

    result = output.getvalue()
    with zipfile.ZipFile(io.BytesIO(result), "r") as check_zip:
        for info in check_zip.infolist():
            mode = (info.external_attr >> 16) & 0xFFFF
            if not info.filename.endswith(".so") or stat.S_ISLNK(mode):
                continue
            binary = check_zip.read(info.filename)
            require_16k_elf(binary, f"{abi}/{info.filename}")
    return result


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--ndk", type=Path, required=True)
    parser.add_argument(
        "--source",
        type=Path,
        default=Path("third_party_source/libwebp-1.6.0-src"),
    )
    parser.add_argument("--source-aar", type=Path)
    parser.add_argument(
        "--output",
        type=Path,
        default=Path("app/libs/ffmpeg-0.18.1-16k.aar"),
    )
    parser.add_argument(
        "--build-root",
        type=Path,
        default=Path(tempfile.gettempdir()) / "downbound-ffmpeg-16k",
    )
    args = parser.parse_args()

    source = args.source.resolve()
    ndk = args.ndk.resolve()
    if not (source / "CMakeLists.txt").is_file():
        raise RuntimeError(f"Missing libwebp source: {source}")
    actual_revision = source_revision(source)
    if actual_revision != LIBWEBP_COMMIT:
        raise RuntimeError(
            f"libwebp revision mismatch: expected {LIBWEBP_COMMIT}, "
            f"found {actual_revision}"
        )
    if not (ndk / "build/cmake/android.toolchain.cmake").is_file():
        raise RuntimeError(f"Invalid Android NDK: {ndk}")

    readelf, nm = llvm_tools(ndk)
    args.build_root.mkdir(parents=True, exist_ok=True)
    args.output.parent.mkdir(parents=True, exist_ok=True)

    if args.source_aar:
        aar_data = args.source_aar.read_bytes()
    else:
        with urllib.request.urlopen(MAVEN_URL, timeout=90) as response:
            aar_data = response.read()
    original_hash = sha256(aar_data)
    if original_hash != SOURCE_AAR_SHA256:
        raise RuntimeError(
            f"Unexpected upstream FFmpeg AAR SHA-256: {original_hash}"
        )
    print("Verified upstream FFmpeg AAR SHA-256:", original_hash)

    with tempfile.TemporaryDirectory(prefix="downbound-webp-verify-") as temp:
        scratch = Path(temp)
        original_outer = zipfile.ZipFile(io.BytesIO(aar_data), "r")
        original_inner_data = {
            abi: original_outer.read(f"jni/{abi}/libffmpeg.zip.so")
            for abi in ABIS
        }
        libs = {
            abi: build_webp(
                source, ndk, args.build_root, abi, readelf, nm, scratch,
                original_inner_data[abi],
            )
            for abi in ABIS
        }

        output = io.BytesIO()
        patched_archives = {}
        with original_outer, zipfile.ZipFile(output, "w") as target_outer:
            for info in original_outer.infolist():
                payload = original_outer.read(info.filename)
                for abi in ABIS:
                    inner_name = f"jni/{abi}/libffmpeg.zip.so"
                    if info.filename == inner_name:
                        replacements = {
                            name: (libs[abi] / name).read_bytes()
                            for name in REPLACEMENTS
                        }
                        payload = patch_inner_zip(payload, replacements, abi)
                        patched_archives[inner_name] = sha256(payload)
                    elif info.filename.startswith(f"jni/{abi}/") and info.filename.endswith(".so"):
                        if payload[:4] == bytes([127, 69, 76, 70]):
                            require_16k_elf(payload, f"{abi}/{info.filename}")
                target_outer.writestr(copy.copy(info), payload)

    args.output.write_bytes(output.getvalue())
    final_hash = sha256(args.output.read_bytes())
    print("Patched AAR:", args.output.resolve())
    print("Patched AAR bytes:", args.output.stat().st_size)
    print("Patched AAR SHA-256:", final_hash)
    for name, digest in sorted(patched_archives.items()):
        print(name, digest)
    print("PASS: WebP SONAMEs, dependencies and exported symbols preserved.")
    print("PASS: all regular embedded 64-bit FFmpeg ELF libraries are 16 KB aligned.")


if __name__ == "__main__":
    main()
