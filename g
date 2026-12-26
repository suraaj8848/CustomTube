#!/usr/bin/env bash
# Runs Gradle. Uses the tools in ~/Android if nothing else is set.   ./g :app:assembleDebug
cd "$(dirname "$0")"
[ -z "${JAVA_HOME:-}" ] && [ -d "$HOME/Android/jdk-21" ] && export JAVA_HOME="$HOME/Android/jdk-21"
[ -z "${ANDROID_HOME:-}" ] && [ -d "$HOME/Android/Sdk" ] && export ANDROID_HOME="$HOME/Android/Sdk"
exec ./gradlew --console=plain "$@"
