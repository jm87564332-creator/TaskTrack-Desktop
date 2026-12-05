#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")/.."
sh scripts/build.sh
find src/test/java -name '*.java' > build/tests.txt
javac -encoding UTF-8 -source 8 -target 8 -cp build/classes -d build/test-classes @build/tests.txt
java -Djava.awt.headless=true -cp build/classes:build/test-classes tasktrack.CoreTests
if [ -n "${DISPLAY:-}" ]; then
  java -cp build/classes:build/test-classes tasktrack.UiSmokeTest
else
  echo 'UI smoke skipped: graphical display unavailable (use xvfb-run -a sh scripts/test.sh)'
fi
