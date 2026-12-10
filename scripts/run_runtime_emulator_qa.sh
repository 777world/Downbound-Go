#!/usr/bin/env bash
# Disposable GitHub runner only; never production-sign test artifacts.
set -euo pipefail
sdk="${ANDROID_HOME:?}"
bt="$sdk/build-tools/36.0.0"
out="$(mktemp -d)"
trap '"$sdk/platform-tools/adb" emu kill >/dev/null 2>&1 || true; rm -rf "$out"' EXIT
test -e /dev/kvm
if ! test -r /dev/kvm || ! test -w /dev/kvm; then
 sudo setfacl -m "u:$(id -un):rw" /dev/kvm
fi
sdkmanager --install 'emulator' 'platform-tools' 'system-images;android-35;google_apis;x86_64'
printf 'no\n' | avdmanager create avd --name downbound-ci --package 'system-images;android-35;google_apis;x86_64'
"$sdk/emulator/emulator" -avd downbound-ci -no-window -no-audio -no-snapshot -no-boot-anim -gpu swiftshader_indirect > "$out/emulator.log" 2>&1 &
adb="$sdk/platform-tools/adb"
timeout 180 "$adb" wait-for-device
deadline=$((SECONDS+300))
while [ "$("$adb" shell getprop sys.boot_completed | tr -d '\r')" != 1 ]; do
 if (( SECONDS >= deadline )); then tail -80 "$out/emulator.log"; exit 1; fi
 sleep 5
done
keytool -genkeypair -alias qa -keystore "$out/qa.p12" -storetype PKCS12 -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=Ephemeral Android Runtime QA'
test_apk="$(find app/build/outputs/apk/androidTest -name '*.apk' -print -quit)"
test -f "$test_apk"
for pair in "app/build/outputs/apk/release/app-x86_64-release-unsigned.apk:app" "$test_apk:test"; do
 src="${pair%:*}"
 name="${pair##*:}"
 "$bt/zipalign" -P 16 -f 4 "$src" "$out/$name-aligned.apk"
 "$bt/apksigner" sign --ks "$out/qa.p12" --ks-pass pass:android --ks-key-alias qa --out "$out/$name.apk" "$out/$name-aligned.apk"
 "$bt/apksigner" verify "$out/$name.apk"
 "$adb" install -t "$out/$name.apk"
done
timeout 180 "$adb" shell am instrument -w -e phase runtime-integrated com.downbound.mobile.test/com.downbound.mobile.ExportQaInstrumentation | tee "$out/runtime-test.txt"
grep -F 'INTEGRATED_RUNTIME_QA_PASS' "$out/runtime-test.txt"
