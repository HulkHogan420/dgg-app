#!/usr/bin/env bash
# Tests parts of the app on a computer, without a phone. Build the app once first: that downloads the Kotlin compiler.
set -euo pipefail
cd "$(dirname "$0")/.."
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
code=app/src/main/java/local/dgg/app

java=java
if [ -x ../tools/jdk/bin/java ]; then java=../tools/jdk/bin/java; fi

# The compiler that Gradle keeps for the version the app is built with.
version=$(grep -oE 'kotlin-gradle-plugin:[0-9.]+' build.gradle.kts | cut -d: -f2)
kept="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
jar() {
  local found
  found=$(find "$kept/$1" -name '*.jar' ! -name '*-sources.jar' 2>/dev/null | sort -V | tail -1)
  if [ -z "$found" ]; then echo "Not found: $1. Build the app first, with ./build.sh" >&2; exit 1; fi
  echo "$found"
}
std=$(jar "org.jetbrains.kotlin/kotlin-stdlib/$version")
compiler=$(jar "org.jetbrains.kotlin/kotlin-compiler-embeddable/$version")
for part in "kotlin-script-runtime/$version" kotlin-reflect "kotlin-daemon-embeddable/$version"; do compiler+=:$(jar "org.jetbrains.kotlin/$part"); done
compiler+=:$std:$(jar org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm):$(jar org.jetbrains/annotations)

"$java" -Xmx900m -cp "$compiler" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -nowarn -cp "$std" -d "$work" \
  tests/stand-ins/*.kt tests/*.kt "$code"/{SiteCopy,Settings,SettingsSync,EmoteShape,Drafts,Whisper,Tv,Updates,Own}.kt

result=0
echo "== Settings"
"$java" -cp "$work:$std" local.dgg.app.SettingsTestKt || result=1
echo "== Emote sizes"
"$java" -cp "$work:$std" local.dgg.app.EmoteShapeTestKt || result=1
echo "== Writing and whispers"
"$java" -cp "$work:$std" local.dgg.app.WritingTestKt || result=1

echo "== Playing on a PS5"
"$java" -cp "$work:$std" local.dgg.app.TvTestKt || result=1

echo "== New versions"
"$java" -cp "$work:$std" local.dgg.app.UpdatesTestKt || result=1

echo "== Destiny's stream and trying again"
"$java" -cp "$work:$std" local.dgg.app.OwnTestKt || result=1

echo "== Reconnecting"
browser=$(command -v chromium || command -v chromium-browser || command -v google-chrome || true)
if [ -z "$browser" ]; then
  echo "Skipped: this one needs Chromium or Chrome"
else
  # The app's own code, not a copy that could grow old.
  helper=app/src/main/assets/helper/helper.js
  piece() { sed -n "/^  $1/,/^  }\$/p" "$helper"; }
  { echo 'let chat=null,failures=0,timer=0,checkedLogin=false,streams=null,streamFailures=0;'
    piece 'function connectChat()'; piece 'function giveUpIfStuck('; piece 'function connectStreams()'; } > "$work/helper.js"
  sed -e "/\/\* HELPER \*\//{r $work/helper.js" -e 'd}' tests/retry.html > "$work/retry.html"
  # Chromium from a snap can't open files in hidden or temporary folders, so the page is given in the address.
  page=$("$browser" --headless --disable-gpu --user-data-dir="$work/browser" --dump-dom "data:text/html;base64,$(base64 -w0 "$work/retry.html")" 2>/dev/null || true)
  echo "$page" | grep -E '^(ok|WRONG|ALL GOOD|[0-9]+ WRONG)' || true
  grep -q '^ALL GOOD' <<< "$page" || { echo "The reconnecting test failed"; result=1; }
fi
exit $result
