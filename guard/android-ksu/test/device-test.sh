#!/system/bin/sh
# 真机测试，需要 root：锁定 120 秒并尝试绕过，检查能否恢复。用法：device-test.sh <guard.sh 所在目录>
H=$1; D=/data/adb/kantodo
G="/system/bin/sh $H/guard.sh"
ms() { date +%s%3N; }
sat() { dumpsys color_display 2>/dev/null | sed -n '/^Global saturation/{n;p;}' | tr -d ' '; }
on() { settings get secure accessibility_display_daltonizer_enabled; }
mode() { settings get secure accessibility_display_daltonizer; }
show() { echo "$1: $(sat) on=$(on) mode=$(mode)"; }
wait_gray() { t=$(ms); while :; do case "$(sat)$(on)$(mode)" in *true10) break;; esac; [ $(($(ms)-t)) -gt 8000 ] && { echo "$1: 8 秒内没有恢复灰色"; return; }; done; echo "$1: $(($(ms)-t))ms 后恢复灰色"; }
show 锁定前
$G lock 120; sleep 3; show 锁定后; $G status
cmd color_display set-saturation 100; wait_gray '关闭 A 层'
settings put secure accessibility_display_daltonizer_enabled 0; wait_gray '关闭 B 层'
cmd color_display set-saturation 100; settings put secure accessibility_display_daltonizer_enabled 0; wait_gray '两层同时关闭'
$G lock 5; sleep 7; echo "尝试缩短到 5 秒: $($G status)"
P=$(cat $D/pid 2>/dev/null || pgrep -f "guard.sh daemon" | tail -1); echo "强杀 $P"; kill -9 $P; sleep 3
cmd color_display set-saturation 100; wait_gray '强杀后关闭 A 层'
i=0; while [ -f $D/state ] && [ $i -lt 140 ]; do sleep 1; i=$((i+1)); done; sleep 3
show 到点后; $G status
echo '--- 日志'; cat $D/guard.log
