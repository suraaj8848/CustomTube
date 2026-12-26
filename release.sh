#!/usr/bin/env bash
# ./release.sh 1.0.0 1  -> out/CustomTube-1.0.0.apk (all current phones) and out/CustomTube-1.0.0-old-phones.apk
set -euo pipefail; cd "$(dirname "$0")"; v=$1; code=$2; mkdir -p tools/.work; SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
[ -s vidora.jks ] && [ -s keystore.properties ] || { echo "The signing key is missing. Copy vidora.jks and keystore.properties into this folder first. To build your own app instead, see docs/DEVELOPMENT.md."; exit 1; }
./g :app:assembleRelease -PappVersion="$v" -Pcode="$code" > tools/.work/release.log 2>&1 || { grep -nE '^e: |ERROR|error:|Missing class|What went wrong' -A4 tools/.work/release.log | cut -c1-240 | head -40; exit 1; }
mkdir -p out; O=app/build/outputs/apk/release
cp $O/app-arm64-v8a-release.apk "out/CustomTube-$v.apk"; cp $O/app-armeabi-v7a-release.apk "out/CustomTube-$v-old-phones.apk"
"$(ls -d "$SDK"/build-tools/* | tail -1)/apksigner" verify --print-certs "out/CustomTube-$v.apk" | head -2; ls -lh out $O/*x86_64* | awk '{print $5,$9}'
