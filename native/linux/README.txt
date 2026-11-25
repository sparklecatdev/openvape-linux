Experimental Linux injector port — Forge 1.8.9
============================================

Historical injector prototype documentation. For the drop-in Forge mod and
current installation instructions, use ../../README.md and ../../FORGE-MOD.txt.
The mod's Forge GUI rendering fallback supersedes the prototype's render path.

Status
------
This port builds a Linux x86_64 JVMTI agent (libVape421Native.so), a small
explicit-PID Attach launcher, and the existing Java payload with Linux helpers.
It targets a 64-bit Java 8 JVM running Forge Minecraft 1.8.9.

Native compilation, the full payload build, Java 8 bytecode verification, and
a disposable Java 8 fixture passed. The fixture tests the packaged shaded
helpers, using a replacement NativeBridge.start() that never constructs Vape.
It verifies attach, game-thread scheduling, class capture and redefinition,
resource access, native registration, key translation and state, nonvirtual
method invocation, and keyboard/mouse event delivery and cancellation.

No actual Minecraft instance, rendering, real window input, launcher integration,
or full client startup has been tested. This is a port to review and test,
not a confirmed working Linux release or a malware audit.

Verified upstream facts (checked 2026-11-24)
------------------------------------------
Repository: https://codeberg.org/n45/vape-v4
Base commit: 9e9e90e178018bcf43ee5d50dc9dfa975496a34b
That commit has no Git signature. Its README describes an unofficial recovery,
not vendor source or a vendor-signed distribution. The phrase "not ratted" in
the repository description is not independent evidence of safety.

b2 release: https://codeberg.org/n45/vape-v4/releases/tag/b2
Metadata: https://codeberg.org/api/v1/repos/n45/vape-v4/releases/tags/b2
b2 tag commit: cbea9ed93680e86d43d323773431f1b989fab1d7
The b2 attachment list contains only Vape421Injector.exe (19,968 bytes) and
Vape421Native.dll (24,359,424 bytes). No Linux executable or .so is listed.
The upstream native CMake file explicitly rejects non-Windows builds and
requires MSVC. We read release metadata; neither release binary was executed
or downloaded for this work. We did not establish binary/source equivalence.

What changed
------------
* Added Agent_OnAttach instead of porting remote LoadLibraryW injection.
  Attach uses the JVM's own loadAgentPath mechanism and an explicit PID.
  It requires the same non-root user; no ptrace or system policy changes.
* Reused the common JNI/JVMTI bridge behind a small POSIX compatibility layer.
* Added the payload URL directly to the game LaunchClassLoader, keeping game
  callbacks and payload classes visible through the same loader.
* Validated Java 8 / Linux / Forge 1.8.9, then scheduled startup on the game's
  thread rather than doing OpenGL-sensitive startup on the Attach Listener.
* Added an experimental runTick hook around Keyboard.next() and Mouse.next().
  It translates in-window LWJGL 2 events for the recovered Win32-shaped input
  dispatcher. It does not consume input globally or replace LinuxDisplay natives.
* Fixed JNI exception checks encountered by the fixture and pinned the official
  Gradle 8.8 distribution checksum in the wrapper properties.

Limits
------
Synthetic mouse messages (smd) throw UnsupportedOperationException. Modules
depending on them are unsupported. No Linux equivalent of Win32 window handles
or loader-controller token handoff is provided; gat returns the standalone "0"
sentinel used by the existing recovery's local profile API path.

The keyboard mapping uses the existing legacy key table and basic US virtual-key
translation; non-US layouts, IME, repeats, focus transitions and clipboard need
real-window testing. Modern Fabric/Lunar/Badlion clients are outside this port's
target. A modified Forge runTick may fail the hook's call-site checks.

The upstream native stubs remain stubs. No source-wide security audit or
Windows regression test was performed. Attach is not transactional: a failure
may leave classes/native registrations in place. Restart the target before
retrying. There is no live unload or hot-reload support.

Isolated first Minecraft test
----------------------------
Use a disposable Linux x86_64 VM with graphics support. Do not expose your host
home, account files, clipboard, or writable shared folders to it. Transfer this
bundle into the guest, then disconnect the transfer share. A separate launcher
instance/game directory on your normal user account does not isolate native code.

Inside the guest, install Java 8 through the normal distro package manager and
prepare a fresh Forge 1.8.9 instance using your trusted launcher and your own
Minecraft installation/account. On Arch the JDK package is jdk8-openjdk:
  https://archlinux.org/packages/extra/x86_64/jdk8-openjdk/

Select /usr/lib/jvm/java-8-openjdk/bin/java as that instance's Java executable.
Download needed game assets using the trusted launcher before testing this
payload. Take a clean VM snapshot. Start the ordinary Forge game, then disable
the VM's network adapter at the hypervisor before attaching this payload.
Use a new singleplayer world. The loopback profile API still needs loopback;
the guest should have no external network access.

The following commands run INSIDE THE GUEST, after extracting the test archive.
If the archive is in your current directory:

  tar -xzf vape-linux-forge189-test.tar.gz
  cd vape-linux-forge189
  sha256sum -c SHA256SUMS
  /usr/lib/jvm/java-8-openjdk/bin/jps -l
  read -r -p 'Forge JVM PID from that list: ' game_pid

First load only the probe (no payload URL, native bridge registration or game
class transformation). It still loads the reviewed native library into the VM:

  /usr/lib/jvm/java-8-openjdk/bin/java \
    -cp ".:/usr/lib/jvm/java-8-openjdk/lib/tools.jar" \
    Attach "$game_pid" "$PWD/libVape421Native.so" probe

Look in the game/launcher console for:
  [Vape421 Linux] probe pid=..., redefine=1, retransform=1; no payload loaded

Then attach the client payload, in that same isolated guest:

  /usr/lib/jvm/java-8-openjdk/bin/java \
    -cp ".:/usr/lib/jvm/java-8-openjdk/lib/tools.jar" \
    Attach "$game_pid" "$PWD/libVape421Native.so" "$PWD/payload.jar"

"Bootstrap queued" means only that the task was queued. Completion is a separate
game-console line:
  [Vape421 Linux] NativeBridge.start and input hooks completed

Check that the singleplayer world still renders, then try the client's configured
GUI key and ordinary keyboard/mouse input. Stop at the first error and preserve
the launcher console output. No game success is assumed from the fixture result.

The existing client starts a loopback HTTP profile service on 127.0.0.1:8080 and
normally stores data under ~/.vape/api-data inside the guest. Its recovered
account/alternate-account and avatar features also contain external URLs. Keep
external networking disabled during this test. Close the game to remove the
in-process changes; discard or restore the clean guest before reconnecting it.

If attach fails, check the PID, Java 8, UID and the game's console. Use a normal
distro launcher in this guest, so the injector and game share a PID/mount
namespace. A Flatpak launcher or -XX:+DisableAttachMechanism can prevent attach.
Do not run the injector with sudo or weaken ptrace restrictions to work around
this. Restart the test JVM before another payload attempt.

Rebuild from source
-------------------
Use a separate build directory in your disposable environment. The source patch
applies to exactly the base commit above, not to the b2 tag or an unknown checkout.
Copy linux-forge189-port.patch into the parent directory before these commands:

  git -c core.hooksPath=/dev/null clone --no-checkout https://codeberg.org/n45/vape-v4.git vape-linux-source
  cd vape-linux-source
  git -c core.hooksPath=/dev/null checkout --detach 9e9e90e178018bcf43ee5d50dc9dfa975496a34b
  git apply --check ../linux-forge189-port.patch
  git apply ../linux-forge189-port.patch

Review the patch and build files before executing them. Install JDK 17 for
Gradle, JDK 8 for the target and JNI headers, CMake >=3.21, a C compiler, and
Ninja. Arch provides jdk17-openjdk and jdk8-openjdk; select JDKs by absolute path
rather than changing the system default. Upstream requires Gradle exactly 8.8.

The bundled wrapper JAR matched Gradle's published checksum during this review:
  cb0da6751c2b753a16ac168bb354870ebb1e162e9083f116729cec9c781156b8
Official checksum:
  https://services.gradle.org/distributions/gradle-8.8-wrapper.jar.sha256
Verify the local JAR against that official checksum before using the wrapper:

  sha256sum gradle/wrapper/gradle-wrapper.jar

The patch pins the distribution checksum to:
  a4b4158601f8636cdeeab09bd76afb640030bb5b144aafe261a5e8af027dc612
Official checksum:
  https://services.gradle.org/distributions/gradle-8.8-bin.zip.sha256

After verification and review:

  JAVA_HOME=/usr/lib/jvm/java-17-openjdk sh ./gradlew --no-daemon \
    injectionJar verifyInjectionPayload verifyRecoveredSources verifyRecoveredSourceQuality -PtargetRelease=8

  cmake -S native/linux -B build/native-linux -G Ninja \
    -DCMAKE_BUILD_TYPE=Release -DVAPE421_JAVA_HOME=/usr/lib/jvm/java-8-openjdk
  cmake --build build/native-linux

  mkdir -p build/linux-attach
  /usr/lib/jvm/java-8-openjdk/bin/javac -d build/linux-attach native/linux/Attach.java

Outputs:
  build/native-linux/dist/libVape421Native.so
  build/libs/vape421-product-recovery-4.21-recovered-injection.jar
  build/linux-attach/Attach.class

The upstream prepareInjectionBundle/buildNative tasks still target Windows;
use the standalone native/linux CMake project for this port.

To repeat the disposable fixture after building, set JAVASSIST_JAR to the
org.javassist:javassist:3.29.2-GA JAR downloaded by Gradle, then run:

  TARGET_JAVA_HOME=/usr/lib/jvm/java-8-openjdk \
    JAVASSIST_JAR=/absolute/path/to/javassist-3.29.2-GA.jar \
    timeout 45s bash native/linux/tests/run.sh build/native-linux/dist/libVape421Native.so

The fixture has no Minecraft/account/network requirement. Temurin 8 produced a
JNI warning during URLClassLoader fixture startup even without this agent; the
test checks for JNI warnings/errors after FIXTURE_READY. No such diagnostics
remained during the final attach/bridge/input test interval.

Attach API reference:
  https://docs.oracle.com/javase/8/docs/jdk/api/attach/spec/com/sun/tools/attach/VirtualMachine.html
Agent_OnAttach reference:
  https://docs.oracle.com/javase/8/docs/platform/jvmti/jvmti.html#onattach

Checksums identify files and official build-tool downloads; they do not certify
the recovered client's behavior. The upstream license and third-party notices
remain applicable. No existing desktop application was injected during this work.
