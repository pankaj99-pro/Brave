#!/usr/bin/env bash
set -eu

SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
JDK_LINK="$HOME/.local/share/fullscreen-tube/jdk21"
CMDLINE_TOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux_latest.zip"

find_java_21() {
    if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
        resolved_java_home="$(readlink -f "$JAVA_HOME")"
        if "$resolved_java_home/bin/java" -version 2>&1 | grep -q 'version "21\.'; then
            printf '%s\n' "$resolved_java_home"
            return
        fi
    fi

    for candidate in \
        /usr/local/sdkman/candidates/java/21* \
        /usr/local/sdkman/candidates/java/current \
        /usr/lib/jvm/*21*; do
        [ -x "$candidate/bin/java" ] || continue
        resolved_java_home="$(readlink -f "$candidate")"
        if "$resolved_java_home/bin/java" -version 2>&1 | grep -q 'version "21\.'; then
            printf '%s\n' "$resolved_java_home"
            return
        fi
    done
}

JAVA_21_HOME="$(find_java_21 || true)"
if [ -z "$JAVA_21_HOME" ]; then
    echo "JDK 21 was not found. Rebuild the Codespace to apply the Java 21 devcontainer feature." >&2
    exit 1
fi

mkdir -p "$(dirname "$JDK_LINK")"
if [ -e "$JDK_LINK" ] && [ ! -L "$JDK_LINK" ]; then
    echo "Refusing to replace non-symlink JAVA_HOME path: $JDK_LINK" >&2
    exit 1
fi
ln -sfn "$JAVA_21_HOME" "$JDK_LINK"

export JAVA_HOME="$JDK_LINK"
export ANDROID_HOME="$SDK_ROOT"
export ANDROID_SDK_ROOT="$SDK_ROOT"
export PATH="$JAVA_HOME/bin:$SDK_ROOT/cmdline-tools/latest/bin:$SDK_ROOT/platform-tools:$PATH"

ANDROID_CLI_CONFIG="$HOME/.androidrc"
if ! grep -Fxq -- "--no-metrics" "$ANDROID_CLI_CONFIG" 2>/dev/null; then
    printf '%s\n' "--no-metrics" >> "$ANDROID_CLI_CONFIG"
fi

mkdir -p "$SDK_ROOT/cmdline-tools"
SDKMANAGER="$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
ANDROID_CLI="$SDK_ROOT/cmdline-tools/latest/bin/android"

if [ ! -x "$ANDROID_CLI" ]; then
    ARCHIVE="/tmp/android-commandlinetools-$$.zip"
    STAGING="$SDK_ROOT/cmdline-tools/.staging-$$"
    mkdir -p "$STAGING"

    curl --fail --location --silent --show-error "$CMDLINE_TOOLS_URL" --output "$ARCHIVE"
    unzip -q "$ARCHIVE" -d "$STAGING"
    if [ ! -x "$STAGING/cmdline-tools/bin/android" ] \
        || [ ! -x "$STAGING/cmdline-tools/bin/sdkmanager" ]; then
        echo "Downloaded Android command-line tools archive has an unexpected layout." >&2
        exit 1
    fi
    if [ -e "$SDK_ROOT/cmdline-tools/latest" ]; then
        echo "Command-line tools directory exists but sdkmanager is missing; refusing to overwrite it." >&2
        exit 1
    fi
    mv "$STAGING/cmdline-tools" "$SDK_ROOT/cmdline-tools/latest"
    rmdir "$STAGING"
    rm -f "$ARCHIVE"
    SDKMANAGER="$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
    ANDROID_CLI="$SDK_ROOT/cmdline-tools/latest/bin/android"
fi

if [ ! -s "$SDK_ROOT/licenses/android-sdk-license" ]; then
    yes | "$SDKMANAGER" --sdk_root="$SDK_ROOT" --licenses
fi

PACKAGES=()
[ -d "$SDK_ROOT/platform-tools" ] || PACKAGES+=("platform-tools")
[ -d "$SDK_ROOT/platforms/android-35" ] || PACKAGES+=("platforms;android-35")
[ -d "$SDK_ROOT/build-tools/35.0.0" ] || PACKAGES+=("build-tools;35.0.0")

if [ "${#PACKAGES[@]}" -gt 0 ]; then
    "$ANDROID_CLI" --no-metrics --sdk="$SDK_ROOT" sdk install --no-downgrade "${PACKAGES[@]}"
fi

ENV_DIRECTORY="$HOME/.config/fullscreen-tube"
ENV_FILE="$ENV_DIRECTORY/android-env.sh"
mkdir -p "$ENV_DIRECTORY"
cat > "$ENV_FILE" <<'ENVIRONMENT'
export JAVA_HOME="$HOME/.local/share/fullscreen-tube/jdk21"
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
case ":$PATH:" in
    *":$JAVA_HOME/bin:"*) ;;
    *) export PATH="$JAVA_HOME/bin:$PATH" ;;
esac
case ":$PATH:" in
    *":$ANDROID_HOME/cmdline-tools/latest/bin:"*) ;;
    *) export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$PATH" ;;
esac
case ":$PATH:" in
    *":$ANDROID_HOME/platform-tools:"*) ;;
    *) export PATH="$ANDROID_HOME/platform-tools:$PATH" ;;
esac
ENVIRONMENT

SOURCE_LINE='[ -r "$HOME/.config/fullscreen-tube/android-env.sh" ] && . "$HOME/.config/fullscreen-tube/android-env.sh"'
for SHELL_RC in "$HOME/.bashrc" "$HOME/.profile"; do
    if ! grep -Fqx -- "$SOURCE_LINE" "$SHELL_RC" 2>/dev/null; then
        printf '\n%s\n' "$SOURCE_LINE" >> "$SHELL_RC"
    fi
done

printf 'JAVA_HOME=%s\nANDROID_HOME=%s\nANDROID_SDK_ROOT=%s\n' \
    "$JAVA_HOME" "$ANDROID_HOME" "$ANDROID_SDK_ROOT"
printf 'Android SDK setup complete. Packages installed: %s\n' \
    "$(printf '%s ' "${PACKAGES[@]:-none}")"
