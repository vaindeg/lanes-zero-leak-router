#!/bin/bash
# Builds android/app/libs/libbox.aar (the sing-box engine for Android) from the same patched source the macOS engine
# ships with. Needs Go (any; it fetches go1.26.11), the Android NDK, JDK 17+, gomobile/gobind v0.1.12 in ~/go/bin.
set -euo pipefail
cd "$(dirname "$0")/.."
SRC_TGZ=$(ls build/engine-src/sing-box-*-lanes-src.tar.gz | head -1)
SB=build/sb/$(basename "$SRC_TGZ" -src.tar.gz)
[[ -d "$SB" ]] || { mkdir -p build/sb; tar -xzf "$SRC_TGZ" -C build/sb; }
SDK=${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}
export ANDROID_HOME=$SDK ANDROID_NDK_HOME=${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* | tail -1)}
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}
G=$(GOTOOLCHAIN=go1.26.11 go env GOROOT)
export PATH="$G/bin:$HOME/go/bin:$PATH" GOTOOLCHAIN=local GOFLAGS=-mod=mod
VER=$(basename "$SB" | sed 's/^sing-box-//')
cd "$SB"
# release/LDFLAGS carries -checklinkname=0: libbox links to os internals (pidfd workaround) and fails without it.
gomobile bind -o ../libbox.aar -target android/arm64,android/amd64 -androidapi 26 -javapkg=io.nekohasekai -libname=box \
  -trimpath -buildvcs=false -ldflags "-X 'github.com/sagernet/sing-box/constant.Version=$VER' $(cat release/LDFLAGS) -s -w -buildid=" \
  -tags "with_gvisor,with_quic,with_wireguard,with_utls,with_clash_api,badlinkname,tfogo_checklinkname0" ./experimental/libbox
cd - >/dev/null
mkdir -p android/app/libs && cp build/sb/libbox.aar android/app/libs/libbox.aar
echo "libbox: android/app/libs/libbox.aar"
