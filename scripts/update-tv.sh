#!/bin/bash
# Pull, build and install on the TV: update-tv.sh <address:port>  (or set TV_ADDR)
# Needs local.properties (sdk.dir and the signing key, see FORK.md).
set -euo pipefail
cd "$(dirname "$0")/.."
tv=${1:-${TV_ADDR:?usage: update-tv.sh <address:port>}}
sdk=$(sed -n 's/^sdk\.dir=//p' local.properties)
adb="$sdk/platform-tools/adb"
export ANDROID_HOME="$sdk"
export JAVA_HOME=${JAVA_HOME:-$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home}

git pull --ff-only
git submodule update --init --recursive --force
./gradlew assembleRelease
"$adb" connect "$tv"
"$adb" -s "$tv" install -r app/build/outputs/apk/release/app-release.apk
"$adb" -s "$tv" shell am start -n io.github.jqssun.airplay/.MainActivity
