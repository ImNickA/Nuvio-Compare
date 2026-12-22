#!/bin/bash
# Local testing only. Keep release caches and the SideStore feed untouched.
set -euo pipefail
cd "$(dirname "$0")/.."
export IOS_CONFIGURATION=Debug
export DEVELOPER_DIR="${DEVELOPER_DIR:-/Applications/Xcode.app/Contents/Developer}"
export JAVA_HOME="${JAVA_HOME:-$(/usr/libexec/java_home -v 17)}"
if [[ -z "${ANDROID_HOME:-}" && -d build/android-sdk ]]; then
    export ANDROID_HOME="$PWD/build/android-sdk"
fi
export GRADLE_OPTS="${GRADLE_OPTS:-} -Dorg.gradle.configureondemand=true -Dorg.gradle.configuration-cache=false -Dorg.gradle.workers.max=2 -Dorg.gradle.project.kotlin.incremental.native=${INCREMENTAL_NATIVE:-true}"
exec bash scripts/build-ios-ipa.sh
