#!/usr/bin/env bash
# Builds the APK. Add "install" to also put it on a phone connected over ADB.
set -euo pipefail
cd "$(dirname "$0")"

# Tools downloaded next to this folder, if any.
if [ -x "$PWD/../tools/jdk/bin/javac" ]; then
  export JAVA_HOME="$PWD/../tools/jdk" PATH="$PWD/../tools/jdk/bin:$PATH"
fi

major=$(javac -version 2>&1 | grep -oE '[0-9]+' | head -1 || true)
if [ -z "$major" ] || [ "$major" -lt 17 ]; then
  echo "JDK 17 or newer is needed. On Linux Mint: sudo apt install openjdk-21-jdk"
  exit 1
fi

sdk=""
for dir in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$PWD/../tools/sdk" "$HOME/Android/Sdk" "$PWD/.android-sdk"; do
  if [ -n "$dir" ] && [ -d "$dir/platform-tools" ]; then sdk="$dir"; break; fi
done

if [ -z "$sdk" ]; then
  sdk="$PWD/.android-sdk"
  echo "No Android SDK found. Downloading Google's command-line tools into $sdk"
  mkdir -p "$sdk/cmdline-tools"
  curl -fL -o "$sdk/tools.zip" \
    https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip
  unzip -q -o "$sdk/tools.zip" -d "$sdk/cmdline-tools"
  rm -rf "$sdk/cmdline-tools/latest" "$sdk/tools.zip"
  mv "$sdk/cmdline-tools/cmdline-tools" "$sdk/cmdline-tools/latest"
  echo "Google asks you to accept its SDK licences next."
  "$sdk/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$sdk" --licenses
  "$sdk/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$sdk" "platform-tools"
fi

export ANDROID_HOME="$sdk"
# Gradle downloads the matching Android platform and build tools itself.
./gradlew :app:assembleDebug

apk=app/build/outputs/apk/debug/app-debug.apk
echo "Built: $PWD/$apk"
if [ "${1:-}" = "install" ]; then "$sdk/platform-tools/adb" install -r "$apk"; fi
