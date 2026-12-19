#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
./gradlew assembleDebug
STDLIB=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/2.2.21" -name '*.jar' | head -1)
COROUTINES=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.10.2" -name '*.jar' | head -1)
CLASSES=build/tmp/kotlin-classes/debug
OUT=$(mktemp -d)
trap 'rm -rf "$OUT"' EXIT
javac -cp "$CLASSES:$STDLIB:$COROUTINES" -d "$OUT" tools/CacheValidityChecks.java tools/SparsePlannerChecks.java tools/PlannerStress.java tools/DisruptionStress.java tools/FixtureChecks.java tools/SimulationChecks.java tools/BusGraphChecks.java
java -Xmx1g -cp "$OUT:$CLASSES:$STDLIB" CacheValidityChecks
java -Xmx1g -cp "$OUT:$CLASSES:$STDLIB" SparsePlannerChecks
java -Xmx1g -cp "$OUT:$CLASSES:$STDLIB" PlannerStress
java -Xmx1g -cp "$OUT:$CLASSES:$STDLIB" DisruptionStress
java -Xmx1g -cp "$OUT:$CLASSES:$STDLIB" FixtureChecks
java -cp "$OUT:$CLASSES:$STDLIB:$COROUTINES" SimulationChecks

java -Xmx1g -cp "$OUT:$CLASSES:$STDLIB:$COROUTINES" BusGraphChecks
