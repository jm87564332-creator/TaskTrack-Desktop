#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")/.."
mkdir -p build/classes build/test-classes dist
find src/main/java -name '*.java' > build/sources.txt
javac -encoding UTF-8 -source 8 -target 8 -d build/classes @build/sources.txt
jar cfe dist/TaskTrack.jar tasktrack.TaskTrackApp -C build/classes .
