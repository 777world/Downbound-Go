"""Stage only verified source-built FFmpeg executables for the evaluation APK."""
import argparse
import hashlib
from pathlib import Path
import shutil

ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64")
REVISION = "bfc1195a2bc9b3d88cd4d1fddfb23193a6ef08ee"
def main():
    p = argparse.ArgumentParser()
    p.add_argument("artifacts", type=Path)
    p.add_argument("destination", type=Path)
    a = p.parse_args()
    verified = []
    for abi in ABIS:
        root = a.artifacts / abi
        assert (root / "records/source-revision.txt").read_text().strip() == REVISION
        hashes = {}
        for line in (root / "SHA256SUMS.txt").read_text().splitlines():
            digest, name = line.split("  ", 1)
            if name in hashes:
                raise ValueError("Duplicate manifest entry")
            f = root / name
            if not f.resolve().is_relative_to(root.resolve()) or not f.is_file():
                raise ValueError("Invalid artifact path")
            if hashlib.sha256(f.read_bytes()).hexdigest() != digest:
                raise ValueError("Artifact checksum mismatch")
            hashes[name] = digest
        for name in ("libffmpeg.so", "libffprobe.so"):
            path = "bin/" + name
            if path not in hashes:
                raise ValueError("Executable absent from manifest")
            verified.append((root / path, a.destination / abi / name))
        if "ffmpeg-7.1.6-source.tar.gz" not in hashes:
            raise ValueError("Source archive absent from manifest")
    for src, dst in verified:
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)
        print("Staged", dst)
if __name__ == "__main__":
    main()
