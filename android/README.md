# FrostWire for Android

**A file sharing client, media player and simple file manager for your Android devices.**

FrostWire for Android lets you search and download files from the BitTorrent network and several popular cloud video services.

All the BitTorrent functionality is done using FrostWire's [jlibtorrent](https://github.com/frostwire/frostwire-jlibtorrent) library, a set of high level [libtorrent](https://github.com/arvidn/libtorrent) wrappers.

The FrostWire team is an active contributor to libtorrent and jlibtorrent always tries to stay on par with the latest libtorrent release.

![](https://i.imgur.com/U20h8cL.png)
- - -
# Coding guidelines

- **Keep it simple**.

- **Do not repeat yourself**. Re-use your own code and our code. It'll be faster to code, and easier to maintain.

- If you want to help, [Issue tracker](https://github.com/frostwire/frostwire/issues) is a good place to take a look at.

- Try to follow our coding style and formatting before submitting a patch.
 
- All pull requests should come from a feature branch created on your git fork. We'll review your code and will only merge it to the `master` branch if it doesn't break the build. If you can include tests for your pull request you get extra bonus points ;)

- When you submit a pull request, try to explain what issue you're fixing in detail and how you're fixing it in detail, so it's easier for us to read your patches.
  If it's too hard to explain what you're doing, you're probably making things more complex than they already are.
  Look and test your code well before submitting patches.

- We prefer well named methods and code re-usability than a lot of comments. Code should be self-explanatory.

Becoming a core collaborator with direct commit access to the upstream repository will only happen after we have received lots of great patches and we get to know you better.


# Build Requirements

Pre-requisites:

* **JDK 17 or later** ([OpenJDK](http://openjdk.java.net/) or [Oracle JDK](http://www.oracle.com/technetwork/java/index.html))
* **Python 3.7+** with `rich` (`pip install rich`) — for the launcher tool
* **Android SDK** - Minimum API 26 (Android 8.0 Oreo), Target API 34 (Android 14)
* **Android NDK 27.2.12479018** (set `ANDROID_NDK_HOME`, or install it under your SDK's `ndk/` folder)
* **Rust** (`rustup target add aarch64-linux-android x86_64-linux-android`) and **cargo-ndk** (`cargo install cargo-ndk`): the `telluride` git submodule (`git submodule update --init telluride`) is built into `libtelluride_jni.so` by the `buildTellurideNative` Gradle task. Without Rust, pass `-PtellurideLibsDir=/path` with a prebuilt `<abi>/libtelluride_jni.so` tree (the `libtelluride-android` artifact of the telluride release workflow)
* **Gradle** (included with the `gradlew` Gradle Wrapper script)
* **Git** to clone and version control the project

Make sure your `JAVA_HOME` and `PATH` environment variables are set correctly.

Example on a Linux/Mac system's `.bashrc` or `.zshrc` file:

```bash
export JAVA_HOME=/path/to/jdk17
export PATH=${PATH}:${JAVA_HOME}/bin
```

For Android SDK, you can download it via [Android Studio](https://developer.android.com/studio/) or as standalone tools.

We recommend using [Android Studio](https://developer.android.com/studio/) as your development environment (it handles most configuration automatically).


# Submitting Pull Requests

- Fork the project.

- No matter how small your change will be, create a feature branch for it.

- Make sure the name of your feature branch describes what you're trying to fix. If you don't know what to name it and there's an issue created for it, name your branch `issue-233` (where 233 would be the number of the issue you're fixing).

- If your branch has taken a while to be accepted for merging into master, it's very likely that the `master` branch will have moved forward while you work. In this case, make sure to sync your `master`.
 
```
git checkout master
git pull upstream master
```
   and then rebase your branch to bring it up to speed so it can be merged properly:
```
git checkout my-branch
git rebase master
```
   as you do this you may have to fix any possible conflicts, just follow the instruction git gives you if this is your first time.

- Make sure to `squash` any cosmetic commits into the body of your work so that we don't pollute the history and you don't get more bitcoins than you should from the rest of the collaborators for things like fixing a typo you just introduced on your branch.


# Build instructions

## Android Studio

1. Make sure you have [Android Studio](https://developer.android.com/studio/) properly installed.
2. Open the project in Android Studio.
3. Wait for gradle sync and indices to update.
4. Should work out of the box.

## Command line

To build a debug APK:

```bash
./gradlew assemblePlus1Debug
```

The built APK will be located at `build/outputs/apk/plus1/debug/`.

To install directly on a connected device or emulator:

```bash
./gradlew installPlus1Debug
```

The built APK will be located at `build/outputs/apk/plus1/debug/`.

To run tests:

```bash
./gradlew test
```

See the [Running Tests](#running-tests) section below for details on how to run specific test suites.

To clean build artifacts:

```bash
./gradlew clean
```

For more build options:

```bash
./gradlew tasks
```

On Windows, use `gradlew.bat` instead of `./gradlew`.


## FrostWire Launcher (TUI)

A command-line launcher with a TUI for building, installing, running and debugging FrostWire without Android Studio.

```bash
python3 frostwire_launcher.py
```

Features:
- **Interactive device picker** — lists all connected physical devices and emulators
- **AVD management** — create and delete Android Virtual Devices from SDK system images
- **One-shot build + install + launch** — select a device and the tool handles everything
- **Live logcat viewer** — streams FrostWire process output (tag-filtered) in the terminal with auto-refresh

Requirements:
- Python 3.7+
- `rich` (`pip install rich`)
- `adb` and `emulator` in PATH
- Android SDK at `ANDROID_SDK_ROOT` or `ANDROID_HOME`

The tool auto-detects connected devices, available AVDs, SDK system images (API 26–36), and `avdmanager`/`sdkmanager` paths.

Happy coding!

## Troubleshooting

### Build fails with "SDK location not found"

Make sure you have Android SDK properly installed and the `ANDROID_SDK_ROOT` or `ANDROID_HOME` environment variable set:

```bash
export ANDROID_SDK_ROOT=/path/to/android/sdk
# or
export ANDROID_HOME=/path/to/android/sdk
```

### Gradle sync issues in Android Studio

1. Go to **File → Invalidate Caches / Restart**
2. Select **Invalidate and Restart**
3. Wait for the project to re-index

### Out of memory errors during build

Increase Gradle heap size in `gradle.properties`:

```properties
org.gradle.jvmargs=-Xmx2560m -XX:+UseParallelGC --enable-native-access=ALL-UNNAMED
```

### Telluride native library build errors

`buildTellurideNative` needs the `telluride` submodule checked out, `cargo` and `cargo-ndk` on the PATH, and NDK 27.2.12479018. The unit tests do not need any of them.

# Running Tests

## Test variants

| Task | What it runs |
|---|---|
| `./gradlew testPlus1DebugUnitTest` | All JVM unit tests (pure JVM + Robolectric) |
| `./gradlew test` | Unit tests for all variants |
| `./gradlew connectedPlus1DebugAndroidTest` | Instrumentation tests on a connected device/emulator |

## Run all unit tests

```bash
./gradlew testPlus1DebugUnitTest
```

## Run only the fast pure-JVM tests (~1 second, no device needed)

These tests cover structural regressions from the deprecation migration sprint and require no Android SDK or Robolectric downloads:

```bash
./gradlew testPlus1DebugUnitTest \
  --tests "com.frostwire.android.gui.services.EngineIntentServiceMigrationTest" \
  --tests "com.frostwire.android.gui.DeprecationMigrationStructureTest" \
  --tests "com.frostwire.android.core.ConfigurationManagerGetStringTest"
```

## Run a single test class

```bash
./gradlew testPlus1DebugUnitTest --tests "com.frostwire.android.core.ConfigurationManagerGetStringTest"
```

## Run tests matching a package

```bash
./gradlew testPlus1DebugUnitTest --tests "com.frostwire.android.*"
./gradlew testPlus1DebugUnitTest --tests "com.andrew.apollo.*"
```

## Test results

After a run, results are available at:

- **HTML report**: `build/reports/tests/testPlus1DebugUnitTest/index.html`
- **XML results**: `build/test-results/testPlus1DebugUnitTest/`

## Notes on Robolectric tests

Tests annotated with `@RunWith(RobolectricTestRunner.class)` (e.g. `ShuffleHistoryTest`,
`MusicPlaybackServiceStateTest`, `MediaButtonIntentReceiverTest`) will download the Android SDK
JAR (~100 MB) on the first run. After that initial download the JAR is cached in `~/.m2` and
subsequent runs take only a few seconds.

---

# Code Organization

The Android app consists of multiple Gradle modules:

| Location        | Contains    |
| ------------- |:-------------:|
| **src/main/java/com/frostwire/android/** | Android FrostWire (core, gui, transfers, services) |
| **src/main/java/com/frostwire/android/gui/** | UI layer (activities, fragments, adapters, dialogs) |
| **src/main/java/com/andrew/apollo/** | Apollo music player integration |
| **src/main/java/com/limegroup/** | Legacy LimeWire code |
| **apollo/** | Apollo Android resources |
| **common/** | Cross-platform code shared with desktop (search, bittorrent, transfers) |
| **desktop/** | Desktop-specific code (MCP, platform integrations) |
| **res/** | Android resources (layouts, strings, drawables) |
| **build.gradle** | Project dependencies and build configuration | |

# Download

[Latest binaries](https://www.frostwire.com/android) | [Previous versions (SourceForge)](https://sourceforge.net/projects/frostwire/files/)

**Downloading FrostWire does not constitute permission or a license for obtaining or distributing unauthorized files. It is illegal for you to distribute copyrighted files without permission.**

If you want to know about legal content you can download and distribute legally please visit [FrostClick](http://frostclick.com), [VODO](http://vodo.net), ClearBits.net and [Creative Commons](http://creativecommons.org)

# License

See [COPYING](COPYING) for the license. Frostwire for Android is offered under the [GNU General Public License Version 3 (GPL 3.0)](https://www.gnu.org/licenses/gpl-3.0.txt).
