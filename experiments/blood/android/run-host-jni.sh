#!/bin/sh
set -eu
here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
: "${BLOOD:=blood}";: "${ANDROID_NDK_HOME:?Set official NDK path}"
tmp=$(mktemp -d);trap 'rm -rf "$tmp"' EXIT INT TERM
mkdir "$tmp/blood" "$tmp/headers" "$tmp/classes"
cp "$here"/../blood/*.blood "$tmp/blood/"
(cd "$tmp/blood" && "$BLOOD" build aggregate --release --opt 3 --emit cdylib --emit-header "$tmp/aggregate.h" -o "$tmp/libobservatory_blood.so")
cp "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/include/jni.h" "$tmp/headers/"
cc -fPIC -shared -O2 -Wall -Wextra -Werror "$here/jni.c" -I "$tmp" -I "$tmp/headers" -L "$tmp" -lobservatory_blood -Wl,--no-undefined -Wl,-rpath,'$ORIGIN' -o "$tmp/libobservatory_blood_jni.so"
if command -v javac >/dev/null 2>&1;then javac -d "$tmp/classes" "$here"/*.java
elif [ -n "${ECJ_JAR:-}" ];then java -jar "$ECJ_JAR" -1.8 -d "$tmp/classes" "$here"/*.java
else exit 1;fi
java -cp "$tmp/classes" dev.observatory.experiment.Smoke
java -Djava.library.path="$tmp" -cp "$tmp/classes" dev.observatory.experiment.Smoke --native
for trial in 1 2 3;do
 for size in "1000 1000" "100000 100" "1000000 10";do
 if [ "$trial" = 2 ];then ordering=--native-first;else ordering=;fi
 echo "trial=$trial"
 java -Xms128m -Xmx128m -Djava.library.path="$tmp" -cp "$tmp/classes" dev.observatory.experiment.DeviceBench $size $ordering
 done
done
