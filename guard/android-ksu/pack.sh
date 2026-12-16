#!/bin/sh
# 打出 KernelSU 模块：build/kantodo_guard-<版本>.zip
set -e
cd "$(dirname "$0")"
sh sense/build.sh >/dev/null
V=$(sed -n 's/^version=//p' module.prop)
T=$(mktemp -d)
cp guard.sh texts.sh service.sh module.prop build/kantodo-sense build/kantodo-wake "$T/"
rm -f "build/kantodo_guard-$V.zip"
(cd "$T" && zip -q -X "$OLDPWD/build/kantodo_guard-$V.zip" guard.sh texts.sh service.sh module.prop kantodo-sense kantodo-wake)
rm -rf "$T"
unzip -l "build/kantodo_guard-$V.zip"
