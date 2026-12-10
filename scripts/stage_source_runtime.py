#!/usr/bin/env python3
"""Stage the verified runtime evaluation artifacts. Never silently use legacy native binaries."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import zipfile

from verify_android_apk_alignment import require_16k
from build_python_runtime import PINS, VERSION

def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def main():
    p = argparse.ArgumentParser()
    p.add_argument("artifacts", type=Path)
    p.add_argument("destination", type=Path)
    p.add_argument("notices", type=Path)
    p.add_argument("--evaluation-64-only", action="store_true")
    a = p.parse_args()
    abis = ("arm64-v8a", "x86_64") if a.evaluation_64_only else ("arm64-v8a", "armeabi-v7a", "x86_64")
    staged = []
    for abi in abis:
        python = a.artifacts / f"python-runtime-{abi}"
        qjs = a.artifacts / f"quickjs-source-{abi}"
        record = json.loads((python / "records/provenance.json").read_text())
        if record["abi"] != abi or record["version"] != VERSION or record["source_revision"] != "b703b2c5e704341d61e367b9b940b77ed11dded0":
            raise ValueError(f"{abi}: wrong CPython revision")
        if abi == "armeabi-v7a":
            for name in ("cpython-source.tar.gz", "python-armv7-deps.json", "source-built-package.sha256", "build_python_armv7.sh"):
                if not (python / "records" / name).is_file():
                    raise ValueError("ARMv7 producing source missing: " + name)
            if (python / "records/python-armv7-deps.json").read_bytes() != Path(__file__).with_name("python-armv7-deps.json").read_bytes():
                raise ValueError("ARMv7 build inputs do not match the pinned lock")
            if (python / "records/source-built-package.sha256").read_text().split()[0] != record["package_sha256"]:
                raise ValueError("ARMv7 package checksum record mismatch")
        elif abi not in PINS or record["package_sha256"] != PINS[abi][1]:
            raise ValueError(f"{abi}: unsupported or unverified Python runtime")
        for name, key in (("libpython.so", "launcher_sha256"), ("libpython.zip.so", "runtime_sha256")):
            src = python / name
            if digest(src) != record[key]:
                raise ValueError(f"{abi}: {name} integrity mismatch")
            staged.append((src, a.destination / abi / name))
        manifest = {}
        for line in (qjs / "SHA256SUMS.txt").read_text().splitlines():
            checksum, name = line.split("  ", 1)
            path = qjs / name
            if name in manifest or not path.resolve().is_relative_to(qjs.resolve()) or digest(path) != checksum:
                raise ValueError(f"{abi}: QuickJS artifact mismatch")
            manifest[name] = checksum
        if not {"libqjs.so", "source.tar.gz", "LICENSE", "CMakeCache.txt"} <= manifest.keys():
            raise ValueError(f"{abi}: missing QuickJS provenance")
        staged.append((qjs / "libqjs.so", a.destination / abi / "libqjs.so"))
        for name in ("CPython-LICENSE.txt", "certifi-LICENSE.txt", "provenance.json"):
            staged.append((python / "records" / name, a.notices / "third-party" / "python" / abi / name))
        staged.append((qjs / "LICENSE", a.notices / "third-party" / "quickjs" / abi / "LICENSE.txt"))
        if abi in {"arm64-v8a", "x86_64"}:
            require_16k((python / "libpython.so").read_bytes(), abi + "/Python launcher")
            require_16k((qjs / "libqjs.so").read_bytes(), abi + "/QuickJS")
        with zipfile.ZipFile(python / "libpython.zip.so") as z:
            if z.testzip() is not None:
                raise ValueError("Corrupt Python ZIP")
            names = z.namelist()
            if not {"usr/lib/libpython3.14.so", "usr/lib/python3.14/os.py", "usr/etc/tls/cert.pem"} <= set(names):
                raise ValueError("Python runtime incomplete")
            if any(n.rsplit("/", 1)[-1].startswith(("libreadline.so", "libgdbm.so", "libhistory.so")) for n in names):
                raise ValueError("Legacy runtime dependency detected")
            for n in names:
                if ".so" in n and abi in {"arm64-v8a", "x86_64"}:
                    data = z.read(n)
                    if data[:4] == b"\x7fELF":
                        require_16k(data, abi + "/" + n)
    for src, dst in staged:
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)
        print("Staged", dst)

if __name__ == "__main__":
    main()
