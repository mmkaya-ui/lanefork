#!/bin/bash
# Builds engine/firestack.aar: Firestack's public source, less what engine/firestack.patch takes out.
#
# usage: engine/build.sh [folder to build in]
# needs: git, make, zip, unzip, Go (fetches version 1.27.4 itself), ANDROID_HOME with NDK 30.0.16248370, about 5 GB of disk
set -eu
COMMIT=390ee9e6a7705dfd69f50c0a2cbf2717d6d85f3a # what Rethink v059 uses
HERE=$(cd "$(dirname "$0")" && pwd)
SRC=${1:-$(mktemp -d)}/firestack
export ANDROID_NDK_HOME=${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/30.0.16248370} GOTOOLCHAIN=go1.27.4

[ -d "$SRC" ] || git clone https://github.com/celzero/firestack "$SRC"
cd "$SRC"
git checkout -f "$COMMIT"
git clean -fdq intra
git apply --index "$HERE/firestack.patch"

export GOROOT=$(go env GOROOT) # the Makefile uses the go it finds, whatever its version
export PATH=$SRC/bin:$GOROOT/bin:$PATH
GOBIN=$SRC/bin go install golang.org/x/mobile/cmd/gobind golang.org/x/mobile/cmd/gomobile
AAR=$SRC/build/intra/tun2socks-debug.aar
rm -f "$AAR"
# only for 64-bit ARM phones
BUILD=$(sed -n 's/^ANDROID23_DEBUG=//p' Makefile | sed 's#-target=android #-target=android/arm64 #')
make COMMIT_ID=${COMMIT:0:10} DATESTR=20261206011209 "ANDROID23_DEBUG=$BUILD" "$AAR"

OUT=$(mktemp -d)
cd "$OUT"
unzip -q "$AAR"
"$ANDROID_NDK_HOME"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-objcopy --strip-debug --strip-unneeded jni/arm64-v8a/libgojni.so
rm -f "$HERE/firestack.aar"
zip -qrX "$HERE/firestack.aar" .
ls -l "$HERE/firestack.aar"
