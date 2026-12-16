#!/bin/sh
# 在没有 root 的模拟器上跑守护脚本，用来测应用和守护进程的配合。只对模拟器生效。
#   emulator.sh emulator-5560
# 守护进程用 shell 身份运行；调试版应用经模拟器内部的 127.0.0.1:7777 连过来，代替 su。
set -e
S=${1:?要写模拟器序列号}
case $S in emulator-*) ;; *) echo '只能用在模拟器上'; exit 2;; esac
A="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb -s $S"
R=/data/local/tmp/kantodo
$A shell "pkill -f '[g]uard.sh daemon'; pkill -f '[n]c -s 127.0.0.1'; rm -rf $R; mkdir -p $R/bin $R/d" || true
$A push "$(dirname "$0")/guard.sh" "$(dirname "$0")/texts.sh" $R/ >/dev/null
for b in kantodo-sense kantodo-wake; do
  [ -f "$(dirname "$0")/build/$b" ] && $A push "$(dirname "$0")/build/$b" $R/$b >/dev/null && $A shell "chmod 755 $R/$b"
done
# 已是 shell 身份，去掉 su
$A shell "printf '#!/system/bin/sh\nshift 2\nexec sh -c \"\$*\"\n' > $R/bin/su; chmod 755 $R/bin/su $R/guard.sh"
ENV="PATH=$R/bin:\$PATH KANTODO_DIR=$R/d KANTODO_LIVE=$R/d/live"
$A shell "export $ENV; nohup sh $R/guard.sh daemon >/dev/null 2>&1 & nohup nc -s 127.0.0.1 -p 7777 -L sh >/dev/null 2>&1 &"
sleep 2
$A shell "export $ENV; sh $R/guard.sh info; cat $R/d/guard.log"
