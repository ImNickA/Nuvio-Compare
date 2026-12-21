#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export ANDROID_HOME="${ANDROID_HOME:-$PWD/build/android-sdk}"
mkdir -p "$ANDROID_HOME"
export GRADLE_OPTS="-Dorg.gradle.configureondemand=true -Dorg.gradle.configuration-cache=false -Dorg.gradle.workers.max=2 -Dorg.gradle.project.nuvio.ios.releaseDisablePhases=DevirtualizationAnalysis,Devirtualization,RemoveRedundantCallsToStaticInitializersPhase"
export IOS_CONFIGURATION=Release
export IOS_IPA_OUTPUT_DIR="$PWD/build/ios-ipa"
version="$(sed -n 's/^MARKETING_VERSION=//p' iosApp/Configuration/Version.xcconfig)"
bash scripts/prepare-ios-dependencies.sh
./gradlew :composeApp:generateRuntimeConfigs
config=composeApp/build/generated/runtime-config/kotlin/com/nuvio/app/core/network/SupabaseConfig.kt
if ! grep -Eq 'const val URL = "https://[^"]+"' "$config" ||
   ! grep -Eq 'const val ANON_KEY = "[^"]+"' "$config"; then
    echo "Nuvio sign-in configuration missing. Set NUVIO_SUPABASE_URL and NUVIO_SUPABASE_ANON_KEY in local.properties or the build environment." >&2
    exit 1
fi
bash scripts/build-ios-ipa.sh "$version"
python3 scripts/package-ipad.py "$IOS_IPA_OUTPUT_DIR/nuvio-$version-enhanced-release.ipa"
