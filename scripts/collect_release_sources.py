#!/usr/bin/env python3
"""Stage pinned release sources and notices; retain the producing native build records."""
from __future__ import annotations
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tarfile
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
LOCK = ROOT / "scripts/release-source-lock.json"
ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64")
def digest(p):
    with p.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def stage(cache, notices, ffmpeg, runtime):
    cache.mkdir(parents=True, exist_ok=True)
    notices.mkdir(parents=True, exist_ok=True)
    for item in json.loads(LOCK.read_text()):
        p = cache / item["name"]
        if not p.is_file():
            subprocess.run(["curl", "-fL", "--retry", "2", "--connect-timeout", "15", "--max-time", "180", "-o", str(p), item["url"]], check=True)
        if digest(p) != item["sha256"]:
            raise ValueError("Source checksum mismatch: " + p.name)
        target = notices / p.name.removesuffix(".tar.gz")
        target.mkdir(parents=True, exist_ok=True)
        with tarfile.open(p, "r:gz") as t:
            for m in t.getmembers():
                parts = m.name.split("/")
                if m.isfile() and ((len(parts) == 2 and parts[-1].startswith(("LICENSE", "COPYING", "COPYRIGHT", "NOTICE"))) or m.name.endswith("/Modules/expat/COPYING")):
                    if m.size > 2_000_000:
                        raise ValueError("Unexpected notice size")
                    (target / ("expat-COPYING" if len(parts)>2 else parts[-1])).write_bytes(t.extractfile(m).read())
        print("Source verified:", p.name)
    (notices / "SQLite.txt").write_text("SQLite 3.53.4 is dedicated to the public domain; see https://www.sqlite.org/copyright.html and the included sqlite-autoconf source archive.\n", encoding="utf-8")
    shutil.copyfile(ROOT / "docs/third-party/llvm-libcxx-NOTICE.txt", notices / "llvm-libcxx-NOTICE.txt")
    ffnotice = notices / "FFmpeg-COPYING.GPLv3.txt"
    shutil.copyfile(ffmpeg / ABIS[0] / "records/COPYING.GPLv3", ffnotice)
    # Preserve the exact runtime-provided licenses as well as the upstream source licenses.
    for abi in ABIS:
        for n in ("CPython-LICENSE.txt", "certifi-LICENSE.txt"):
            p = runtime / ("python-runtime-" + abi) / "records" / n
            target = notices / ("python-" + abi + "-" + n)
            shutil.copyfile(p, target)
    shutil.copyfile(LOCK, notices / "release-source-lock.json")
    print("Release source notices staged")

def bundle(cache, notices, ffmpeg, runtime, out):
    out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="downbound-source-") as d:
        app = Path(d) / "downbound-go-source.tar.gz"
        subprocess.run(["git", "-C", str(ROOT), "archive", "--format=tar.gz", "--prefix=Downbound-Go/", "-o", str(app), "HEAD"], check=True)
        revision = subprocess.check_output(["git", "-C", str(ROOT), "rev-parse", "HEAD"], text=True).strip()
        with zipfile.ZipFile(out, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as z:
            z.writestr("SOURCE-REVISION.txt", revision + "\n")
            z.write(app, "Downbound-Go-source.tar.gz", compress_type=zipfile.ZIP_STORED)
            for item in json.loads(LOCK.read_text()):
                p = cache / item["name"]
                if digest(p) != item["sha256"]:
                    raise ValueError("Source changed: " + p.name)
                z.write(p, "upstream/" + p.name, compress_type=zipfile.ZIP_STORED)
            for p in notices.rglob("*"):
                if p.is_file():
                    z.write(p, "notices/" + p.relative_to(notices).as_posix())
            for abi in ABIS:
                f = ffmpeg / abi
                q = runtime / ("quickjs-source-" + abi)
                p = runtime / ("python-runtime-" + abi)
                # Preserve actual source archives and configuration for each produced binary.
                z.write(f / "ffmpeg-7.1.6-source.tar.gz", f"native/{abi}/ffmpeg-source.tar.gz", compress_type=zipfile.ZIP_STORED)
                for name in ("configure-flags.txt", "config.h", "config.mak", "ffversion.h", "source-revision.txt", "reported-version.txt", "build_ffmpeg_from_source.sh", "ndk-source.properties", "COPYING.GPLv3"):
                    z.write(f / "records" / name, f"native/{abi}/ffmpeg/{name}")
                z.write(f / "SHA256SUMS.txt", f"native/{abi}/ffmpeg-artifact-SHA256SUMS.txt")
                for name in ("source.tar.gz", "LICENSE", "CMakeCache.txt", "SHA256SUMS.txt"):
                    z.write(q / name, f"native/{abi}/quickjs/{name}")
                for name in ("provenance.json", "launcher-source.c", "CPython-LICENSE.txt", "certifi-LICENSE.txt"):
                    z.write(p / "records" / name, f"native/{abi}/python/{name}")
                if abi == "armeabi-v7a":
                    for name in ("cpython-source.tar.gz", "python-armv7-deps.json", "source-built-package.sha256", "build_python_armv7.sh"):
                        z.write(p / "records" / name, f"native/{abi}/python/{name}")
        with zipfile.ZipFile(out) as z:
            if z.testzip() is not None:
                raise ValueError("Corrupt source bundle")
    print("Source bundle verified:", out.name, digest(out))

def main():
    p = argparse.ArgumentParser()
    p.add_argument("--cache", type=Path, required=True)
    p.add_argument("--notices", type=Path, required=True)
    p.add_argument("--ffmpeg", type=Path, required=True)
    p.add_argument("--runtime", type=Path, required=True)
    p.add_argument("--bundle", type=Path)
    a = p.parse_args()
    stage(a.cache, a.notices, a.ffmpeg, a.runtime)
    if a.bundle:
        bundle(a.cache, a.notices, a.ffmpeg, a.runtime, a.bundle)
if __name__ == "__main__":
    main()
