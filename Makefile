# Use the documented macOS tools when installed, honoring environment overrides.
ifneq ($(wildcard /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home/bin/java),)
export JAVA_HOME ?= /opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
endif
ifneq ($(wildcard $(HOME)/Library/Android/sdk/platform-tools/adb),)
export ANDROID_HOME ?= $(HOME)/Library/Android/sdk
endif
ADB ?= $(if $(ANDROID_HOME),$(ANDROID_HOME)/platform-tools/adb,adb)
BLENDER ?= $(firstword $(wildcard /Applications/Blender.app/Contents/MacOS/Blender) blender)

.PHONY: build test lint check clean install run emulator system system-run system-check scene-check help

build: ## Build the debug launcher APK (default)
	./gradlew assembleDebug

test: ## Run unit tests
	./gradlew test

lint: ## Lint the debug and system launchers
	./gradlew lintDebug lintPuppy

check: ## Run tests and lint, then build the debug APK
	./gradlew test lintDebug lintPuppy assembleDebug

clean: ## Remove Gradle build outputs
	./gradlew clean

install: build ## Install the debug APK on the selected device
	"$(ADB)" install -r app/build/outputs/apk/debug/app-debug.apk

run: install ## Install and open the launcher (set ANDROID_SERIAL to select a device)
	"$(ADB)" shell am start -n dev.puppyos.home/.HomeActivity

emulator: ## Start the existing standalone launcher emulator
	"./Open PuppyOS.command"

system: ## Rebuild the system image with the emulator closed
	./os/build.sh

system-run: ## Start the system preview, building the image if missing
	"./Open PuppyOS System.command"

system-check: ## Verify the running system preview
	./os/check.sh

scene-check: ## Verify the puppy poses and animation in Blender
	"$(BLENDER)" --background art/Puppy.blend --python-exit-code 1 \
		$(addprefix --python ,$(wildcard art/check_*.py))

help: ## List available targets
	@awk -F ':.*## ' '/^[a-z-]+:.*## / { printf "  %-16s %s\n", $$1, $$2 }' Makefile
