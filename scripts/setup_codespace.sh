#!/usr/bin/env bash
set -euo pipefail

if [[ "${EUID}" -eq 0 ]]; then
  SUDO=()
else
  SUDO=(sudo -A)
fi

if ! command -v curl >/dev/null 2>&1 || ! command -v unzip >/dev/null 2>&1; then
  "${SUDO[@]}" apt-get update
  "${SUDO[@]}" apt-get install -y curl unzip
fi

java_major=0
if command -v java >/dev/null 2>&1; then
  java_major="$(java -version 2>&1 | sed -n 's/.*version "\(1\.\)\?\([0-9][0-9]*\).*/\2/p' | head -n1)"
  java_major="${java_major:-0}"
fi
if (( java_major < 17 || java_major > 24 )); then
  if [[ ! -x /usr/lib/jvm/java-17-openjdk-amd64/bin/java ]]; then
    "${SUDO[@]}" apt-get update
    "${SUDO[@]}" apt-get install -y openjdk-17-jdk
  fi
  export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
  export PATH="$JAVA_HOME/bin:$PATH"
fi

if ! command -v rustup >/dev/null 2>&1; then
  curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh -s -- -y
fi
export PATH="$HOME/.cargo/bin:$PATH"

if ! python3 -c 'from PIL import Image' >/dev/null 2>&1; then
  python3 -m pip install --user Pillow
fi

if [[ -z "${ANDROID_HOME:-}" ]]; then
  export ANDROID_HOME="$HOME/Android/Sdk"
fi
export ANDROID_SDK_ROOT="$ANDROID_HOME"
mkdir -p "$ANDROID_HOME/cmdline-tools"

sdkmanager="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$sdkmanager" ]]; then
  archive="$(mktemp)"
  unpack="$(mktemp -d)"
  curl -fsSL https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip -o "$archive"
  unzip -q "$archive" -d "$unpack"
  mkdir -p "$ANDROID_HOME/cmdline-tools/latest"
  cp -a "$unpack/cmdline-tools/." "$ANDROID_HOME/cmdline-tools/latest/"
  rm -rf "$archive" "$unpack"
fi

set +o pipefail
yes | "$sdkmanager" --licenses >/dev/null
license_status="${PIPESTATUS[1]}"
set -o pipefail
if (( license_status != 0 )); then
  exit "$license_status"
fi
"$sdkmanager" --install \
  "platform-tools" \
  "platforms;android-35" \
  "build-tools;35.0.0" \
  "ndk;27.2.12479018"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
workspace_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
local_properties="$workspace_root/local.properties"
if [[ ! -f "$local_properties" ]]; then
  : > "$local_properties"
fi
if ! grep -q '^sdk.dir=' "$local_properties"; then
  printf 'sdk.dir=%s\n' "$ANDROID_HOME" >> "$local_properties"
fi

keystore="$workspace_root/lumisera-release.jks"
store_password=""
if [[ -f "$local_properties" ]]; then
  store_password="$(sed -n 's/^lumisera.storePassword=//p' "$local_properties" | head -n1)"
fi
if [[ ! -f "$keystore" ]]; then
  if [[ -z "$store_password" ]]; then
    store_password="$(python3 -c 'import secrets; print(secrets.token_urlsafe(36))')"
  fi
  keytool -genkeypair \
    -keystore "$keystore" \
    -storepass "$store_password" \
    -keypass "$store_password" \
    -alias lumisera \
    -dname "CN=Lumisera Downloader" \
    -keyalg RSA \
    -keysize 3072 \
    -validity 10000 \
    -noprompt
  chmod 600 "$keystore"
fi
if ! grep -q '^lumisera.storeFile=' "$local_properties"; then
  {
    printf 'lumisera.storeFile=%s\n' "$keystore"
  } >> "$local_properties"
fi
if ! grep -q '^lumisera.storePassword=' "$local_properties"; then
  [[ -n "$store_password" ]] || {
    echo "The existing release keystore password is missing from local.properties." >&2
    exit 1
  }
  printf 'lumisera.storePassword=%s\n' "$store_password" >> "$local_properties"
fi
if ! grep -q '^lumisera.keyAlias=' "$local_properties"; then
  printf 'lumisera.keyAlias=lumisera\n' >> "$local_properties"
fi
if ! grep -q '^lumisera.keyPassword=' "$local_properties"; then
  [[ -n "$store_password" ]] || {
    echo "The existing release keystore password is missing from local.properties." >&2
    exit 1
  }
  printf 'lumisera.keyPassword=%s\n' "$store_password" >> "$local_properties"
fi
unset store_password

rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
if ! cargo ndk --version >/dev/null 2>&1; then
  cargo install cargo-ndk --locked
fi

env_file="$HOME/.bashrc"
if ! grep -q '^# Lumisera Android toolchain$' "$env_file" 2>/dev/null; then
  {
  printf '\n# Lumisera Android toolchain\n'
  printf '\nexport ANDROID_HOME="%s"\n' "$ANDROID_HOME"
  printf 'export ANDROID_SDK_ROOT="$ANDROID_HOME"\n'
  printf 'export ANDROID_NDK_HOME="%s"\n' "$ANDROID_NDK_HOME"
  printf 'export PATH="$HOME/.cargo/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"\n'
  } >> "$env_file"
fi
if [[ -x /usr/lib/jvm/java-17-openjdk-amd64/bin/java ]] &&
   ! grep -q '^export JAVA_HOME="/usr/lib/jvm/java-17-openjdk-amd64"$' "$env_file" 2>/dev/null; then
  {
    printf '\nexport JAVA_HOME="/usr/lib/jvm/java-17-openjdk-amd64"\n'
    printf 'export PATH="$JAVA_HOME/bin:$PATH"\n'
  } >> "$env_file"
fi

printf 'Android SDK: %s\nAndroid NDK: %s\nJava: %s\n' \
  "$ANDROID_HOME" "$ANDROID_NDK_HOME" "$(java -version 2>&1 | head -n1)"
printf 'Rust: %s\nCargo: %s\n' "$(rustc --version)" "$(cargo --version)"
