#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
src="${CPYTHON_SOURCE:?Set CPYTHON_SOURCE}"
out="${1:?Specify output directory}"
rev=b703b2c5e704341d61e367b9b940b77ed11dded0
test "$(git -C "$src" rev-parse HEAD)" = "$rev"
test -z "$(git -C "$src" status --porcelain)"
mkdir -p "$out"
out="$(cd "$out" && pwd)"
mkdir "$out/deps"
python3 - "$root/scripts/python-armv7-deps.json" "$out/deps" <<'PY'
import hashlib,json,pathlib,subprocess,sys
for item in json.loads(pathlib.Path(sys.argv[1]).read_text()):
    p=pathlib.Path(sys.argv[2])/item["name"]
    subprocess.run(["curl","-fL","--retry","3","-o",str(p),item["url"]],check=True)
    with p.open("rb") as f:
        if hashlib.file_digest(f,"sha256").hexdigest()!=item["sha256"]:
            raise ValueError("Dependency checksum mismatch: "+item["name"])
PY
export ANDROID_API_LEVEL=25
# The upstream per-host target assumes a matching build interpreter already exists.
python3 "$src/Android/android.py" configure-build 2>&1 | tee "$out/build.log"
python3 "$src/Android/android.py" make-build 2>&1 | tee -a "$out/build.log"
test -x "$src/cross-build/build/python"
"$src/cross-build/build/python" -c 'import sys; assert sys.version_info[:3] == (3, 14, 10)'
python3 "$src/Android/android.py" build arm-linux-androideabi --cache-dir "$out/deps" 2>&1 | tee -a "$out/build.log"
python3 "$src/Android/android.py" package arm-linux-androideabi
mapfile -t packages < <(find "$src/cross-build" -path '*/dist/*' -name '*.tar.gz')
test "${#packages[@]}" -eq 1
cp "${packages[0]}" "$out/python.tar.gz"
python3 "$root/scripts/build_python_runtime.py" --abi armeabi-v7a --source-built --package "$out/python.tar.gz" --ndk "$ANDROID_HOME/ndk/28.2.13676358" --output "$out/result"
git -C "$src" archive --format=tar.gz --prefix=cpython-3.14.10/ "$rev" > "$out/result/records/cpython-source.tar.gz"
cp "$root/scripts/python-armv7-deps.json" "$root/scripts/build_python_armv7.sh" "$out/result/records/"
cp "$out/build.log" "$out/result/records/"
sha256sum "$out/python.tar.gz" > "$out/result/records/source-built-package.sha256"
