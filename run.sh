#!/bin/sh
# Build (if needed) and run on Linux/macOS. Extra options are passed through.
set -e
cd "$(dirname "$0")"
if [ ! -f out/stopwatch/Main.class ]; then
  rm -rf out
  javac -encoding UTF-8 -Xlint:all -d out $(find src -name '*.java')
fi
exec java -cp out stopwatch.Main "$@"
