#!/bin/sh
# 在模拟器或手机的安卓运行时上跑 core 的测试，只用到 /data/local/tmp，不安装应用。
#   core/android-test.sh emulator-5560 [测试类…]
set -e
cd "$(dirname "$0")/.."
S=${1:?要写设备序列号}; shift
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
A="$SDK/platform-tools/adb -s $S"
./gradlew -q :core:testClasses --offline
jar() { find "${GRADLE_RO_DEP_CACHE:-${GRADLE_USER_HOME:-$HOME/.gradle}/caches}/modules-2" -name "$1" ! -name '*-sources.jar' | sort | tail -n 1; }
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
(cd core/build/classes/kotlin/main && zip -qr "$T/main.jar" .)
(cd core/build/classes/kotlin/test && zip -qr "$T/test.jar" .)
D8=$(ls -d "$SDK"/build-tools/*/d8 | sort -V | tail -n 1)
"$D8" --min-api 31 --output "$T" --lib "$(ls -d "$SDK"/platforms/android-*/android.jar | sort -V | tail -n 1)" "$T/main.jar" "$T/test.jar" \
  "$(jar 'kotlin-stdlib-2*.jar')" "$(jar 'kotlin-test-2*.jar')" "$(jar 'kotlin-test-junit5-2*.jar')" \
  "$(jar 'junit-jupiter-api-*.jar')" "$(jar 'junit-platform-commons-*.jar')" "$(jar 'opentest4j-*.jar')" "$(jar 'apiguardian-api-*.jar')" >"$T/d8.log" 2>&1 || { grep -v "^Info:" "$T/d8.log"; exit 1; }
(cd "$T" && zip -q dex.jar classes*.dex)
(cd androidApp/src/main && tar cf "$T/res.tar" res/values*/strings.xml)
R=/data/local/tmp/kantodo-core
$A shell "rm -rf $R; mkdir -p $R/core/build $R/androidApp/src/main"
$A push "$T/dex.jar" "$T/res.tar" $R/ >/dev/null
$A shell "cd $R/androidApp/src/main && tar xf $R/res.tar"
[ $# -gt 0 ] || set -- $(cd core/src/test/kotlin/moe/ouom/kantodo/core && grep -l '@Test' *.kt | grep -v OnAndroid | sed 's/\.kt$//')
$A shell "cd $R/core && CLASSPATH=$R/dex.jar app_process -Xmx512m / moe.ouom.kantodo.core.OnAndroid $*; e=\$?; rm -rf $R; exit \$e"
