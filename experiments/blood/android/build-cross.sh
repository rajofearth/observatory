#!/bin/sh
set -eu
here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
: "${BLOOD:=blood}"
: "${ANDROID_NDK_HOME:?Set official NDK path}"
: "${OUT_DIR:?Set output directory outside repo}"
mkdir -p "$OUT_DIR";out=$(CDPATH= cd -- "$OUT_DIR" && pwd)
tmp=$(mktemp -d);trap 'rm -rf "$tmp"' EXIT INT TERM
toolchain="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
cc="$toolchain/bin/clang";export BLOOD_CC="$cc";export PATH="$toolchain/bin:$PATH"
mkdir "$tmp/blood";cp "$here"/../blood/*.blood "$tmp/blood/"
(cd "$tmp/blood" && "$BLOOD" build aggregate --release --opt 3 --emit cdylib --target aarch64-unknown-linux-android30 --emit-header "$out/aggregate.h" -o "$out/libobservatory_blood.so")
"$cc" --target=aarch64-linux-android30 -O2 -fPIC -Wall -Wextra -Werror -shared "$here/jni.c" -I "$out" -L "$out" -lobservatory_blood -Wl,--no-undefined -Wl,-soname,libobservatory_blood_jni.so -o "$out/libobservatory_blood_jni.so"
for file in "$out"/libobservatory_blood*.so;do
 "$toolchain/bin/llvm-readelf" --wide -h -d --dyn-syms "$file" |grep -E 'Class:|Machine:|Type:|NEEDED|SONAME|observatory_histogram|blood_thread_|blood_last_trap|Java_dev_observatory'
done
