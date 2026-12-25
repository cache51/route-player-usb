#!/bin/sh
set -eu
sdk="$1"
source="$2"
target="$3"
case "$(uname -s)" in
    Darwin) host=darwin-x86_64 ;;
    Linux) host=linux-x86_64 ;;
    *) echo "Build on macOS or x86-64 Linux." >&2; exit 1 ;;
esac
bin="$sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/$host/bin"
if [ ! -d "$bin" ]; then
    echo "Install Android NDK 28.2.13676358 under $sdk/ndk before building." >&2
    exit 1
fi
for pair in arm64-v8a:aarch64-linux-android armeabi-v7a:armv7a-linux-androideabi x86_64:x86_64-linux-android x86:i686-linux-android; do
    abi=${pair%:*}
    triple=${pair#*:}
    mkdir -p "$target/$abi"
    "$bin/${triple}26-clang++" -std=c++17 -fPIE -pie -fno-rtti -fno-exceptions \
        -O2 -Wall -Wextra -Werror -Wl,-z,max-page-size=16384 -static-libstdc++ \
        "$source" -laaudio -ldl -lz -o "$target/$abi/libwired.so"
done
