#!/system/bin/sh
# 真机测试，需要 root：灰屏 180 秒、亮屏 60 秒锁屏一次，记录状态变化。锁屏后自动亮屏两次。
# 用法：lock-test.sh <guard.sh 所在目录>
H=$1
D=/data/adb/kantodo
G="/system/bin/sh $H/guard.sh"
sat() { dumpsys color_display 2>/dev/null | sed -n '/^Global saturation/{n;p;}' | tr -d ' '; }
snap() {
  w=$(dumpsys power 2>/dev/null | sed -n 's/^ *mWakefulness=\([A-Za-z]*\).*/\1/p' | head -n 1)
  l=$(dumpsys trust 2>/dev/null | grep '(current)' | grep -o 'deviceLocked=[01]')
  echo "$w $l $(sat) on=$(settings get secure accessibility_display_daltonizer_enabled) mode=$(settings get secure accessibility_display_daltonizer)"
}
up() { read -r u _ </proc/uptime; echo "${u%.*}"; }

echo "测试前: $(snap)"
$G lock 180 60
t0=$(up); last=; woke=0; slept=0
while [ $(($(up) - t0)) -lt 230 ]; do
  s=$(snap); e=$(($(up) - t0))
  [ "$s" = "$last" ] || { echo "${e}s: $s"; last=$s; }
  case $s in
    Awake*) slept=0 ;;
    *) slept=$((slept + 1))
       if [ $slept -ge 5 ] && [ $woke -lt 2 ]; then
         woke=$((woke + 1)); slept=0; echo "${e}s: 测试脚本点亮屏幕（第 ${woke} 次）"; input keyevent 224
       fi ;;
  esac
  [ $e -gt 10 ] && [ ! -f $D/state ] && break
  sleep 1
done
sleep 2
echo "测试后: $(snap)"
$G status
echo '--- 日志'
cat $D/guard.log
