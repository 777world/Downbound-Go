#!/usr/bin/env python3
"""Check that the integrated APK contains only the staged replacement runtime bytes."""
import argparse
import hashlib
from pathlib import Path
import zipfile

def main():
    p = argparse.ArgumentParser()
    p.add_argument("--apk-dir", type=Path, required=True)
    p.add_argument("--runtime-dir", type=Path, required=True)
    p.add_argument("--evaluation-64-only", action="store_true")
    a = p.parse_args()
    abis = ("arm64-v8a", "x86_64") if a.evaluation_64_only else ("arm64-v8a", "armeabi-v7a", "x86_64")
    actual = set()
    for apk in a.apk_dir.glob("*.apk"):
        with zipfile.ZipFile(apk) as z:
            libs = {n.split("/")[1] for n in z.namelist() if n.startswith("lib/") and n.endswith(".so")}
            if len(libs) != 1:
                raise ValueError("Unexpected APK ABI set")
            abi = libs.pop()
            if abi in actual:
                raise ValueError("Duplicate ABI APK")
            actual.add(abi)
            for name in ("libpython.so", "libpython.zip.so", "libqjs.so"):
                if hashlib.sha256(z.read(f"lib/{abi}/{name}")).digest() != hashlib.sha256((a.runtime_dir / abi / name).read_bytes()).digest():
                    raise ValueError(f"{abi}: packaged {name} differs from verified runtime")
            if f"lib/{abi}/libffmpeg.zip.so" in z.namelist():
                raise ValueError("Old FFmpeg archive present")
            for notice in (f"assets/third-party/python/{abi}/CPython-LICENSE.txt", f"assets/third-party/python/{abi}/certifi-LICENSE.txt", f"assets/third-party/quickjs/{abi}/LICENSE.txt", "assets/third-party/youtubedl-android/LICENSE.txt"):
                if not z.read(notice):
                    raise ValueError("Missing license: " + notice)
            print("PASS exact rebuilt runtime and selected notices:", abi)
    if actual != set(abis):
        raise ValueError(f"Unexpected architecture set: {actual}")
if __name__ == "__main__":
    main()
