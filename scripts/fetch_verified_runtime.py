#!/usr/bin/env python3
"""Reuse only the native inputs from the successful 0.28.9 baseline verification."""
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
REPO = "777world/Downbound-Go"
RUN = 48449251681
REV = "2885c34644b33d7e99e59f7368c9cc02666bdf3c"
def api(path):
    return json.loads(subprocess.check_output(["gh", "api", "repos/" + REPO + "/" + path]))
def main():
    if os.environ.get("GITHUB_REPOSITORY", REPO) != REPO:
        raise ValueError("Wrong repository")
    run = api(f"actions/runs/{RUN}")
    if run["head_sha"] != REV or run["status"] != "completed" or run["conclusion"] != "success":
        raise ValueError("Native baseline not verified")
    subprocess.run(["git", "-C", str(ROOT), "diff", "--exit-code", REV, "HEAD", "--",
                    "scripts/build_ffmpeg_from_source.sh", "scripts/build_python_runtime.py",
                    "scripts/build_python_armv7.sh", "scripts/python-armv7-deps.json",
                    "scripts/python_cli.c", "scripts/stage_source_ffmpeg.py",
                    "scripts/stage_source_runtime.py", ".github/workflows/python-runtime-evaluation.yml",
                    "app/src/main/java", "app/src/main/res"], check=True)
    locks = json.loads((ROOT / "scripts/verified-native-inputs.json").read_text())
    cache = ROOT / "third_party_source/verified-native-archives"
    cache.mkdir(parents=True, exist_ok=True)
    for item in locks:
        meta = api(f"actions/artifacts/{item['id']}")
        if meta["name"] != item["name"] or meta["digest"] != "sha256:" + item["sha256"] or meta["expired"] or meta["workflow_run"]["id"] != RUN:
            raise ValueError("Artifact metadata mismatch")
        archive = cache / (item["name"] + ".zip")
        if not archive.is_file():
            with archive.open("wb") as f:
                subprocess.run(["gh", "api", f"repos/{REPO}/actions/artifacts/{item['id']}/zip"], stdout=f, check=True)
        with archive.open("rb") as f:
            if hashlib.file_digest(f, "sha256").hexdigest() != item["sha256"]:
                raise ValueError("Artifact checksum mismatch")
        if item["name"].startswith("ffmpeg-source-build-"):
            dst = ROOT / "third_party_source/ffmpeg-artifacts" / item["name"].removeprefix("ffmpeg-source-build-")
        else:
            dst = ROOT / "third_party_source/runtime-artifacts" / item["name"]
        dst.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(archive) as z:
            for n in z.namelist():
                p = PurePosixPath(n)
                if p.is_absolute() or ".." in p.parts or not (dst / n).resolve().is_relative_to(dst.resolve()):
                    raise ValueError("Unsafe artifact member")
            if z.testzip() is not None:
                raise ValueError("Corrupt artifact")
            z.extractall(dst)
        print("Verified", item["name"])
if __name__ == "__main__":
    main()
