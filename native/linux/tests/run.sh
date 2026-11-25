#!/usr/bin/env bash
set -euo pipefail
: "${TARGET_JAVA_HOME:?Set TARGET_JAVA_HOME to a 64-bit Java 8 JDK}"
: "${JAVASSIST_JAR:?Set JAVASSIST_JAR to the declared 3.29.2-GA dependency}"
repo=$(cd "$(dirname "$0")/../../.." && pwd)
test_source="$repo/native/linux/tests"
test_build="$repo/build/linux-fixture"
library=$(realpath "${1:?Pass the built libVape421Native.so}")
mkdir -p "$test_build/launcher" "$test_build/game" "$test_build/payload"
javac="$TARGET_JAVA_HOME/bin/javac"
java="$TARGET_JAVA_HOME/bin/java"
"$javac" -source 8 -target 8 -d "$test_build/launcher" \
    "$test_source/LaunchClassLoader.java" "$test_source/FixtureMain.java" "$repo/native/linux/Attach.java"
"$javac" -source 8 -target 8 -cp "$JAVASSIST_JAR:$repo/build/classes/java/main" \
    -d "$test_build/game" "$test_source/ForgeVersion.java" "$test_source/Keyboard.java" \
    "$test_source/Mouse.java" "$test_source/Display.java" "$test_source/Minecraft.java" \
    "$test_source/gg.java" "$test_source/NativeBridge.java"
mkdir -p "$test_build/payload/gg/vape/runtime" "$test_build/payload/gg/vape/input"
cp "$test_build/game/gg/vape/runtime/NativeBridge.class" "$test_build/payload/gg/vape/runtime/"
rm -r "$test_build/game/gg"
"$TARGET_JAVA_HOME/bin/jar" cf "$test_build/game.jar" -C "$test_build/game" .
# Exercise the shipped shaded helpers/dependencies, replacing only client
# startup with the test double so no Vape instance or profile API is started.
cp "$repo/build/libs/vape421-product-recovery-4.21-recovered-injection.jar" "$test_build/payload.jar"
"$TARGET_JAVA_HOME/bin/jar" uf "$test_build/payload.jar" -C "$test_build/payload" gg/vape/runtime/NativeBridge.class
"$java" -Xcheck:jni -cp "$test_build/launcher:$JAVASSIST_JAR" FixtureMain "$test_build/game.jar" > "$test_build/target.log" 2>&1 &
fixture_pid=$!
trap 'kill "$fixture_pid" 2>/dev/null || true' EXIT
for attempt in {1..50}; do
    if rg -q FIXTURE_READY "$test_build/target.log"; then break; fi
    sleep 0.1
done
"$java" -cp "$test_build/launcher:$TARGET_JAVA_HOME/lib/tools.jar" Attach "$fixture_pid" "$library" probe
"$java" -cp "$test_build/launcher:$TARGET_JAVA_HOME/lib/tools.jar" Attach "$fixture_pid" "$library" "$test_build/payload.jar"
wait "$fixture_pid"
cat "$test_build/target.log"
rg -q FIXTURE_PASSED "$test_build/target.log"
# Temurin 8 emits a startup warning with this URLClassLoader fixture even
# without loading our library. Check only the interval after FIXTURE_READY.
if sed -n '/FIXTURE_READY/,$p' "$test_build/target.log" | rg -q 'WARNING in native method|FATAL ERROR in native method|WARNING: JNI local refs'; then
    echo 'JNI validation reported a warning or error' >&2
    exit 1
fi
