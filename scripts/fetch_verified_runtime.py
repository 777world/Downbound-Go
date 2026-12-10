#!/usr/bin/env python3
"""Stage the nine native inputs produced by verification in this release run."""

import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
REPO = "777world/Downbound-Go"
ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64")
FFMPEG = "ffmpeg-source-build-"
NAMES = tuple(
    prefix + abi
    for prefix in (FFMPEG, "python-runtime-", "quickjs-source-")
    for abi in ABIS
)


def api(path):
    return json.loads(subprocess.check_output(["gh", "api", f"repos/{REPO}/{path}"]))


def select_artifacts(result, run_id, head_sha):
    artifacts = result["artifacts"]
    if result["total_count"] != len(artifacts):
        raise ValueError("Incomplete current-run artifact listing")
    selected = {}
    ids = set()
    for item in artifacts:
        name = item["name"]
        if name not in NAMES:
            continue
        artifact_id = item["id"]
        run = item["workflow_run"]
        if (
            name in selected
            or type(artifact_id) is not int
            or artifact_id <= 0
            or artifact_id in ids
            or item["expired"] is not False
            or run["id"] != run_id
            or run["head_sha"] != head_sha
            or not re.fullmatch(r"sha256:[0-9a-f]{64}", item.get("digest") or "")
        ):
            raise ValueError(f"Unverified artifact metadata: {name}")
        selected[name] = item
        ids.add(artifact_id)
    missing = set(NAMES) - selected.keys()
    if missing:
        raise ValueError(f"Missing current-run artifacts: {', '.join(sorted(missing))}")
    return selected


def stage_archive(item, root):
    name = item["name"]
    if name.startswith(FFMPEG):
        dst = root / "ffmpeg-artifacts" / name.removeprefix(FFMPEG)
    else:
        dst = root / "runtime-artifacts" / name
    with tempfile.TemporaryFile() as archive:
        subprocess.run(
            ["gh", "api", f"repos/{REPO}/actions/artifacts/{item['id']}/zip"],
            stdout=archive,
            check=True,
        )
        archive.seek(0)
        digest = hashlib.file_digest(archive, "sha256").hexdigest()
        if "sha256:" + digest != item["digest"]:
            raise ValueError(f"Artifact checksum mismatch: {name}")
        with zipfile.ZipFile(archive) as z:
            for member in z.namelist():
                path = PurePosixPath(member)
                if (
                    path.is_absolute()
                    or ".." in path.parts
                    or not (dst / member).resolve().is_relative_to(dst.resolve())
                ):
                    raise ValueError(f"Unsafe artifact member: {name}")
            dst.mkdir(parents=True, exist_ok=False)
            # zipfile checks CRCs while extracting. A failure aborts this job.
            z.extractall(dst)
    print(f"Verified {name} ({digest})")


def main():
    if os.environ["GITHUB_REPOSITORY"] != REPO:
        raise ValueError("Wrong repository")
    run_id = int(os.environ["GITHUB_RUN_ID"])
    head_sha = os.environ["GITHUB_SHA"]
    if run_id <= 0 or not re.fullmatch(r"[0-9a-f]{40}", head_sha):
        raise ValueError("Invalid current GitHub Actions run or revision")
    result = api(f"actions/runs/{run_id}/artifacts?per_page=100")
    selected = select_artifacts(result, run_id, head_sha)
    for name in NAMES:
        stage_archive(selected[name], ROOT / "third_party_source")


if __name__ == "__main__":
    main()
