#!/usr/bin/env python3
from __future__ import annotations

import argparse
import io
import os
import re
import stat
import struct
import subprocess
import tempfile
import zipfile
from pathlib import Path

ABIS_64 = {"arm64-v8a", "x86_64"}


def elf_load_alignments(data: bytes) -> list[int]:
    if data[:4] != bytes([127, 69, 76, 70]) or len(data) < 64:
        raise ValueError("Not a valid ELF shared library")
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
    if phoff + entsize * count > len(data):
        raise ValueError("Invalid ELF program-header table")
    return [
        values[-1]
        for index in range(count)
        if (values := struct.unpack_from(fmt, data, phoff + index * entsize))[0] == 1
    ]


def require_16k(data: bytes, label: str) -> None:
    alignments = elf_load_alignments(data)
    if not alignments or any(value < 16384 for value in alignments):
        raise RuntimeError(f"{label}: PT_LOAD alignment is {alignments}, expected >= 16384")


def llvm_readelf(ndk: Path) -> Path:
    host = "windows-x86_64" if os.name == "nt" else "linux-x86_64"
    suffix = ".exe" if os.name == "nt" else ""
    path = ndk / "toolchains" / "llvm" / "prebuilt" / host / "bin" / f"llvm-readelf{suffix}"
    if not path.is_file():
        raise RuntimeError(f"llvm-readelf not found: {path}")
    return path


def check_inner_archive(
    data: bytes,
    abi: str,
    readelf: Path,
    label: str,
    check_alignment: bool,
    is_ffmpeg: bool,
) -> None:
    with zipfile.ZipFile(io.BytesIO(data), "r") as inner:
        names = set(inner.namelist())
        if is_ffmpeg:
            for required in (
                "usr/lib/librubberband.so",
                "usr/lib/libwebp.so",
                "usr/lib/libwebpdecoder.so",
            ):
                if required not in names:
                    raise RuntimeError(f"{abi}/{label}: missing {required}")
        corrupt = inner.testzip()
        if corrupt is not None:
            raise RuntimeError(f"{abi}/{label}: corrupt ZIP entry {corrupt}")
        checked = 0
        for info in inner.infolist():
            mode = (info.external_attr >> 16) & 0xFFFF
            if info.is_dir() or stat.S_ISLNK(mode):
                continue
            with inner.open(info) as stream:
                magic = stream.read(4)
            if magic != bytes([127, 69, 76, 70]):
                if info.filename.endswith(".so"):
                    raise RuntimeError(f"{abi}/{label}/{info.filename}: nested .so is not ELF")
                continue
            binary = inner.read(info)
            if check_alignment:
                require_16k(binary, f"{abi}/{label}/{info.filename}")
            elif not elf_load_alignments(binary):
                raise RuntimeError(f"{abi}/{label}/{info.filename}: missing PT_LOAD")
            checked += 1
        if checked == 0:
            raise RuntimeError(f"{abi}/{label}: no regular native libraries found")

        if is_ffmpeg:
            with tempfile.TemporaryDirectory(prefix="downbound-rubberband-") as temp:
                library = Path(temp) / "librubberband.so"
                library.write_bytes(inner.read("usr/lib/librubberband.so"))
                dynamic = subprocess.run(
                    [str(readelf), "--dynamic", "--wide", str(library)],
                    check=True,
                    capture_output=True,
                    text=True,
                ).stdout
                needed = set(re.findall(r"\(NEEDED\).*?\[(.*?)\]", dynamic))
                if "libc++_shared.so" not in needed:
                    raise RuntimeError(
                        f"{abi}: expected librubberband to need libc++_shared.so"
                    )
    print(
        f"PASS {abi}/{label}: {checked} embedded native libraries"
        + ("; 16 KB aligned" if check_alignment else "")
        + ("; libc++ dependency verified" if is_ffmpeg else "")
    )


def check_apk(apk: Path, zipalign: Path, readelf: Path, source_ffmpeg_dir: Path | None = None) -> None:
    subprocess.run(
        [str(zipalign), "-c", "-P", "16", "4", str(apk)],
        check=True,
    )
    with zipfile.ZipFile(apk, "r") as archive:
        entries = archive.namelist()
        abis = sorted({
            match.group(1)
            for name in entries
            if (match := re.match(r"^lib/([^/]+)/[^/]+\.so$", name))
        })
        if not abis:
            raise RuntimeError(f"{apk.name}: no native ABI libraries found")
        for abi in abis:
            abi_libs = [
                name for name in entries
                if name.startswith(f"lib/{abi}/") and name.endswith(".so")
            ]
            if "libc++_shared.so" not in {
                Path(name).name for name in abi_libs
            }:
                raise RuntimeError(f"{apk.name}/{abi}: libc++_shared.so is missing")
            native_names = {Path(name).name for name in abi_libs}
            if not {"libffmpeg.so", "libffprobe.so", "libpython.zip.so"} <= native_names:
                raise RuntimeError(f"{abi}: required runtime files missing")
            if source_ffmpeg_dir is not None:
                if "libffmpeg.zip.so" in native_names:
                    raise RuntimeError(f"{abi}: obsolete FFmpeg archive still packaged")
                for name in ("libffmpeg.so", "libffprobe.so"):
                    binary = archive.read(f"lib/{abi}/{name}")
                    if binary != (source_ffmpeg_dir / abi / name).read_bytes():
                        raise RuntimeError(f"{abi}: source-built {name} mismatch")
                    if not elf_load_alignments(binary):
                        raise RuntimeError(f"{abi}: invalid executable")
                print(f"PASS {abi}: exact source-built executable pair; no legacy FFmpeg archive")
            elif "libffmpeg.zip.so" not in native_names:
                raise RuntimeError(f"{abi}: legacy FFmpeg archive missing; use explicit source-built verification")
            for name in abi_libs:
                binary = archive.read(name)
                if Path(name).name in {"libffmpeg.zip.so", "libpython.zip.so"}:
                    check_inner_archive(
                        binary,
                        abi,
                        readelf,
                        Path(name).name,
                        abi in ABIS_64,
                        name.endswith("/libffmpeg.zip.so"),
                    )
                    continue
                if binary[:4] != bytes([127, 69, 76, 70]):
                    raise RuntimeError(f"{apk.name}/{name}: unexpected non-ELF native library")
                if abi in ABIS_64:
                    require_16k(binary, f"{apk.name}/{name}")
            print(f"PASS {apk.name}/{abi}: APK zip alignment and native libraries")
    print(f"PASS {apk.name}: zipalign -P 16")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk-dir", type=Path, default=Path("app/build/outputs/apk/release"))
    parser.add_argument("--ndk", type=Path, required=True)
    parser.add_argument("--build-tools", type=Path, required=True)
    parser.add_argument("--source-ffmpeg-dir", type=Path)
    args = parser.parse_args()

    readelf = llvm_readelf(args.ndk.resolve())
    suffix = ".exe" if os.name == "nt" else ""
    zipalign = args.build_tools.resolve() / f"zipalign{suffix}"
    if not zipalign.is_file():
        raise RuntimeError(f"zipalign not found: {zipalign}")
    apks = sorted(args.apk_dir.glob("*.apk"))
    if not apks:
        raise RuntimeError(f"No release APKs found under {args.apk_dir}")
    for apk in apks:
        check_apk(apk, zipalign, readelf, args.source_ffmpeg_dir)
    print(f"PASS: verified {len(apks)} release APK(s)")


if __name__ == "__main__":
    main()
