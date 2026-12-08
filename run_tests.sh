#!/usr/bin/env bash
# تشغيل محلي دون إنترنت: JDK 21 + libsqlite3 + مكتبات Gradle المثبتة + Python/pytest.
# في CI تُشغَّل الاختبارات نفسها عبر Gradle مع sqlite-jdbc بدل libsqlite3 المباشر.
set -euo pipefail
cd "$(dirname "$0")"
L=${GRADLE_LIB:-/opt/gradle-8.14.3/lib}
j() { ls $L/$1-[0-9]*.jar | head -1; }
STD=$(j kotlin-stdlib); JUNIT=$(j junit); HAM=$(j hamcrest-core)
CP="$(j kotlin-compiler-embeddable):$STD:$(j kotlin-script-runtime):$(j kotlin-reflect):$(j kotlin-daemon-embeddable):$(j trove4j):$(j annotations):$(j kotlinx-coroutines-core-jvm)"
OUT=$(mktemp -d); trap 'rm -rf "$OUT"' EXIT
kc() { java -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 21 "$@"; }
kc -classpath "$STD" -d "$OUT/main" core/src/main/kotlin data/src/main/kotlin
javac -nowarn -encoding UTF-8 --release 21 --enable-preview -cp "$OUT/main:$STD" -d "$OUT/driver" data/src/testNative/java/makhzan/data/NativeSqlite.java
kc -classpath "$STD:$JUNIT:$OUT/main:$OUT/driver" -d "$OUT/test" core/src/test/kotlin data/src/test/kotlin data/src/testNative/kotlin
CLASSES=$(for c in Quantity Receipt Shortage Reports Merge Import Permissions Palette Home DeviceCode Entry Updates ReportDocs; do echo makhzan.core.${c}Test; done
          for c in Migration Xlsx ImportService Access ReceiptStore ShortageStore Auth ImportFlow Messages Phase2Store Phase3Store BackupCheck; do echo makhzan.data.${c}Test; done)
java --enable-preview --enable-native-access=ALL-UNNAMED -cp "$OUT/main:$OUT/driver:$OUT/test:data/src/main/sqldelight:data/src/test/resources:$STD:$JUNIT:$HAM" org.junit.runner.JUnitCore $CLASSES
python3 -m pytest -q -p no:cacheprovider tests
