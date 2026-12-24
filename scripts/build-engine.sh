#!/usr/bin/env bash
# Builds engine/prebuilt/<abi>/libbegoo_engine.so: tinyasr (Rust) plus the JNI bridge (C).
#
#   scripts/build-engine.sh [abi ...]        default: arm64-v8a armeabi-v7a x86_64
#
# Needs: Rust with the Android targets, and the Android NDK (ANDROID_NDK_HOME, or the newest one
# under $ANDROID_HOME/ndk).
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
engine="$root/engine"
api=26

ndk="${ANDROID_NDK_HOME:-}"
if [[ -z "$ndk" ]]; then
  sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  [[ -n "$sdk" ]] || { echo "Set ANDROID_NDK_HOME or ANDROID_HOME." >&2; exit 1; }
  ndk="$(find "$sdk/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)"
fi
case "$(uname -s)" in
  Darwin) host=darwin-x86_64 ;;
  *) host=linux-x86_64 ;;
esac
bin="$ndk/toolchains/llvm/prebuilt/$host/bin"
[[ -d "$bin" ]] || { echo "No NDK toolchain at $bin" >&2; exit 1; }

build="$(sed -n 's/.*"build": *\([0-9]*\).*/\1/p' "$engine/UPSTREAM.json")"
target_dir="${CARGO_TARGET_DIR:-$engine/build/cargo}"

abis=("$@")
[[ ${#abis[@]} -gt 0 ]] || abis=(arm64-v8a armeabi-v7a x86_64)

for abi in "${abis[@]}"; do
  case "$abi" in
    arm64-v8a)   triple=aarch64-linux-android;   clang=aarch64-linux-android ;;
    armeabi-v7a) triple=armv7-linux-androideabi; clang=armv7a-linux-androideabi ;;
    x86_64)      triple=x86_64-linux-android;    clang=x86_64-linux-android ;;
    *) echo "Unknown ABI: $abi" >&2; exit 1 ;;
  esac
  cc="$bin/${clang}${api}-clang"
  echo "== $abi (engine build $build)"
  # tinyasr's 32-bit ARM kernels are NEON assembly; every ARMv7 phone with Android 8 has NEON.
  extra=""
  [[ "$abi" == armeabi-v7a ]] && extra="-C target-feature=+neon"

  # Paths of the build machine stay out of the binary.
  env "CARGO_TARGET_$(tr 'a-z-' 'A-Z_' <<<"$triple")_LINKER=$cc" \
      RUSTFLAGS="--remap-path-prefix=$engine=engine --remap-path-prefix=$HOME=home $extra" \
    cargo build --quiet --release --features c-api --lib \
      --manifest-path "$engine/tinyasr/Cargo.toml" --target "$triple" --target-dir "$target_dir"

  out="$engine/prebuilt/$abi"
  mkdir -p "$out"
  "$cc" -shared -fPIC -O2 -Wall -Wextra -Werror -fvisibility=hidden \
    -DBEGOO_ENGINE_BUILD="${build}LL" -I"$engine/tinyasr/include" \
    "$engine/bridge/begoo_bridge.c" "$target_dir/$triple/release/libtinyasr.a" \
    -o "$out/libbegoo_engine.so" \
    -Wl,-soname,libbegoo_engine.so -Wl,--gc-sections -Wl,--exclude-libs,ALL \
    -Wl,-z,max-page-size=16384 -Wl,-z,relro -Wl,-z,now -Wl,--no-undefined -llog -ldl -lm
  "$bin/llvm-strip" --strip-unneeded "$out/libbegoo_engine.so"
  ls -l "$out/libbegoo_engine.so" | awk '{print "   " $5 " bytes"}'
done
