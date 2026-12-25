#!/bin/sh
set -eu
here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
tmp=$(mktemp -d);trap 'rm -rf "$tmp"' EXIT INT TERM
: "${BLOOD:=blood}"
if command -v javac >/dev/null 2>&1;then javac -d "$tmp" "$here/Histogram.java";
elif [ -n "${ECJ_JAR:-}" ];then java -jar "$ECJ_JAR" -17 -d "$tmp" "$here/Histogram.java";else exit 1;fi
mkdir "$tmp/blood";cp "$here"/blood/*.blood "$tmp/blood/"
(cd "$tmp/blood" && "$BLOOD" check && "$BLOOD" test --engine vm && "$BLOOD" build aggregate --release --opt 3 --emit cdylib --emit-header "$tmp/aggregate.h" -o "$tmp/libaggregate.so") >&2
cc -O3 -Wall -Wextra "$here/native-bench.c" -o "$tmp/native-bench" -ldl
for trial in 1 2 3;do
 for entry in "1000 10000" "100000 1000" "1000000 100";do
 set -- $entry
 if [ "$trial" = 2 ];then
  printf 'trial=%s engine=blood\n' "$trial";"$tmp/native-bench" "$tmp/libaggregate.so" "$1" "$2"
  printf 'trial=%s engine=java\n' "$trial";java -Xms128m -Xmx128m -cp "$tmp" Histogram "$1" "$2"
 else
  printf 'trial=%s engine=java\n' "$trial";java -Xms128m -Xmx128m -cp "$tmp" Histogram "$1" "$2"
  printf 'trial=%s engine=blood\n' "$trial";"$tmp/native-bench" "$tmp/libaggregate.so" "$1" "$2"
 fi
 done
done
