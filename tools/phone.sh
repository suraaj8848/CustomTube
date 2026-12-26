#!/usr/bin/env bash
# Starts the hidden test phone on port 5590 (no window, no sound). Creates it the first time; that needs the Android 15 system image (see docs/DEVELOPMENT.md).
W="$(cd "$(dirname "$0")" && pwd)/.work"; mkdir -p "$W"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}" ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$W/avd}"; mkdir -p "$ANDROID_AVD_HOME"
[ -z "${JAVA_HOME:-}" ] && [ -d "$HOME/Android/jdk-21" ] && export JAVA_HOME="$HOME/Android/jdk-21"
if [ ! -e "$ANDROID_AVD_HOME/vidora.ini" ]; then
  M=$(ls -d "$ANDROID_HOME"/cmdline-tools/*/bin/avdmanager | tail -1)
  echo no | "$M" create avd -n vidora -k "system-images;android-35;default;x86_64" -p "$ANDROID_AVD_HOME/vidora.avd" || exit 1
  printf 'hw.lcd.width=1080\nhw.lcd.height=2400\nhw.lcd.density=420\nhw.ramSize=3072\nhw.keyboard=yes\n' >> "$ANDROID_AVD_HOME/vidora.avd/config.ini"
fi
"$ANDROID_HOME/emulator/emulator" -avd vidora -port 5590 -no-window -no-audio -no-snapshot -no-boot-anim -gpu ${GPU:-swangle_indirect}
echo "$(date +%T) the test phone ended with code $?" >> "$W/phone-ends.log"
