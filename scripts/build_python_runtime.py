#!/usr/bin/env python3
"""Create an evaluation-only Android CLI runtime from an official CPython package."""
from __future__ import annotations
import argparse
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import subprocess
import tarfile
import tempfile
import zipfile

VERSION = "3.14.10"
PINS = {
    "arm64-v8a": ("aarch64-linux-android", "423c80b957330cf0ebb92b9b20f2294c292144a441bdb0ceb8c69d14928e569b"),
    "x86_64": ("x86_64-linux-android", "6ebda1fc3f28efc5861cad397254e8ce5d81ba4f83a3cb6a0c124c3826a0e14c"),
}
def sha(p):
    with open(p, "rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def main():
    p = argparse.ArgumentParser()
    p.add_argument("--abi", choices=(*PINS, "armeabi-v7a"), required=True)
    p.add_argument("--package", type=Path, required=True)
    p.add_argument("--ndk", type=Path, required=True)
    p.add_argument("--output", type=Path, required=True)
    p.add_argument("--source-built", action="store_true")
    a = p.parse_args()
    if a.source_built:
        if a.abi != "armeabi-v7a":
            raise ValueError("Source-built mode is reserved for the pinned ARMv7 recipe")
        triple, expected = "armv7a-linux-androideabi", sha(a.package)
    else:
        triple, expected = PINS[a.abi]
        if sha(a.package) != expected:
            raise ValueError("Official CPython package checksum mismatch")
    host = "windows-x86_64" if os.name == "nt" else "linux-x86_64"
    tool = a.ndk / "toolchains/llvm/prebuilt" / host
    clang = tool / "bin" / ("clang.exe" if os.name == "nt" else "clang")
    readelf = tool / "bin" / ("llvm-readelf.exe" if os.name == "nt" else "llvm-readelf")
    if not clang.is_file() or not readelf.is_file():
        raise ValueError("NDK LLVM tools missing")
    out = a.output.resolve()
    out.mkdir(parents=True, exist_ok=False)
    (out / "records").mkdir()
    with tempfile.TemporaryDirectory(prefix="downbound-python-") as d:
        tmp = Path(d)
        with tarfile.open(a.package, "r:gz") as src, zipfile.ZipFile(out / "libpython.zip.so", "w", zipfile.ZIP_DEFLATED, compresslevel=6) as dst:
            names = set()
            ca = None
            for m in src.getmembers():
                path = PurePosixPath(m.name)
                if path.is_absolute() or ".." in path.parts:
                    raise ValueError("Unsafe source package member")
                if not (m.isfile() or m.issym() or m.islnk()):
                    continue
                if path.parts[:2] not in (("prefix", "include"), ("prefix", "lib")):
                    continue
                if path.parts[:2] == ("prefix", "include"):
                    if len(path.parts) < 3 or path.parts[2] != "python3.14":
                        continue
                if m.issym() or m.islnk():
                    # Resolve only within the checksum-pinned archive.
                    if m.issym():
                        target = PurePosixPath(m.linkname)
                        if target.is_absolute() or ".." in target.parts:
                            raise ValueError("Unsafe package link")
                f = src.extractfile(m)
                if f is None:
                    raise ValueError("Missing package data")
                with f:
                    data = f.read()
                if path.parts[:2] == ("prefix", "include") or path.as_posix() == "prefix/lib/libpython3.14.so":
                    local = tmp.joinpath(*path.parts[1:])
                    local.parent.mkdir(parents=True, exist_ok=True)
                    local.write_bytes(data)
                if path.parts[:2] == ("prefix", "lib"):
                    entry = "usr/" + "/".join(path.parts[1:])
                    if entry in names:
                        raise ValueError("Duplicate runtime member")
                    names.add(entry)
                    dst.writestr(entry, data)
                    if entry.endswith("/LICENSE.txt") and entry == "usr/lib/python3.14/LICENSE.txt":
                        (out / "records/CPython-LICENSE.txt").write_bytes(data)
                    if "/ensurepip/_bundled/pip-" in entry and entry.endswith(".whl"):
                        with zipfile.ZipFile(io.BytesIO(data)) as wheel:
                            ca = wheel.read("pip/_vendor/certifi/cacert.pem")
                            # Capture the vendored license records as provided.
                            for n in wheel.namelist():
                                if n.startswith("pip/_vendor/certifi/") and "LICENSE" in n.upper():
                                    (out / "records/certifi-LICENSE.txt").write_bytes(wheel.read(n))
            if not ca or not {"usr/lib/libpython3.14.so", "usr/lib/python3.14/os.py"} <= names:
                raise ValueError("Python standard library or CA bundle missing")
            dst.writestr("usr/etc/tls/cert.pem", ca)
        source = Path(__file__).with_name("python_cli.c").resolve()
        args = [str(clang), f"--target={triple}25", f"--sysroot={tool / 'sysroot'}",
                "-O2", "-fPIE", "-pie", "-Wl,-z,max-page-size=16384",
                "-Wl,--no-undefined", "-I", str(tmp / "include/python3.14"),
                str(source), "-L", str(tmp / "lib"), "-lpython3.14", "-o", str(out / "libpython.so")]
        subprocess.run(args, check=True)
        result = subprocess.check_output([str(readelf), "-h", "-l", "-d", str(out / "libpython.so")], text=True)
        (out / "records/launcher-elf.txt").write_text(result, encoding="utf-8")
        if "[libpython3.14.so]" not in result:
            raise ValueError("Unexpected Python launcher dependency")
        (out / "records/launcher-source.c").write_bytes(source.read_bytes())
    record = {"version": VERSION, "abi": a.abi, "publisher": "Downbound Go source build" if a.source_built else "Python Software Foundation",
              "package_url": "local pinned ARMv7 source build" if a.source_built else f"https://www.python.org/ftp/python/{VERSION}/python-{VERSION}-{triple}.tar.gz",
              "package_sha256": expected, "source_revision": "b703b2c5e704341d61e367b9b940b77ed11dded0",
              "launcher_sha256": sha(out / "libpython.so"), "runtime_sha256": sha(out / "libpython.zip.so"),
              "status": "evaluation-only; runtime and third-party notices require validation"}
    (out / "records/provenance.json").write_text(json.dumps(record, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(record, indent=2))
if __name__ == "__main__":
    main()
