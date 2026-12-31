# Makefile for FrostWire (desktop, Android, and the tools around them). `make` lists the commands.
#
# A thin front over what already exists: Gradle for the two apps, tools/release_android.py for
# Android, and the frostwire-tools repo (the desktop installers for macOS, Windows and Linux, and
# their release) for the desktop. Telluride has its own Makefile in its own repo.
#
# The release targets show what they are about to do and ask once. YES=1 skips the question (and, for
# the desktop, the script's own publish and deploy questions): that is the unattended form.
.PHONY: help tasks default format check test run \
	desktop-format desktop-check desktop-test desktop-test-alone desktop-fuzz-replay desktop-jar desktop-run desktop-release desktop-release-status desktop-release-preflight \
	android-format android-check android-lint android-r8 android-test android-apk android-release android-release-status \
	tools-test java-audit telluride-gates telluride-release

default: help

# Where the other repos are checked out (next to this one).
TOOLS_DIR ?= $(abspath ../frostwire-tools)
TELLURIDE_DIR ?= $(abspath ../telluride)
DESKTOP_RELEASE_DIR := $(TOOLS_DIR)/installer_builders/macosx/frostwire-dmg-jre

ANDROID_VERSION := $(shell sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' android/AndroidManifest.xml | head -1)
ANDROID_BUILD := $(shell sed -n 's/.*android:versionCode="\([0-9]*\)".*/\1/p' android/AndroidManifest.xml | head -1)
DESKTOP_VERSION := $(shell sed -n 's/.*FROSTWIRE_VERSION = "\([^"]*\)".*/\1/p' desktop/src/main/java/com/limegroup/gnutella/util/FrostWireUtils.java | head -1)
DESKTOP_BUILD := $(shell sed -n 's/.*BUILD_NUMBER = \([0-9]*\);.*/\1/p' desktop/src/main/java/com/limegroup/gnutella/util/FrostWireUtils.java | head -1)

# $(call CONFIRM,what is about to happen): a release only goes on after "release" is typed (or YES=1).
define CONFIRM
	@if [ -n "$(YES)" ]; then exit 0; fi; \
	printf '\n$(1)\nType release to go on: '; read answer; \
	[ "$$answer" = release ] || { echo "Cancelled, nothing was done."; exit 1; }
endef

# ----------------------------------------------------------------------------------------------
# Everything
# ----------------------------------------------------------------------------------------------

format: desktop-format android-format ## Format the desktop and Android code (spotless)

check: desktop-check android-check ## What a commit must pass: formatting, compiling and Javadoc, desktop and Android

test: desktop-test android-test tools-test ## Run every test: desktop, Android and the Python tools

# ----------------------------------------------------------------------------------------------
# Desktop
# ----------------------------------------------------------------------------------------------

desktop-format: ## Format the desktop and common code
	cd desktop && ./gradlew spotlessApply

desktop-check: ## Desktop: spotlessCheck, main and test compile, missing Javadoc
	cd desktop && ./gradlew spotlessCheck compileJava compileTestJava
	tools/doc-coverage/run.sh common desktop

desktop-test: ## Desktop tests (live-site tests are skipped; add -Plive through GRADLE_ARGS to run them)
	cd desktop && ./gradlew test $(GRADLE_ARGS)

# --rerun: Gradle doesn't count the number of classes per process as a change.
desktop-test-alone: ## Desktop tests, each class in a process of its own: finds those that need another one first (slow)
	cd desktop && ./gradlew test --rerun -PtestAlone $(GRADLE_ARGS)

desktop-fuzz-replay: ## Replay the saved fuzz inputs of the common, desktop and Android parsers (no fuzzing)
	cd desktop && ./gradlew fuzzTest $(GRADLE_ARGS)

desktop-jar: ## Build the desktop jar
	cd desktop && ./gradlew jar

desktop-run: ## Run FrostWire Desktop from the sources
	cd desktop && ./gradlew run

desktop-release-preflight: ## Check this Mac and its credentials for a desktop release (builds nothing)
	cd $(DESKTOP_RELEASE_DIR) && ./release --preflight

desktop-release-status: ## Where the desktop release stands, phase by phase
	cd $(DESKTOP_RELEASE_DIR) && ./release --status

desktop-release: ## Release FrostWire Desktop: CI builds it, you sign it (this Mac and the DigiCert token), then publish, website and deploy. Lives in frostwire-tools and asks before publish and deploy
	$(call CONFIRM,Release FrostWire Desktop $(DESKTOP_VERSION) build $(DESKTOP_BUILD): build in CI and sign on this Mac - the DigiCert token must be plugged in - then it asks before publishing and deploying.)
	cd $(DESKTOP_RELEASE_DIR) && ./release $(if $(YES),,--ask)

# ----------------------------------------------------------------------------------------------
# Android
# ----------------------------------------------------------------------------------------------

android-format: ## Format the Android code
	cd android && ./gradlew spotlessApply

android-check: ## Android: spotlessCheck, main and test compile, missing Javadoc
	cd android && ./gradlew spotlessCheck compilePlus1DebugJavaWithJavac compilePlus1DebugUnitTestJavaWithJavac
	tools/doc-coverage/run.sh common android

android-lint: ## Android: what lint knows to crash on some phones (its list is in android/build.gradle)
	cd android && ./gradlew lintPlus1Debug -PlintCrashChecks
	python3 .github/scripts/check_android_lint.py android/build/reports/lint-results-plus1Debug.xml

# The upload is for real releases: a check sends nothing to Crashlytics.
android-r8: ## Android: shrink the release build with R8 and check that IceBridge can still start in it
	cd android && ./gradlew verifyReleaseNettyReflection -x uploadCrashlyticsMappingFilePlus1Release

android-test: ## Android unit tests (a few minutes)
	cd android && ./gradlew testPlus1DebugUnitTest

android-apk: ## Build a signed release APK on this machine (needs the keystore and Rust+NDK; the release builds it in CI instead)
	cd android && ./gradlew assembleRelease

android-release-status: ## Where the Android release stands, phase by phase
	tools/release_android.py status

android-release: ## Release FrostWire for Android: signed CI build, verify, tag, GitHub, website, OTA, blog. Shows the plan and asks once. FROM=phase restarts, APK=file uses your own APK, BLOG_URL=url records the blog post, SKIP_BLOG=1 does not stop for it
	tools/release_android.py
	$(call CONFIRM,Release FrostWire for Android $(ANDROID_VERSION) build $(ANDROID_BUILD): tag it - publish the GitHub release - update frostwire.com and the OTA page that every installed app reads.)
	tools/release_android.py --go $(if $(FROM),--from $(FROM)) $(if $(APK),--apk $(APK)) $(if $(BLOG_URL),--blog-url $(BLOG_URL)) $(if $(SKIP_BLOG),--skip-blog)

# ----------------------------------------------------------------------------------------------
# Tools and Telluride
# ----------------------------------------------------------------------------------------------

tools-test: ## Tests of the Android release, Telluride bump and CI check scripts (CI: tools tests)
	python3 -m unittest discover -s tools/tests -v

java-audit: ## Known vulnerabilities in the Java libraries of both apps, from osv.dev (CI: java audit, daily)
	cd desktop && ./gradlew shippedLibraries
	cd android && ./gradlew shippedLibraries
	python3 -I tools/java_audit.py desktop/build/shipped-libraries.txt android/build/shipped-libraries.txt

telluride-gates: ## Telluride's own gates: fmt, clippy, tests and coverage (in its repo)
	$(MAKE) -C $(TELLURIDE_DIR) gates

telluride-release: ## Release a Telluride build (its own one-step release in its repo; shows the plan, asks once)
	$(MAKE) -C $(TELLURIDE_DIR) release
	$(call CONFIRM,Release Telluride build $(shell sed -n 's/^version = "\([0-9]*\)\..*/\1/p' $(TELLURIDE_DIR)/Cargo.toml | head -1): tag - CI build - sign and notarize - publish - update frostwire.com.)
	$(MAKE) -C $(TELLURIDE_DIR) release GO=1

# ----------------------------------------------------------------------------------------------

help tasks: ## Show this help
	@echo "FrostWire make targets (desktop $(DESKTOP_VERSION) build $(DESKTOP_BUILD), Android $(ANDROID_VERSION) build $(ANDROID_BUILD)):"
	@grep -E '^[a-zA-Z0-9_-]+( [a-zA-Z0-9_-]+)*:.*##' $(MAKEFILE_LIST) | sed 's/:[^#]*##/:##/' | awk 'BEGIN {FS = ":## "}; {printf "\033[36m%-26s\033[0m %s\n", $$1, $$2}'
	@echo ""
	@echo "Unattended (no question asked: for a scheduled run):"
	@echo "  make android-release YES=1 SKIP_BLOG=1    the whole Android release; the blog post is posted afterwards"
	@echo "  make desktop-release YES=1                the whole desktop release (needs the DigiCert token plugged in)"
	@echo "After a failure, run the same command again: finished phases are remembered. To redo from one:"
	@echo "  make android-release FROM=build           (phases: preflight changelog build verify tag github website ota blog final)"
	@echo "Blog post published by hand:  make android-release BLOG_URL=https://blog.frostwire.com/..."
