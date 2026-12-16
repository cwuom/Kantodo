#!/system/bin/sh
# Kantodo 睡眠守护：到睡觉时间变灰并定时锁屏，到起床时间恢复。需要 root
#   guard.sh daemon                   常驻，唯一有权改状态的进程
#   guard.sh lock <秒> [锁屏间隔秒]   请求锁定；已锁定时只会延长、只会更严
#   guard.sh hold <秒>                强制锁定：变灰，并让手机停在 Kantodo 的锁定界面
#     锁屏间隔：灰屏期间每亮屏这么久就强制锁屏一次，默认 60，也是最小值，0 为关闭
#   guard.sh sleep <睡觉> <起床> [锁屏间隔秒]   每晚自动执行，例如 sleep 23:00 07:00
#   guard.sh sleep off                停用。放宽和停用：这一晚还没开始就立即生效，开始以后要过完这一晚才生效
#   guard.sh sleep skip               强制关掉今晚的灰屏，明晚照常。七天里最多两晚
#   guard.sh sense on|off             记不记手机动没动、屏幕有没有人碰（睡眠检测用）
#   guard.sh wake [<epoch 秒>[n] ...]  应用交来的闹钟时刻，到点叫醒应用；带 n 的不把睡着的手机叫醒。不带参数是清空
#   guard.sh status                   给人看的状态
#   guard.sh info                     给应用读的状态
# lock、hold、sleep、wake 会叫醒守护进程并等它办完（通常一两百毫秒，最多 3 秒）再返回。
# 没有 unlock 命令。

D=${KANTODO_DIR:-/data/adb/kantodo}   # 环境变量用于模拟测试
UPTIME=${KANTODO_UPTIME:-/proc/uptime}
STATE=$D/state
REQ=$D/request
LOG=$D/guard.log
RULE=$D/sleep         # 睡眠时段
NEXT=$D/sleep.next    # 待生效的放宽修改
RREQ=$D/sleep.request
PASS=$D/sleep.pass    # 强制关闭过的夜晚，每行一个开始时刻
SKIP=$D/sleep.skip    # 本晚不执行，到此时刻为止
PASS_MAX=2            # 七天内强制关闭的上限
PASS_SPAN=604800
LIVE=${KANTODO_LIVE:-/dev/kantodo_guard}   # 实时状态，位于内存
PIDF=$LIVE.pid
ACK=$LIVE.ack         # 每处理完一个请求更新一次
POWER=$D/power.log    # 充电线插拔记录，供睡眠检测使用
PSY=${KANTODO_PSY:-/sys/class/power_supply}
SENSE=${KANTODO_SENSE:-${0%/*}/kantodo-sense}
SLOG=$D/sense.log
SON=$D/sense.on       # 存在时运行感知进程
WREQ=$D/wake.request
WAKE=$D/wake          # 待触发的时刻，每行：epoch 秒，加 w（唤醒设备）或 n（不唤醒）
WAKER=${KANTODO_WAKER:-${0%/*}/kantodo-wake}   # 设备挂起时 sleep 不计时，由它定时唤醒
KICK_WAIT=4           # 等待应用应答的秒数
N_LATER=300           # n 类遇到熄屏时推迟的秒数
VERSION=10
APP=moe.ouom.kantodo
LOCK_UI=$APP/.lock.LockActivity
WAKE_SVC=$APP/.notify.WakeService
WAKE_UI=$APP/.notify.WakeActivity
# 强制锁定期间允许停留的通话相关应用
HOLD_OK="com.android.phone com.android.server.telecom com.android.incallui com.android.emergency"
GRACE=120             # 首次设定后可随意修改的秒数
MAX=43200
MAX_HOLD=14400        # 单次强制锁定的上限
EVERY_DEF=60
EVERY_MIN=60
WARN=30               # 锁屏前的提醒秒数
REST=300              # 连续熄屏达到此时长后重新计时
# 前台为这些应用时不锁屏（导航）
ALLOW='com.autonavi.minimap com.google.android.apps.maps com.baidu.BaiduMap com.tencent.map'
K_ON=accessibility_display_daltonizer_enabled
K_MODE=accessibility_display_daltonizer

log() { echo "$(date '+%m-%d %H:%M:%S') $*" >>"$LOG"; }
# /proc/uptime 含休眠时间，且不受改系统时间影响
now() { read -r u _ <"$UPTIME"; echo "${u%.*}"; }
is_num() { case $1 in ''|*[!0-9]*|0?*) return 1;; esac; [ ${#1} -le 6 ]; }
is_epoch() { case $1 in ''|*[!0-9]*|0*) return 1;; esac; [ ${#1} -eq 10 ]; }
is_tz() { is_num "${1#-}" && [ "${1#-}" -le 50400 ]; }
hhmm() { printf '%02d:%02d' $(($1 / 60)) $(($1 % 60)); }
tz_now() {   # +0830 -> 30600
  z=$(date +%z); zh=${z#?}; zh=${zh%??}; zm=${z#???}; zh=${zh#0}; zm=${zm#0}
  zs=$(((${zh:-0} * 60 + ${zm:-0}) * 60))
  case $z in -*) echo $((0 - zs));; *) echo $zs;; esac
}
is_orig() { case $1 in null|-1) return 0;; esac; is_num "$1"; }

# root 无法发通知，降权到 shell
notify() {
  su 2000 -c "cmd notification post -S bigtext -t '$1' kantodo_guard '$2'" >/dev/null 2>&1 ||
    log "通知发送失败: $1"
}

saturation_off() { dumpsys color_display 2>/dev/null | sed -n '/^Global saturation/{n;p;}' | grep -q true; }
awake() { dumpsys power 2>/dev/null | grep -q '^ *mWakefulness=Awake'; }

# 前台界面，形如 包名/界面名
top_ui() { dumpsys activity activities 2>/dev/null | sed -n 's/.*[rR]esumedActivity[=:].* \([a-zA-Z0-9_.]*\/[^ }]*\).*/\1/p' | head -n 1; }
top_app() { top=$(top_ui); echo "${top%%/*}"; }

# 当前是否不宜锁屏，读不到状态时视为不宜
busy() {
  calls=$(dumpsys telephony.registry 2>/dev/null | grep 'mCallState=')
  case $calls in '') why=读不到通话状态; return 0;; *mCallState=[12]*) why=通话; return 0;; esac
  audio=$(dumpsys audio 2>/dev/null)
  case $audio in *'AudioModeInfo[mMode=0,'*) ;; *) why=响铃或语音通话; return 0;; esac
  echo "$audio" | grep AudioPlaybackConfiguration | grep -E 'USAGE_ALARM|USAGE_NOTIFICATION_RINGTONE' |
    grep -q 'state:started' && { why=闹钟; return 0; }
  top=$(top_app)
  case $top in '') why=读不到前台应用; return 0;; esac
  case " $ALLOW " in *" $top "*) why=导航; return 0;; esac
  return 1
}

device_locked() { dumpsys trust 2>/dev/null | grep '(current)' | grep -q 'deviceLocked=1'; }

# 熄屏不一定上锁，发出后需要核对
verify_lock() {
  if device_locked; then log '已确认锁屏'; verify=
  elif awake; then log '锁屏后很快又亮屏，无法核对'; verify=
  elif [ "$verify" -ge 8 ]; then log '警告：屏幕已关但没有上锁，请检查系统锁屏设置'; verify=
  else verify=$((verify + 1)); fi
}

# 强制锁定：离开锁定界面时拉回，通话、响铃、闹钟和系统锁屏除外
hold_tick() {
  [ "$hold" -gt 0 ] && awake && ! device_locked || return
  ui=$(top_ui)
  case $ui in ''|"$LOCK_UI"|"$APP/$APP.lock.LockActivity") return;; esac
  case " $HOLD_OK $dialer " in *" ${ui%%/*} "*) return;; esac
  busy && [ "$why" != 导航 ] && return
  am start -n "$LOCK_UI" -f 0x10020000 >/dev/null 2>&1 || { [ -n "$hold_bad" ] || log '打不开锁定界面，只保留灰屏'; hold_bad=1; return; }
  log "从 $ui 拉回锁定界面"
}

# 累计亮屏时间，达到间隔后锁屏。$1 为距上一轮的秒数
screen_tick() {
  [ -z "$verify" ] || verify_lock
  [ "$every" -gt 0 ] || return
  # 间隔突增说明刚从休眠恢复，不计入使用时间
  if [ "$1" -le 5 ] && awake; then used=$((used + $1)); off=0
  else off=$((off + $1)); [ "$off" -ge $REST ] && { used=0; warned=; }; return; fi
  if [ "$used" -ge "$every" ]; then
    if busy; then
      [ -n "$delayed" ] || log "该锁屏了，推迟：$why"
      delayed=1
    elif [ -n "$delayed" ]; then  # 重新给出提醒时间
      delayed= warned=; used=$((every - WARN))
    else
      input keyevent 223; log "强制锁屏（已亮屏 ${used}s）"
      used=0 warned= verify=0
    fi
  fi
  if [ -z "$warned" ] && [ -z "$delayed" ] && [ "$used" -ge $((every - WARN)) ]; then
    warned=1
    if [ "$kind" = sleep ]; then notify "${WARN} 秒后锁屏" '已经过了睡觉时间，放下手机睡吧。'
    else notify "${WARN} 秒后锁屏" '已经用了一段时间，放下手机歇一会儿。'; fi
  fi
}

put_back() { if [ "$2" = null ]; then settings delete secure "$1" >/dev/null; else settings put secure "$1" "$2"; fi; }

save() {
  [ -f "$LOG" ] && [ "$(wc -c <"$LOG")" -gt 65536 ] && : >"$LOG"
  printf '4 %s %s %s %s %s %s %s\n' "$remaining" "$orig_on" "$orig_mode" "$every" $((base + t + remaining)) "$kind" "$hold" >"$STATE.tmp" &&
    sync "$STATE.tmp" && mv "$STATE.tmp" "$STATE"
}

enforce() {
  changed=
  saturation_off || { cmd color_display set-saturation 0 >/dev/null; changed="$changed A"; }
  [ "$(settings get secure $K_MODE)" = 0 ] || { settings put secure $K_MODE 0; changed="$changed B-mode"; }
  [ "$(settings get secure $K_ON)" = 1 ] || { settings put secure $K_ON 1; changed="$changed B-on"; }
  # 部分设备不支持其中一层，相同内容只记一次
  [ -z "$changed" ] || [ "$changed" = "$last_changed" ] || log "应用灰度:${changed}（剩余 ${remaining}s）"
  last_changed=$changed
}

restore() {
  cmd color_display set-saturation 100 >/dev/null
  put_back $K_MODE "$1"; put_back $K_ON "$2"
  rm -f "$STATE"
}

load() {
  [ -f "$STATE" ] || return
  read -r ver remaining orig_on orig_mode every endat kind hold extra <"$STATE"
  if [ "$ver" = 4 ] && is_num "$hold" && is_num "$remaining" && is_num "$every" && is_epoch "$endat" && is_orig "$orig_on" && is_orig "$orig_mode" && [ -z "$extra" ]; then
    [ "$remaining" -gt $MAX ] && remaining=$MAX
    [ "$every" -gt 0 ] && [ "$every" -lt $EVERY_MIN ] && every=$EVERY_MIN
    # 关机时间也要计入
    if [ "$(settings get global auto_time)" = 1 ]; then
      left=$((endat - base - t)); [ "$left" -lt 0 ] && left=0
      [ "$left" -lt "$remaining" ] && { hold=$((hold - remaining + left)); remaining=$left; }
      [ "$hold" -lt 0 ] && hold=0
    fi
    locked=1; log "恢复锁定，剩余 ${remaining}s"
  else
    # 状态异常时宁可提前解锁
    log "状态文件无效，恢复彩色"; restore null null; remaining=0 every=0 hold=0
  fi
}

# 可信时间 = base + 开机秒数。忽略手动改时间，只接受自动校时
clock_sync() {
  o=$(($(date +%s) - t))
  if [ -z "$base" ]; then base=$o; return; fi
  d=$((o - base)); d=${d#-}
  if [ "$d" -le 5 ]; then base=$o jumped=
  elif [ "$(settings get global auto_time)" = 1 ]; then log "系统自动校时，变化 ${d}s"; base=$o jumped=
  elif [ -z "$jumped" ]; then jumped=1; log "系统时间被手动改了 ${d}s，睡眠时段不受影响"; fi
}

rule_ok() {
  is_num "$1" && is_num "$2" && is_num "$3" && [ "$1" -lt 1440 ] && [ "$2" -lt 1440 ] || return 1
  len=$((($2 - $1 + 1440) % 1440)); [ $len -ge 30 ] && [ $len -le 720 ]
}

load_rule() {
  r_on=
  [ -f "$RULE" ] || return
  read -r ver r_s r_e r_gap r_tz r_born extra <"$RULE"
  if [ "$ver" = 1 ] && rule_ok "$r_s" "$r_e" "$r_gap" && is_tz "$r_tz" && is_epoch "$r_born" && [ -z "$extra" ]; then
    r_on=1; log "睡眠时段 $(hhmm "$r_s") 到 $(hhmm "$r_e")"
  else log '睡眠设置损坏，已停用'; rm -f "$RULE" "$NEXT"; fi
}

store_rule() {   # <睡觉分钟> <起床分钟> <间隔>
  r_s=$1 r_e=$2 r_gap=$3 r_tz=$(tz_now)
  printf '1 %s %s %s %s %s\n' "$r_s" "$r_e" "$r_gap" "$r_tz" "$r_born" >"$RULE.tmp" &&
    sync "$RULE.tmp" && mv "$RULE.tmp" "$RULE" && r_on=1 pre= && rm -f "$NEXT" &&
    log "睡眠时段设为 $(hhmm "$r_s") 到 $(hhmm "$r_e")，锁屏间隔 ${r_gap}s"
}
drop_rule() { rm -f "$RULE" "$NEXT"; r_on=; log '睡眠时段已停用'; }

# left：离起床还有几秒，不在时段内为 0；until：离睡觉还有几秒，在时段内为 0
window() {
  span=$(((r_e - r_s + 1440) % 1440 * 60))
  into=$((((base + t + r_tz) % 86400 - r_s * 60 + 86400) % 86400))
  if [ $into -lt $span ]; then left=$((span - into)) until=0; else left=0 until=$((86400 - into)); fi
}

in_grace() { age=$((base + t - r_born)); [ $age -ge 0 ] && [ $age -lt $GRACE ]; }

# 放宽和停用是否立即生效：本晚开始之前可以
can_ease() {
  [ -n "$r_on" ] || return 1
  window
  [ $left -eq 0 ]
}

# 今晚是否已强制关闭，过期作废
skipping() {
  [ -n "$skip_until" ] || return 1
  [ $((base + t)) -lt "$skip_until" ] && return 0
  skip_until=; rm -f "$SKIP"; return 1
}

load_skip() {
  skip_until=
  [ -f "$SKIP" ] || return 0
  read -r sk extra <"$SKIP"
  # 一晚最长 12 小时，超出说明文件损坏，忽略
  if is_epoch "$sk" && [ -z "$extra" ] && [ $((sk - base - t)) -le 43200 ]; then skip_until=$sk; else rm -f "$SKIP"; fi
}

# 七天内强制关闭的次数（used_n）和今晚是否在内（tonight），依赖 left 和 into
passes() {
  used_n=0 tonight=
  [ -f "$PASS" ] || return 0
  while read -r p extra; do
    is_epoch "$p" && [ -z "$extra" ] || continue
    p_age=$((base + t - p))
    [ $p_age -lt $PASS_SPAN ] && [ $p_age -gt -$PASS_SPAN ] || continue
    used_n=$((used_n + 1))
    [ $left -gt 0 ] && [ $p_age -ge 0 ] && [ $p_age -lt $((into + 43200)) ] && tonight=1
  done <"$PASS"
  return 0
}

# 供应用读取：剩余次数 pass_left；night 0 未到点，1 灰屏中，2 已强制关闭
pass_info() {
  night=0
  if [ -n "$r_on" ]; then window; else left=0 into=0; fi
  passes
  pass_left=$((PASS_MAX - used_n)); [ $pass_left -lt 0 ] && pass_left=0
  [ $left -gt 0 ] || return 0
  if skipping; then night=2; else night=1; fi
}

# 强制关闭今晚的灰屏，次日照常。七天内最多 PASS_MAX 晚，同一晚只计一次。不影响强制锁定
skip_tonight() {
  [ -n "$r_on" ] || { log '没有设睡眠时段，没有灰屏可关'; return; }
  in_grace && return
  window
  [ $left -gt 0 ] || { log '还没到睡觉时间，没有灰屏可关'; return; }
  skipping && return
  passes
  if [ -z "$tonight" ]; then
    if [ $used_n -ge $PASS_MAX ]; then
      log "七天里已经强制关过 $used_n 晚，今晚关不掉"
      notify '今晚关不掉' "七天里最多强制关 $PASS_MAX 晚，已经用完了。"
      return
    fi
    [ -f "$PASS" ] || : >"$PASS"
    # 先落盘再关闭，写入失败则放弃；同时清理七天前的记录
    {
      while read -r p extra; do
        is_epoch "$p" && [ -z "$extra" ] && [ $((base + t - p)) -lt $PASS_SPAN ] && echo "$p"
      done <"$PASS"
      echo $((base + t - into))
    } >"$PASS.tmp" && sync "$PASS.tmp" && mv "$PASS.tmp" "$PASS" || { log '记不下这一次，不关'; return; }
    used_n=$((used_n + 1))
  fi
  skip_until=$((base + t + left))
  echo "$skip_until" >"$SKIP.tmp" && mv "$SKIP.tmp" "$SKIP"
  log "强制关掉今晚的灰屏，七天里第 $used_n 晚"
  if [ -n "$locked" ] && [ "$kind" = sleep ]; then
    if [ "$hold" -gt 0 ]; then remaining=$hold kind=manual; save; saved=$t
    else restore "$orig_mode" "$orig_on"; locked= remaining=0 kind=; fi
  fi
  notify '今晚不灰了' "明晚 $(hhmm "$r_s") 照常。七天里还能再关 $((PASS_MAX - used_n)) 晚。"
}

# 新时段完整盖住旧时段、锁屏间隔不变长，才算更严
stricter() {
  earlier=$(((r_s - $1 + 1440) % 1440)); old=$(((r_e - r_s + 1440) % 1440)); new=$((($2 - $1 + 1440) % 1440))
  [ $((earlier + old)) -le $new ] || return 1
  [ "$r_gap" -eq 0 ] || { [ "$3" -gt 0 ] && [ "$3" -le "$r_gap" ]; }
}

set_rule() {
  if [ "$1" = off ]; then
    [ -n "$r_on" ] || return
    in_grace && { drop_rule; return; }
    can_ease && { log '还没到睡觉时间，停用立即生效'; drop_rule; return; }
  else
    rule_ok "$1" "$2" "$3" || { log '忽略无效的睡眠时段'; return; }
    [ -n "$r_on" ] || r_born=$((base + t))
    if [ -z "$r_on" ] || in_grace || stricter "$1" "$2" "$3"; then store_rule "$1" "$2" "$3"; return; fi
    if can_ease; then log '还没到睡觉时间，放宽立即生效'; store_rule "$1" "$2" "$3"; return; fi
  fi
  window
  if [ $left -gt 0 ]; then due=$((base + t + left)); else due=$((base + t + until + span)); fi
  printf '1 %s %s %s %s\n' $due "$1" "${2:-0}" "${3:-0}" >"$NEXT.tmp" && mv "$NEXT.tmp" "$NEXT"
  log "放宽修改已记下（$1 $2 $3），过完这个睡眠时段才生效"
  notify '睡眠时段修改已记下' "这一晚仍按 $(hhmm "$r_s") 到 $(hhmm "$r_e") 执行，之后生效。"
}

apply_next() {
  [ -f "$NEXT" ] && [ -z "$locked" ] || return
  read -r ver due n_s n_e n_gap extra <"$NEXT"
  if [ "$ver" = 1 ] && is_epoch "$due" && [ -z "$extra" ]; then
    if [ $((base + t)) -lt "$due" ]; then
      can_ease || return  # 记录时不满足、现在满足（如刚更新模块）则立即生效
      log '还没到睡觉时间，记下的放宽现在生效'
    fi
    if [ "$n_s" = off ]; then drop_rule; return; fi
    rule_ok "$n_s" "$n_e" "$n_gap" && { store_rule "$n_s" "$n_e" "$n_gap"; return; }
  fi
  log '待生效的修改损坏，已忽略'; rm -f "$NEXT"
}

sched_tick() {
  clock_sync
  apply_next
  [ -n "$r_on" ] || return
  in_grace && return
  window
  if [ $left -gt 60 ]; then  # 最后一分钟不再开始
    skipping && return
    if [ -z "$locked" ] || [ $((remaining + 60)) -lt $left ]; then begin $left "$r_gap" sleep; fi
  elif [ $until -gt 1800 ]; then pre=
  elif [ $until -gt 0 ] && [ -z "$locked" ]; then
    stage=30; [ $until -le 600 ] && stage=  # 接近 5 分钟提醒，跳过
    [ $until -le 300 ] && stage=5
    if [ -n "$stage" ] && [ "$pre" != "$stage" ] && awake; then
      pre=$stage
      notify "$(((until + 59) / 60)) 分钟后该睡觉了" "把手头的事收个尾。$(hhmm "$r_s") 屏幕会变灰，$(hhmm "$r_e") 恢复。"
    fi
  fi
}

begin() {   # <秒> <锁屏间隔> <sleep|manual>
  want=$1 gap=$2 was=$kind
  [ "$gap" -gt 0 ] && [ "$gap" -lt $EVERY_MIN ] && gap=$EVERY_MIN
  [ "$want" -gt $MAX ] && want=$MAX
  [ "$4" = hold ] && [ "$want" -gt $MAX_HOLD ] && want=$MAX_HOLD
  fresh=
  if [ -z "$locked" ]; then
    orig_on=$(settings get secure $K_ON); orig_mode=$(settings get secure $K_MODE)
    is_orig "$orig_on" || orig_on=null
    is_orig "$orig_mode" || orig_mode=null
    remaining=0 hold=0 fresh=1 every=$gap used=0 off=0 warned= delayed= verify=
  fi
  [ "$want" -gt "$remaining" ] && remaining=$want kind=$3
  if [ "$4" = hold ]; then
    [ "$want" -gt "$hold" ] && hold=$want
    hold_bad= dialer=$(cmd role get-role-holders android.app.role.DIALER 2>/dev/null)
  fi
  # 锁定中只能改得更严
  [ "$gap" -gt 0 ] && { [ "$every" -eq 0 ] || [ "$gap" -lt "$every" ]; } && every=$gap
  if save; then   # 先落盘原始设置，再变灰
    locked=1 saved=$t
    log "锁定（${kind}），剩余 ${remaining}s，原设置 on=$orig_on mode=$orig_mode"
    enforce
    [ -n "$fresh" ] || [ "$was" != "$kind" ] || return
    awake || return  # 熄屏时静音
    [ "$hold" -eq 0 ] || return
    if [ "$kind" = sleep ]; then
      notify '该睡觉了' "屏幕已变灰，$(hhmm "$r_e") 恢复，期间无法关闭。继续用手机会反复锁屏。"
    else notify '屏幕已变灰' "该放下手机了。约 $(((remaining + 59) / 60)) 分钟后自动恢复，期间无法关闭。"; fi
  else log "状态写入失败，不锁定"; [ -n "$fresh" ] && remaining=0; fi
}

finish() {
  restore "$orig_mode" "$orig_on"; locked= remaining=0 hold=0
  log "到点恢复"
  if [ "$kind" = sleep ]; then
    # 时区变化从下一晚开始生效
    [ -n "$r_on" ] && [ "$r_tz" != "$(tz_now)" ] && [ ! -f "$NEXT" ] && store_rule "$r_s" "$r_e" "$r_gap"
    awake && notify '早上好' '屏幕已恢复彩色。'
  else awake && notify '屏幕已恢复彩色' '这一轮坚持下来了。'; fi
  kind=
}

# 任一外接电源在线即为充电。只读 sysfs，不启动进程
plugged() {
  for f in $supplies; do read -r v <"$f" 2>/dev/null && [ "$v" = 1 ] && return 0; done
  return 1
}

# 仅在变化时写入：epoch 秒 和 1（插上）或 0（拔掉）
power_tick() {
  [ -n "$supplies" ] || return 0
  if plugged; then pw=1; else pw=0; fi
  [ "$pw" = "$plug" ] && return 0
  if [ -n "$plug" ]; then
    echo "$((base + t)) $pw" >>"$POWER"
    plugs=$((plugs + 1))
    [ "$plugs" -ge 200 ] && { tail -n 300 "$POWER" >"$POWER.tmp" && mv "$POWER.tmp" "$POWER"; plugs=0; }
  fi
  plug=$pw
}

# 感知进程退出后重启，每分钟最多一次，连续失败五次后放弃
# 确认进程号仍属于 kantodo-sense 再发信号，进程号可能被复用
is_sense() {
  [ -n "$1" ] || return 1
  [ -d /proc/1 ] || { kill -0 "$1" 2>/dev/null; return; }  # 模拟测试环境没有 /proc
  case "$(readlink "/proc/$1/exe" 2>/dev/null)" in */kantodo-sense*) return 0 ;; esac
  return 1
}

sense_tick() {
  if [ ! -f "$SON" ] || [ ! -x "$SENSE" ]; then
    [ -n "$sense_pid" ] && { is_sense "$sense_pid" && kill "$sense_pid" 2>/dev/null; sense_pid=; sense_bad=0; log '感知进程已停'; }
    return 0
  fi
  if is_sense "$sense_pid"; then
    [ $((t - sense_at)) -ge 600 ] && sense_bad=0  # 运行满十分钟后清除失败计数
    return 0
  fi
  # 放弃后清除进程号
  [ "$sense_bad" -ge 5 ] && { sense_pid=; return 0; }
  if [ -n "$sense_pid" ]; then
    [ $((t - sense_at)) -lt 60 ] && return 0
    sense_bad=$((sense_bad + 1)); log "感知进程退出了，第 $sense_bad 次"
  fi
  "$SENSE" "$SLOG" >/dev/null 2>&1 &
  sense_pid=$!; sense_at=$t
  log "感知进程启动 pid=$sense_pid"
}

# 到点唤醒应用。部分系统（一加、OPPO）会冻结后台应用及其闹钟。
# 应用提交闹钟时刻，到点依次尝试三种唤醒方式，应用重新提交时刻表即为应答。

# 解析时刻表，忽略格式错误的行，最多 64 个
wake_read() {
  wakes=; wn=0
  [ -f "$1" ] || return 0
  while read -r we wf _; do
    is_epoch "$we" || continue
    case $wf in n) ;; *) wf=w;; esac
    wn=$((wn + 1)); [ $wn -le 64 ] || break
    wakes="$wakes $we$wf"
  done <"$1"
}

wake_save() {
  : >"$WAKE.tmp" || return 0
  for w in $wakes; do we=${w%?}; echo "$we ${w#"$we"}" >>"$WAKE.tmp"; done
  mv "$WAKE.tmp" "$WAKE"
}

# 进程号是否仍属于 kantodo-wake
is_waker() {
  [ -n "$1" ] || return 1
  [ -d /proc/1 ] || { kill -0 "$1" 2>/dev/null; return; }
  case "$(readlink "/proc/$1/exe" 2>/dev/null)" in */kantodo-wake*) return 0 ;; esac
  return 1
}

# 为最近的 w 时刻启动 kantodo-wake，到点唤醒设备并发送 USR1
# $1：时刻，为空则不启动
wake_arm() {   # $1：时刻，空的就是不用备
  if [ "$1" = "$armed" ]; then
    [ -z "$1" ] && return 0
    is_waker "$wait_pid" && return 0
    [ $((t - arm_at)) -lt 60 ] && return 0  # 启动失败后每分钟重试一次
  fi
  is_waker "$wait_pid" && kill "$wait_pid" 2>/dev/null
  wait_pid=; armed=$1; arm_at=$t
  [ -n "$1" ] && [ -x "$WAKER" ] || return 0
  "$WAKER" "$1" $$ >/dev/null 2>&1 &
  wait_pid=$!
}

# 唤醒应用。$1：w 任务提醒，n 周期检查；$2：日志内容
kick() {
  # 上一次仍在等待应答时不重复，w 优先于 n
  if [ "$kick_stage" -gt 0 ]; then [ "$1" = w ] && kick_mode=w; return 0; fi
  kick_mode=$1; kick_seq=$wseq; kick_at=$t; kick_stage=1
  if [ "$1" = w ]; then
    log "${2:-到点，叫醒应用}"
    # 持有 15 秒带超时的唤醒锁，供应用处理提醒
    [ -w /sys/power/wake_lock ] && echo 'kantodo_kick 15000000000' >/sys/power/wake_lock 2>/dev/null
  fi
  # 方式一：后台服务，不可见。应用长时间在后台时会被系统拒绝，直接换下一种
  case "$(am startservice --user 0 -n "$WAKE_SVC" 2>&1)" in *rror*|*xception*) kick_stage=2; kick_fg; log '系统不让起后台服务，改用前台服务叫' ;; esac
}

kick_fg() { am start-foreground-service --user 0 -n "$WAKE_SVC" --ez fg true >/dev/null 2>&1; kick_at=$t; }

kick_tick() {
  [ "$kick_stage" -gt 0 ] || return 0
  if [ "$wseq" != "$kick_seq" ]; then kick_stage=0; return 0; fi
  [ $((t - kick_at)) -ge $KICK_WAIT ] || return 0
  if [ "$kick_stage" = 1 ]; then
    kick_stage=2; kick_fg; log '应用没回音，换前台服务再叫'
  else
    kick_stage=0
    # 方式三：启动不可见的 Activity，会短暂打断前台应用，仅用于 w
    if [ "$kick_mode" = w ]; then am start --user 0 -n "$WAKE_UI" >/dev/null 2>&1; log '应用还是没回音，拉了一下界面'; fi
  fi
}

wake_tick() {
  wake_in=
  # 开机或守护进程重启后唤醒一次以重新登记闹钟，需等待首次解锁
  if [ -n "$boot_kick" ] && [ "$(getprop sys.user.0.ce_available 2>/dev/null)" = true ]; then boot_kick=; kick w '守护进程刚启动，叫应用把闹钟登记上'; fi
  if [ -n "$wakes" ]; then
    e=$(date +%s); keep=; nw=; na=; hit=
    for w in $wakes; do
      we=${w%?}; wf=${w#"$we"}
      if [ "$we" -le "$e" ]; then
        [ "$hit" = w ] || hit=$wf
      else
        keep="$keep $w"
        if [ -z "$na" ] || [ "$we" -lt "$na" ]; then na=$we; fi
        if [ "$wf" = w ] && { [ -z "$nw" ] || [ "$we" -lt "$nw" ]; }; then nw=$we; fi
      fi
    done
    if [ -n "$hit" ]; then
      # 熄屏时推迟周期检查
      if [ "$hit" = n ] && ! awake; then
        wl=$((e + N_LATER)); keep="$keep ${wl}n"; hit=
        if [ -z "$na" ] || [ "$wl" -lt "$na" ]; then na=$wl; fi
      fi
      wakes=$keep; wake_save
      [ -n "$hit" ] && kick "$hit"
    fi
    [ -n "$na" ] && wake_in=$((na - e))
    wake_arm "$nw"
  else
    wake_arm ''
  fi
  kick_tick
}

# 守护进程是否在运行。需确认进程身份，USR1 默认会终止进程
daemon_pid() {
  [ -f "$PIDF" ] || return 1
  read -r dp _ <"$PIDF"
  case $dp in ''|*[!0-9]*) return 1;; esac
  case "$(tr '\0' ' ' <"/proc/$dp/cmdline" 2>/dev/null)" in *guard.sh\ daemon*) return 0;; esac
  return 1
}

# 可中断的等待，收到 USR1 立即处理请求
nap() {
  if [ -n "$poked" ]; then poked=; return 0; fi
  sleep "$1" &
  nap_pid=$!
  wait "$nap_pid" 2>/dev/null
  if [ -n "$poked" ]; then poked=; kill "$nap_pid" 2>/dev/null; wait "$nap_pid" 2>/dev/null; fi
  return 0
}

daemon() {
  umask 077   # 状态文件只给 root 读写
  poked=; trap 'poked=1' USR1  # 先注册信号处理再写进程号
  rm -f "$LIVE" "$ACK" "$REQ.take" "$RREQ.take" "$WREQ.take"
  mkdir -p "$D"; chmod 700 "$D"
  echo $$ >"$PIDF"
  seq=0 acked=0
  locked= remaining=0 saved=0 every=0 used=0 off=0 warned= delayed= verify=
  base= jumped= kind= pre= sched=0 hold=0 hold_bad= dialer= plug= plugs=0
  sense_pid= sense_at=0 sense_bad=0
  wakes= wseq=0 wake_in= kick_stage=0 kick_at=0 kick_seq=0 kick_mode= wait_pid= armed= arm_at=0 boot_kick=1
  # 清理上一个守护进程遗留的感知进程
  pkill -x kantodo-sense 2>/dev/null
  pkill -x kantodo-wake 2>/dev/null
  [ -f "$SENSE" ] && chmod 755 "$SENSE" 2>/dev/null
  [ -f "$WAKER" ] && chmod 755 "$WAKER" 2>/dev/null
  wake_read "$WAKE"
  supplies=
  for f in "$PSY"/*/online; do case $f in *battery*|*'*'*) ;; *) supplies="$supplies $f";; esac; done
  t=$(now); last=$t
  clock_sync
  load
  load_rule
  load_skip
  pass_left=$PASS_MAX night=0
  rm -f "$D/sleep.eased"  # 清理旧版的标记文件
  [ "$hold" -gt 0 ] && dialer=$(cmd role get-role-holders android.app.role.DIALER 2>/dev/null)
  log "守护进程启动 pid=$$"
  while :; do
    t=$(now); delta=$((t - last)); last=$t
    [ -n "$locked" ] && remaining=$((remaining - delta))
    if [ "$hold" -gt 0 ]; then hold=$((hold - delta)); [ "$hold" -gt 0 ] || { hold=0; log '强制锁定结束'; }; fi
    # 先改名再读取，避免删掉期间新写入的请求
    if [ -f "$REQ" ] && mv "$REQ" "$REQ.take" 2>/dev/null; then
      want=; gap=; mode=; read -r want gap mode <"$REQ.take"; rm -f "$REQ.take"; seq=$((seq + 1))
      is_num "$gap" || gap=$EVERY_DEF
      if is_num "$want" && [ "$want" -gt 0 ]; then begin "$want" "$gap" manual "$mode"; else log "忽略无效请求"; fi
    fi
    if [ -f "$RREQ" ] && mv "$RREQ" "$RREQ.take" 2>/dev/null; then
      a=; b=; c=; read -r a b c <"$RREQ.take"; rm -f "$RREQ.take"; seq=$((seq + 1))
      is_num "$c" || c=$EVERY_DEF
      [ "$c" -gt 0 ] && [ "$c" -lt $EVERY_MIN ] && c=$EVERY_MIN
      if [ "$a" = skip ]; then skip_tonight; else set_rule "$a" "$b" "$c"; fi
      sched=0
    fi
    if [ -f "$WREQ" ] && mv "$WREQ" "$WREQ.take" 2>/dev/null; then
      wake_read "$WREQ.take"; rm -f "$WREQ.take"; wake_save
      seq=$((seq + 1)); wseq=$((wseq + 1))
    fi
    if [ -n "$locked" ] && [ "$remaining" -le 0 ]; then finish; fi
    if [ -z "$locked" ] || [ $((t - sched)) -ge 10 ]; then sched=$t; sched_tick; pass_info; fi
    if can_ease; then easy=1; else easy=0; fi
    # 写临时文件后改名，保证读取完整
    echo "${locked:-0} $remaining $hold $used $every ${kind:-none} $((base + t)) $easy $pass_left $night" >"$LIVE.tmp" && mv "$LIVE.tmp" "$LIVE"
    # 状态写完后再应答
    [ "$seq" = "$acked" ] || { echo "$$.$seq" >"$ACK.tmp" && mv "$ACK.tmp" "$ACK"; acked=$seq; }
    power_tick
    sense_tick
    wake_tick
    if [ -n "$locked" ]; then
      enforce
      hold_tick
      screen_tick "$delta"
      [ $((t - saved)) -ge 60 ] && { save; saved=$t; }
      nap 1
    else
      # 空闲时降低频率，临近唤醒时刻或等待应答时提高
      idle=5
      [ "$kick_stage" -gt 0 ] && idle=1
      [ -n "$wake_in" ] && [ "$wake_in" -lt "$idle" ] && idle=$wake_in
      [ "$idle" -ge 1 ] || idle=1
      nap "$idle"
    fi
  done
}

# 23:05 -> 1385
minutes() {
  case $1 in [0-9]:[0-5][0-9]|[01][0-9]:[0-5][0-9]|2[0-3]:[0-5][0-9]) ;; *) return 1;; esac
  mh=${1%:*}; mm=${1#*:}; case $mh in 0?) mh=${mh#0};; esac; echo $((mh * 60 + ${mm#0}))
}

status() {
  if [ -f "$STATE" ]; then read -r _ r _ <"$STATE"; echo "锁定中，剩余约 ${r}s"; else echo 未锁定; fi
  if [ -f "$RULE" ]; then read -r _ a b c _ <"$RULE"; echo "睡眠时段 $(hhmm "$a") 到 $(hhmm "$b")，每亮屏 ${c}s 锁屏"; else echo 没有设睡眠时段; fi
  [ -f "$SKIP" ] && echo '今晚的灰屏已强制关掉，明晚照常'
  [ -f "$NEXT" ] || return 0
  read -r _ _ a b _ <"$NEXT"
  if [ "$a" = off ]; then echo '待生效：停用'; else echo "待生效：$(hhmm "$a") 到 $(hhmm "$b")"; fi
}

# 提交请求：写入文件、通知守护进程并等待应答，最多 3 秒。无应答时请求保留到下一轮
# $1 请求文件，$2 内容
submit() {   # $1 请求文件，$2 内容
  a0=$(cat "$ACK" 2>/dev/null)
  echo "$2" >"$1.tmp" && mv "$1.tmp" "$1" || return 1
  n=0
  while [ $n -lt 60 ]; do
    if [ -f "$1" ]; then
      daemon_pid || return 0
      kill -USR1 "$dp" 2>/dev/null  # 未被取走则再通知一次
    fi
    a1=$(cat "$ACK" 2>/dev/null)
    [ -n "$a1" ] && [ "$a1" != "$a0" ] && return 0
    sleep 0.05; n=$((n + 1))
  done
  return 0
}

case $1 in
  daemon) daemon ;;
  lock) is_num "$2" || { echo '需要秒数'; exit 2; }; submit "$REQ" "$2 $3" ;;
  sleep)
    if [ "$2" = off ] || [ "$2" = skip ]; then line=$2
    else
      a=$(minutes "$2") && b=$(minutes "$3") || { echo '时间要写成 23:00 07:00'; exit 2; }
      rule_ok "$a" "$b" "${4:-$EVERY_DEF}" || { echo '时段要在 30 分钟到 12 小时之间'; exit 2; }
      line="$a $b ${4:-$EVERY_DEF}"
    fi
    submit "$RREQ" "$line"
    status ;;
  hold) is_num "$2" || { echo '需要秒数'; exit 2; }; submit "$REQ" "$2 $EVERY_DEF hold" ;;
  wake)
    shift; lines=; cnt=0
    for w in "$@"; do
      f=w; case $w in *n) f=n; w=${w%n} ;; esac
      is_epoch "$w" || { echo '时刻要写成 epoch 秒，例如 1797377400 或 1797377400n'; exit 2; }
      cnt=$((cnt + 1)); [ $cnt -le 64 ] || break
      lines="$lines$w $f
"
    done
    submit "$WREQ" "$lines" ;;
  info)
    echo "version $VERSION"
    # 优先使用记录的进程号，失败再遍历进程表
    if daemon_pid || pgrep -f 'guard.sh daemon' >/dev/null; then echo running; fi
    [ -f "$LIVE" ] && echo "live $(cat "$LIVE")"
    [ -f "$RULE" ] && echo "rule $(cat "$RULE")"
    [ -f "$NEXT" ] && echo "next $(cat "$NEXT")"
    # 感知进程的状态
    if [ -f "$SENSE" ]; then s1=1; else s1=0; fi
    if [ -f "$SON" ]; then s2=1; else s2=0; fi
    sp=; [ -f "$SLOG.pid" ] && read -r sp _ <"$SLOG.pid"
    if is_sense "$sp" || pgrep -x kantodo-sense >/dev/null; then s3=1; else s3=0; fi
    echo "sense $s1 $s2 $s3"
    # 待触发的数量和最近时刻
    [ -s "$WAKE" ] && echo "wake $(grep -c . "$WAKE") $(sort -n "$WAKE" | head -n 1)"
    exit 0 ;;
  sense)
    case $2 in
      on) mkdir -p "$D"; : >"$SON" ;;
      off) rm -f "$SON" ;;
      *) echo '用法: guard.sh sense on|off'; exit 2 ;;
    esac ;;
  status) status ;;
  *) echo '用法: guard.sh daemon|lock <秒> [锁屏间隔秒]|hold <秒>|sleep <睡觉> <起床>|sleep off|sleep skip|sense on|off|wake [<epoch 秒>[n] ...]|status|info'; exit 2 ;;
esac
