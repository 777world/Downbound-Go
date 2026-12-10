#!/usr/bin/env bash
# Disposable GitHub runner only; never production-sign test artifacts.
set -euo pipefail
sdk="${ANDROID_HOME:?}"
bt="$sdk/build-tools/36.0.0"
adb="$sdk/platform-tools/adb"
out="$(mktemp -d)"
logs="${RUNNER_TEMP:-/tmp}/downbound-runtime-qa-logs"
mkdir -p "$logs"
emu_pid=
serial=emulator-5554
cleanup() {
    local rc=$?
    set +e
    if (( rc != 0 )); then
        echo "Runtime QA failed (exit $rc); collecting diagnostics."
        df -h
        "$adb" devices -l
        if [ -f "$logs/emulator.log" ]; then tail -150 "$logs/emulator.log"; fi
        timeout 15 "$adb" -s "$serial" logcat -d -t 500 > "$logs/logcat.txt" 2>&1
    fi
    timeout 10 "$adb" -s "$serial" emu kill >/dev/null 2>&1 || true
    if [ -n "$emu_pid" ]; then kill "$emu_pid" >/dev/null 2>&1 || true; fi
    rm -rf "$out"
    exit "$rc"
}
trap cleanup EXIT
test -e /dev/kvm
if ! test -r /dev/kvm || ! test -w /dev/kvm; then
    sudo setfacl -m "u:$(id -un):rw" /dev/kvm
fi
df -h
sdkmanager --install 'emulator' 'platform-tools' 'system-images;android-35;google_apis;x86_64'
export ANDROID_AVD_HOME="$out/avd"
mkdir -p "$ANDROID_AVD_HOME"
printf 'no\n' | avdmanager create avd --force --name downbound-ci --package 'system-images;android-35;google_apis;x86_64' --abi x86_64
"$sdk/emulator/emulator" -list-avds | tee "$logs/avds.txt"
grep -Fx downbound-ci "$logs/avds.txt"
"$sdk/emulator/emulator" -accel-check | tee "$logs/accel.txt"
"$adb" start-server
# Explicit stdin detachment prevents a headless emulator from waiting for input.
"$sdk/emulator/emulator" -avd downbound-ci -port 5554 -no-window -no-audio -no-snapshot -no-boot-anim -no-metrics -gpu swiftshader_indirect -accel on -cores 2 -memory 2048 -partition-size 2048 </dev/null > "$logs/emulator.log" 2>&1 &
emu_pid=$!
deadline=$((SECONDS+480))
while true; do
    if ! kill -0 "$emu_pid" 2>/dev/null; then
        echo "Emulator process exited before Android booted."
        exit 1
    fi
    state="$(timeout 5 "$adb" -s "$serial" get-state 2>/dev/null || true)"
    if [ "$state" = device ]; then
        boot="$(timeout 5 "$adb" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
        if [ "$boot" = 1 ]; then break; fi
    fi
    if (( SECONDS >= deadline )); then echo "Android boot deadline exceeded"; exit 1; fi
    sleep 5
done
"$adb" -s "$serial" shell getprop ro.build.version.sdk
"$adb" -s "$serial" shell input keyevent 82
keytool -genkeypair -alias qa -keystore "$out/qa.p12" -storetype PKCS12 -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=Ephemeral Android Runtime QA'
test_apk="$(find app/build/outputs/apk/androidTest -name '*.apk' -print -quit)"
test -f "$test_apk"
for pair in "app/build/outputs/apk/release/app-x86_64-release-unsigned.apk:app" "$test_apk:test"; do
    src="${pair%:*}"
    name="${pair##*:}"
    "$bt/zipalign" -P 16 -f 4 "$src" "$out/$name-aligned.apk"
    "$bt/apksigner" sign --ks "$out/qa.p12" --ks-pass pass:android --ks-key-alias qa --out "$out/$name.apk" "$out/$name-aligned.apk"
    "$bt/apksigner" verify "$out/$name.apk"
    "$adb" -s "$serial" install -t "$out/$name.apk"
done
timeout 180 "$adb" -s "$serial" shell am instrument -w -e phase runtime-integrated com.downbound.mobile.test/com.downbound.mobile.ExportQaInstrumentation | tee "$logs/runtime-test.txt"
grep -F 'INTEGRATED_RUNTIME_QA_PASS' "$logs/runtime-test.txt"
