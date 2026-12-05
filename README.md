# OpenVape Linux

An unofficial **Minecraft 1.8.9 mod for Linux x86_64**, based on the
[n45/vape-v4 recovery](https://codeberg.org/n45/vape-v4).

The same JAR supports these runtimes:

| Minecraft 1.8.9 instance | 64-bit Java runtime |
| --- | --- |
| Forge 11.15.1.2318 | Java 8 |
| OneClient on Ornithe with ForgeCompat 1.1.9+1.8.9 | Java 25 or newer |

Drop the built JAR into your instance's `mods` folder, restart Minecraft, and
press **Right Shift** in a world to open the GUI. Existing profiles can change
that bind. The JAR contains the Linux native bridge and loads it on startup.

![GUI running with a Forge modpack](docs/gui.png)

## Build

Requirements:

- JDK 17 for the Java build.
- JDK 8 for the game and JNI/JVMTI headers.
- CMake 3.21 or newer and a C compiler.
- The bundled Gradle wrapper, pinned to Gradle 8.8.

On Arch Linux, with those JDKs installed:

```sh
JAVA_HOME=/usr/lib/jvm/java-17-openjdk sh ./gradlew --no-daemon \
  forge189Mod -PtargetRelease=8 -PnativeJavaHome=/usr/lib/jvm/java-8-openjdk
```

The result is:

```text
build/libs/openvape-4.21-linux-forge189.jar
```

Copy that JAR into your Minecraft 1.8.9 instance's `mods` folder. Use one copy, and
start a fresh Minecraft process when switching from an injected client.

The baseline Forge version is **11.15.1.2318**. The compile-time Forge API comes
from the official Forge Maven repository and is not bundled in the mod.

## What changed

- Forge mod metadata and automatic startup after the first completed client tick.
- ForgeCompat integration for Ornithe's intermediary names and input events.
- A bundled Linux JNI/JVMTI bridge loaded through `System.load`.
- LWJGL 2 keyboard and mouse events connected to the recovered input dispatcher.
- A player-name callback recursion fix with cleanup after exceptions.
- A Forge render-event fallback for modpacks that reject the recovered renderer
  rewrite. It draws only when the normal callback was missing in that frame.
- Private packages for ASM, Javassist and Gson, while retaining Minecraft's own
  LWJGL, Netty, Guava and Commons IO libraries.

## Status and limits

Tested on Linux x86_64 with Java 8, Forge 1.8.9, a singleplayer world, and visible
GUI panels. Testing also reproduced and fixed the invisible GUI with a modpack
containing renderer mixins. The screenshot above comes from that isolated test.

The recovered renderer rewrite can still report **error 62** with some modpacks.
The GUI fallback works around its missing draw callback; other hooks in that
rejected rewrite may remain unavailable. Synthetic mouse-message features are
also unsupported. Individual client features and every mod combination have
not been verified.

This is not an official Vape release or a source-wide security audit. The
recovered profile service uses `127.0.0.1:8080` and saves data under
`~/.vape/api-data`. Upstream account and avatar features contain external URLs.
Use a separate test instance and back up worlds before evaluating it.

On OneClient, ForgeCompat dispatches keyboard events after Minecraft handles them,
so a key shared with a game binding can trigger both actions. Remove the JAR and
restart Minecraft to disable OpenVape.

## Tests

Player-name recursion regression:

```sh
TARGET_JAVA_HOME=/usr/lib/jvm/java-8-openjdk python tests/nameformat/run.py
```

The smaller native/input fixture and test-only Forge smoke mod are documented
in [FORGE-MOD.txt](FORGE-MOD.txt). The smoke mod creates a disposable world,
toggles the GUI, captures a screenshot after rendering, then closes the client.
It is not included in the normal mod JAR.

## Upstream and license

Based on upstream commit
[`9e9e90e178018bcf43ee5d50dc9dfa975496a34b`](https://codeberg.org/n45/vape-v4/commit/9e9e90e178018bcf43ee5d50dc9dfa975496a34b).
The upstream project describes itself as an unofficial recovery of the Vape
4.21 Java layer and Windows bridge, not vendor source or a vendor-signed release.

The original [English](README_UPSTREAM_EN.md) and
[Chinese](README_UPSTREAM_ZH.md) READMEs are preserved. Their Windows release and
version-support claims describe upstream, not additional targets tested by this
port.

The upstream [CC0 notice](LICENSE) is retained. It covers only material the
contributors have the right to release; third-party libraries and assets retain
their respective rights and notices.
