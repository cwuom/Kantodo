#!/system/bin/sh
# 开机后由 KernelSU 拉起。等颜色服务就绪再启动守护进程，退出就重启。
MODDIR=${0%/*}
(
  until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 1; done
  while :; do
    /system/bin/sh "$MODDIR/guard.sh" daemon
    sleep 1
  done
) >/dev/null 2>&1 &
