#!/bin/sh
# Run after the default Dev build, using its compiled classes and Kotlin runtime.
set -eu
cd "$(dirname "$0")/.."
classes=build/intermediates/built_in_kotlinc/standaloneDeveloper/compileStandaloneDeveloperKotlin/classes
catalog="${MOKSHA_HOME:?Set MOKSHA_HOME to the build checkout}/android/gradle/libs.versions.toml"
version=$(awk -F'"' '/^kotlin = / { print $2; exit }' "$catalog")
cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib"
[ -n "$version" ] && [ -d "$classes" ] || { echo "Build the default Dev APK first." >&2; exit 1; }
runtime=$(find "$cache/$version" -name "kotlin-stdlib-$version.jar" -print -quit)
[ -n "$runtime" ] || { echo "Missing Kotlin runtime for the Dev build." >&2; exit 1; }
for check in tests/PreferenceChecks.java tests/MediaChecks.java tests/QueueChecks.java tests/CatalogChecks.java; do
    "${JAVA_HOME:?Set JAVA_HOME to JDK 17}/bin/java" -cp "$classes:$runtime" "$check"
done
