#!/bin/bash
# De quoi construire des APK dans un environnement Claude Code dans le cloud.
# À coller dans « Setup script ». Accepte la licence du SDK Android de Google.
set -e
sdk="${ANDROID_HOME:-/opt/android-sdk}"
site=https://dl.google.com/android/repository
work=$(mktemp -d)

latest=$(curl -fsS "$site/repository2-3.xml" | grep -oE 'commandlinetools-linux-[0-9]+_latest.zip' | sort -V | tail -1)
curl -fsS -o "$work/tools.zip" "$site/$latest"
unzip -q "$work/tools.zip" -d "$work"
mkdir -p "$sdk/cmdline-tools"
rm -rf "$sdk/cmdline-tools/latest"
mv "$work/cmdline-tools" "$sdk/cmdline-tools/latest"

manager="$sdk/cmdline-tools/latest/bin/sdkmanager"
yes | "$manager" --licenses > /dev/null || true
"$manager" "platform-tools" "platforms;android-36" "build-tools;36.0.0" > /dev/null
rm -rf "$work"
