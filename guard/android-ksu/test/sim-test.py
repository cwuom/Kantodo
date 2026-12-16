#!/usr/bin/env python3
"""guard.sh 的模拟测试，系统命令和时钟均为替身。"""
import os, re, stat, subprocess, sys, tempfile
HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
# 不能用 macOS 的 ksh：它内置 sleep，会绕过假时钟
SHELLS = [s for s in ('/bin/dash', '/bin/bash') if os.path.exists(s)]

STUBS = {
 'dumpsys': '''case "$1" in
 power) [ "$(cat $SIM/awake)" = 1 ] && echo "  mWakefulness=Awake" || echo "  mWakefulness=Asleep";;
 telephony.registry) [ -s $SIM/call ] && echo "    mCallState=$(cat $SIM/call)";;
 audio) echo "  mAudioModeOwner: AudioModeInfo[mMode=$(cat $SIM/amode), mPid=0]"
   [ "$(cat $SIM/alarm)" = 1 ] && echo "  AudioPlaybackConfiguration piid:1 state:started attr:usage=USAGE_ALARM"
   echo "  AudioPlaybackConfiguration piid:2 state:started attr:usage=USAGE_MEDIA";;
 activity) T=$(cat $SIM/top); case $T in */*) ;; *) T=$T/.Main;; esac; echo "  topResumedActivity=ActivityRecord{1a u0 $T t1}";;
 trust) echo " User (id=0) (current): trustState=UNTRUSTED, deviceLocked=$(cat $SIM/locked), x=0";;
 color_display) echo "Global saturation:"; echo "    Activated: $(cat $SIM/sat)";;
esac''',
 'cmd': '''case "$*" in "color_display set-saturation 0") echo true >$SIM/sat;; "color_display set-saturation 100") echo false >$SIM/sat;; role*) echo com.android.contacts;; locale*) echo "Locales for moe.ouom.kantodo for user 0 are [$(cat $SIM/lang)]";; esac''',
 # 三种唤醒方式各记一次，$SIM/answer 指定应用响应哪几种
 'am': '''case "$*" in *WakeService*|*WakeActivity*)
 k=svc; case "$*" in *start-foreground-service*) k=fg;; *WakeActivity*) k=ui;; esac
 echo "$(cut -d. -f1 $SIM/uptime) KICK $k" >>$SIM/events
 [ "$k" = svc ] && [ "$(cat $SIM/bg 2>/dev/null)" = 1 ] && { echo "Error: app is in background uid null"; exit 0; }
 case " $(cat $SIM/answer 2>/dev/null) " in *" $k "*) cat $SIM/reply >$KANTODO_DIR/wake.request.tmp 2>/dev/null; mv $KANTODO_DIR/wake.request.tmp $KANTODO_DIR/wake.request;; esac
 exit 0;; esac
[ "$(cat $SIM/noapp)" = 1 ] && exit 1; echo moe.ouom.kantodo/.lock.LockActivity >$SIM/top; echo "$(cut -d. -f1 $SIM/uptime) PULL" >>$SIM/events''',
 'getprop': '''[ "$1" = sys.user.0.ce_available ] && cat $SIM/ce 2>/dev/null; exit 0''',
 'settings': '''f=$SIM/s_$3
case $1 in get) cat $f 2>/dev/null || echo null;; put) echo "$4" >$f;; delete) rm -f $f;; esac''',
 'input': '''[ "$*" = "keyevent 223" ] && { echo 0 >$SIM/awake; [ "$(cat $SIM/nolock)" = 1 ] || echo 1 >$SIM/locked; echo "$(cut -d. -f1 $SIM/uptime) SLEEP" >>$SIM/events; }''',
 'su': '''echo "$(cut -d. -f1 $SIM/uptime) NOTIFY $3" >>$SIM/events''',
 'sync': 'exit 0',
 'sleep': '''n=$1
while [ $n -gt 0 ]; do n=$((n-1))
read t _ <$SIM/uptime; t=$((${t%.*}+1)); echo "$t.00 0" >$SIM/uptime
[ -f $SIM/at_$t ] && . $SIM/at_$t
[ -f $SIM/rewake ] && [ "$(cat $SIM/awake)" = 0 ] && { w=$(cat $SIM/rewake); s=$(cat $SIM/slept 2>/dev/null || echo 0); s=$((s+1)); [ $s -ge $w ] && { echo 1 >$SIM/awake; s=0; }; echo $s >$SIM/slept; }
[ $t -ge $(cat $SIM/end) ] && kill -9 $PPID
done; exit 0''',
 # 假时钟：起始时刻 + 开机秒数 + 手动偏移
 'date': '''read u _ <$SIM/uptime; u=$((${u%.*}-1000))
case $1 in +%s) echo $(($(cat $SIM/epoch0)+u+$(cat $SIM/skew)));; +%z) cat $SIM/tz;; *) echo "T+$u";; esac''',
}

DAY0 = 20800 * 86400 - 8 * 3600   # 某天东八区零点
BORN = DAY0 - 5 * 86400  # 规则设定已久，不在可随意修改的两分钟内

def at_time(hms, day=0):
    h, m, s = (list(map(int, hms.split(':'))) + [0])[:3]
    return DAY0 + day * 86400 + h * 3600 + m * 60 + s

def rule(start, end, gap=60, born=BORN):
    f = lambda x: int(x[:2]) * 60 + int(x[3:])
    return f'1 {f(start)} {f(end)} {gap} 28800 {born}'

def jump(to, start, extra=''):
    """休眠到 to 这个时刻再亮屏（to、start 都是绝对秒）。"""
    return f'echo "{to - start + 1000}.00 0" >$SIM/uptime; echo 1 >$SIM/awake; {extra}'

def run(shell, lock, end, at=None, rewake=None, state=None, clock='14:00', sleep=None, nxt=None, auto=1, passes=None, skip=None, wake=None, **init):
    with tempfile.TemporaryDirectory() as d:
        b = d + '/bin'; g = d + '/g'; os.mkdir(b); os.mkdir(g)
        for n, body in STUBS.items():
            open(f'{b}/{n}', 'w').write('#!/bin/sh\n' + body + '\n'); os.chmod(f'{b}/{n}', 0o755)
        w = lambda n, v: open(f'{d}/{n}', 'w').write(str(v) + '\n')
        for k, v in dict(awake=1, call=0, amode=0, alarm=0, top='com.tencent.mm', sat='false', locked=0, nolock=0, skew=0, tz='+0800', noapp=0, lang='zh-CN', ce='', answer='', reply='', bg=0).items(): w(k, init.get(k, v))
        if init.get('call') == '': open(d + '/call', 'w').close()
        w('uptime', '1000.00 0'); w('end', 1000 + end)
        w('epoch0', clock if isinstance(clock, int) else at_time(clock)); w('s_auto_time', auto)
        for n, v in (('sleep', sleep), ('sleep.next', nxt), ('sleep.pass', passes), ('sleep.skip', skip), ('wake', wake)):
            if v is not None: open(f'{g}/{n}', 'w').write(v + '\n')
        if rewake: w('rewake', rewake)
        for t, s in (at or {}).items(): w(f'at_{1000+t}', s)
        if lock: open(g + '/request', 'w').write(lock + '\n')
        if state is not None: open(g + '/state', 'w').write(state + '\n')
        env = dict(os.environ, PATH=b + ':/usr/bin:/bin', SIM=d, KANTODO_DIR=g, KANTODO_UPTIME=d + '/uptime', KANTODO_LIVE=d + '/live')
        subprocess.run([shell, HERE + '/guard.sh', 'daemon'], env=env, timeout=1200, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
        ev = open(d + '/events').read().splitlines() if os.path.exists(d + '/events') else []
        rd = lambda n: open(f'{d}/{n}').read().strip()
        return dict(sleeps=[int(e.split()[0]) - 1000 for e in ev if e.endswith('SLEEP')],
                    warns=[int(e.split()[0]) - 1000 for e in ev if '秒后锁屏' in e],
                    notes=[(int(e.split()[0]) - 1000, e.split(" -t '")[1].split("'")[0]) for e in ev if 'NOTIFY' in e],
                    rule=open(g + '/sleep').read().strip() if os.path.exists(g + '/sleep') else None,
                    next=open(g + '/sleep.next').read().strip() if os.path.exists(g + '/sleep.next') else None,
                    passes=open(g + '/sleep.pass').read().split() if os.path.exists(g + '/sleep.pass') else [],
                    skip=open(g + '/sleep.skip').read().strip() if os.path.exists(g + '/sleep.skip') else None,
                    live=open(d + '/live').read().split() if os.path.exists(d + '/live') else [],
                    left=open(g + '/state').read().split()[1] if os.path.exists(g + '/state') else None,
                    pulls=[int(e.split()[0]) - 1000 for e in ev if e.endswith('PULL')],
                    kicks=[(int(e.split()[0]) - 1000, e.split()[2]) for e in ev if ' KICK ' in e],
                    wake=open(g + '/wake').read().split('\n')[:-1] if os.path.exists(g + '/wake') else None,
                    sat=rd('sat'), log=open(g + '/guard.log').read())

fails = 0
def check(name, ok, info):
    global fails
    fails += not ok
    print(('通过  ' if ok else '失败  ') + name + f'  {info}')

def suite(sh):
    print('---', sh)
    r = run(sh, '300 60', 320, rewake=5)
    s = r['sleeps']; gaps = [b - a for a, b in zip(s, s[1:])]
    check('一直用：每亮屏 60 秒锁屏一次', len(s) == 4 and all(60 <= x <= 68 for x in gaps), f'锁屏于 {s}')
    check('每次锁屏前约 30 秒有提醒', len(r['warns']) >= len(s) and all(28 <= b - a <= 32 for a, b in zip(r['warns'], s)), f"提醒于 {r['warns']}")
    check('到点后恢复彩色且不再锁屏', r['sat'] == 'false' and max(s) < 301, r['sat'])
    check('锁屏后核对到已上锁', r['log'].count('已确认锁屏') >= 3, r['log'].count('已确认锁屏'))
    r = run(sh, '300 60', 80, nolock=1)
    check('只关屏没上锁时会记录警告', '没有上锁' in r['log'], '')
    r = run(sh, '300 60', 200, at={40: 'echo 2 >$SIM/call', 120: 'echo 0 >$SIM/call'})
    check('通话中不锁屏，挂断后留 30 秒', r['sleeps'] and 148 <= r['sleeps'][0] <= 154, r['sleeps'])
    for name, kw in {'来电响铃': dict(amode=1), '微信语音通话': dict(amode=3), '闹钟响铃': dict(alarm=1),
                     '高德导航在前台': dict(top='com.autonavi.minimap'), '读不到通话状态': dict(call='')}.items():
        r = run(sh, '200 60', 150, **kw); check(name + '时不锁屏', not r['sleeps'], r['sleeps'])
    r = run(sh, '5000 60', 100, at={30: 'echo 0 >$SIM/awake', 35: 'echo "1000035.00 0" >/dev/null; echo "1070.00 0" >$SIM/uptime; echo 1 >$SIM/awake'})
    check('休眠醒来不会立刻锁屏', not [x for x in r['sleeps'] if x < 95], r['sleeps'])
    r = run(sh, '400 60', 80, at={50: 'echo 0 >$SIM/awake', 52: 'echo 1 >$SIM/awake'})
    check('手动息屏 2 秒骗不过计时', r['sleeps'] and r['sleeps'][0] <= 66, r['sleeps'])
    r = run(sh, '900 60', 400, at={50: 'echo 0 >$SIM/awake', 360: 'echo 1 >$SIM/awake'})
    check('真的休息 5 分钟后重新计时', not r['sleeps'], r['sleeps'])
    r = run(sh, '300', 80); check('不写间隔时默认 60 秒锁屏', r['sleeps'] == [60], r['sleeps'])
    r = run(sh, '300 0', 200); check('间隔为 0 时不锁屏', not r['sleeps'], r['sleeps'])
    r = run(sh, '300 1', 59); check('间隔过短按 60 秒算', not r['sleeps'], r['sleeps'])
    r = run(sh, '300 60', 80, at={10: 'echo "300 0" >$KANTODO_DIR/request'})
    check('锁定中不能关掉锁屏', len(r['sleeps']) == 1, r['sleeps'])
    r = run(sh, None, 100); check('没有锁定时什么都不做', not r['sleeps'] and r['sat'] == 'false', r['sleeps'])
    r = run(sh, None, 5, state='4 60 null null 60 5 sleep 0', sat='true')
    check('坏状态恢复彩色', r['sat'] == 'false', r['sat'])

def sleep_suite(sh):
    print('--- 睡眠时段', sh)
    R = rule('23:00', '07:00')
    gray = lambda r: r['sat'] == 'true'
    titles = lambda r: [x[1] for x in r['notes']]
    when = lambda r, s: next((x[0] for x in r['notes'] if s == x[1]), -1)
    ends = at_time('07:00', 1)

    r = run(sh, None, 40, clock='22:29:40', sleep=R)
    check('提前 30 分钟提醒一次', titles(r) == ['30 分钟后该睡觉了'] and not gray(r), r['notes'])
    r = run(sh, None, 410, clock='22:54:50', sleep=R)
    check('提前 5 分钟提醒，23:00 准时变灰', titles(r)[0] == '5 分钟后该睡觉了' and r['notes'][0][0] <= 20 and 310 <= when(r, '该睡觉了') <= 317 and gray(r), r['notes'][:4])
    check('过了睡觉时间每亮屏 1 分钟锁屏', len(r['sleeps']) == 1 and 365 <= r['sleeps'][0] <= 380, r['sleeps'])

    c = at_time('23:59')
    r = run(sh, None, ends - c + 100, clock=c, sleep=R, at={10: 'echo 0 >$SIM/awake', 12: jump(ends - 10, c)})
    check('跨午夜，07:00 恢复彩色且不再变灰', not gray(r) and r['log'].count('锁定（') == 1 and '早上好' in titles(r), r['notes'])

    c = at_time('22:20')
    r = run(sh, None, at_time('02:00', 1) - c + 20, clock=c, sleep=R, awake=0, at={30: jump(at_time('02:00', 1), c)})
    check('已睡着时不响通知；半夜拿起手机立刻变灰', gray(r) and [x[0] for x in r['notes']][0] >= at_time('02:00', 1) - c, r['notes'])
    check('半夜变灰时剩余时间正确', abs(int(r['left'] or 0) - 5 * 3600) < 20, r['left'])

    c = at_time('08:30', 1); st = f'4 27000 null null 60 {ends} sleep 0'
    r = run(sh, None, 10, clock=c, sleep=R, state=st, sat='true')
    check('关机睡一晚，早上开机是彩色', not gray(r), r['sat'])
    r = run(sh, None, 10, clock=c, sleep=R, state=st, sat='true', auto=0)
    check('关了自动校时再开机，不能提前解锁', gray(r), r['sat'])
    c = at_time('03:00', 1)
    r = run(sh, None, 10, clock=c, sleep=R, state=st, sat='true')
    check('半夜重启继续锁，仍在 07:00 结束', gray(r) and abs(int(r['left']) - 4 * 3600) < 20, r['left'])

    r = run(sh, None, 140, clock='22:58', sleep=R, auto=0, at={30: 'echo -21600 >$SIM/skew'})
    check('手动把时间调早 6 小时，照样 23:00 变灰', gray(r), '')
    r = run(sh, None, 140, clock='22:58', sleep=R, at={30: 'echo -21600 >$SIM/skew'})
    check('自动校时的变化会采用', not gray(r), '')
    r = run(sh, None, 140, clock='22:58', sleep=R, at={30: 'echo -0800 >$SIM/tz'})
    check('临睡前改时区，照样 23:00 变灰', gray(r), '')

    req = lambda s: f'echo "{s}" >$KANTODO_DIR/sleep.request'
    for name, q, want in (('改晚到 01:00', '60 420 60', '1 60 420'), ('停用', 'off', None), ('锁屏间隔改成 10 分钟', '1380 420 600', '1 1380 420 600')):
        c = at_time('22:58')
        r = run(sh, None, 140, clock=c, sleep=R, at={10: req(q)})
        check(f'还没到点{name}，立刻生效', (r['rule'] or 'None').startswith(str(want)) and gray(r) == (q == '1380 420 600'), r['rule'])
        c = at_time('23:30')
        r = run(sh, None, 60, clock=c, sleep=R, at={20: req(q)})
        check(f'夜里已经锁上再{name}，当晚不生效', gray(r) and r['rule'] == R and '过完这个睡眠时段才生效' in r['log'], r['rule'])
        c = at_time('06:59', 1)
        r = run(sh, None, 90, clock=c, sleep=R, at={5: req(q)})
        check(f'{name}，次日早上生效', (r['rule'] or 'None').startswith(str(want)) and not gray(r), r['rule'])
    r = run(sh, None, 30, clock='22:45', sleep=R, at={5: req('1360 420 60')})
    check('改早到 22:40 立即生效', gray(r), r['rule'])
    # 本晚开始前，放宽和停用立即生效
    r = run(sh, None, 40, clock='14:00', sleep=R, at={5: req('60 420 60')})
    check('白天改晚到 01:00，立即生效', (r['rule'] or '').startswith('1 60 420 60') and '放宽立即生效' in r['log'], r['rule'])
    r = run(sh, None, 80, clock='14:00', sleep=R, at={5: req('0 420 60'), 40: req('120 420 60')})
    check('白天连着放宽两次，都立即生效', (r['rule'] or '').startswith('1 120 420 60') and '过完这个睡眠时段才生效' not in r['log'], r['rule'])
    r = run(sh, None, 40, clock='20:30', sleep=R, at={5: req('60 420 60')})
    check('离睡觉不到 3 小时放宽，也立即生效', (r['rule'] or '').startswith('1 60 420 60'), r['rule'])
    r = run(sh, None, 40, clock='14:00', sleep=R, at={5: req('off')})
    check('白天停用，立即生效', r['rule'] is None and '停用立即生效' in r['log'], r['rule'])
    r = run(sh, None, 40, clock='14:00', sleep=R, nxt=f"1 {at_time('07:00', 1)} 60 420 60")
    check('之前记下的放宽，白天补上生效', (r['rule'] or '').startswith('1 60 420 60'), r['rule'])
    r = run(sh, None, 40, clock='22:00', sleep=R, nxt=f"1 {at_time('07:00', 1)} 60 420 60")
    check('之前记下的放宽，临睡前也补上生效', (r['rule'] or '').startswith('1 60 420 60'), r['rule'])
    r = run(sh, None, 60, clock='14:00', sleep=R, at={5: req('off'), 30: req('1380 420 60')})
    check('停用以后马上再启用', (r['rule'] or '').startswith('1 1380 420 60') and '锁定（' not in r['log'], r['rule'])
    r = run(sh, None, 40, clock='23:30', sleep=R, nxt=f"1 {at_time('07:00', 1)} off 0 0", at={15: req('1380 420 60')})
    check('夜里记下了停用，再打开就不停用了', r['rule'] is not None and r['next'] is None, (r['rule'], r['next']))
    # 强制关闭：七天内最多两晚
    c = at_time('23:30'); night = str(at_time('23:00')); ago = lambda d: str(at_time('23:00', -d))
    r = run(sh, None, 90, clock=c, sleep=R, at={20: req('skip')})
    check('夜里强制关掉灰屏，立刻恢复，之后不再变灰', not gray(r) and r['log'].count('锁定（') == 1 and r['passes'] == [night] and r['skip'] == str(ends) and '今晚不灰了' in titles(r), (r['passes'], r['skip'], titles(r)))
    check('关掉以后规则还在，报给应用：还剩 1 晚、今晚已关', r['rule'] == R and r['live'][-2:] == ['1', '2'], r['live'])
    r = run(sh, None, 40, clock=c, sleep=R)
    check('灰着的时候报给应用：还剩 2 晚、今晚灰着', gray(r) and r['live'][-2:] == ['2', '1'], r['live'])
    r = run(sh, None, 20, clock='14:00', sleep=R)
    check('白天报给应用：还剩 2 晚、没到点', r['live'][-2:] == ['2', '0'], r['live'])
    r = run(sh, None, 90, clock=c, sleep=R, passes=ago(1) + '\n' + ago(3), at={20: req('skip')})
    check('七天里已经关过两晚，第三晚关不掉', gray(r) and len(r['passes']) == 2 and night not in r['passes'] and '今晚关不掉' in titles(r) and r['live'][-2:] == ['0', '1'], (r['passes'], titles(r)))
    r = run(sh, None, 90, clock=c, sleep=R, passes=ago(8) + '\n' + ago(2), at={20: req('skip')})
    check('八天前那一晚不算，还能关；过期的记录清掉', not gray(r) and r['passes'] == [ago(2), night], r['passes'])
    r = run(sh, None, 90, clock=c, sleep=R, passes=ago(3) + '\n' + night, at={20: req('skip')})
    check('同一晚再关一次不多占一晚', not gray(r) and r['passes'] == [ago(3), night], r['passes'])
    r = run(sh, None, 120, clock=c, sleep=R, at={20: req('skip'), 50: req('skip'), 80: req('1380 420 60')})
    check('关掉以后重复点、重存时段，都不会又变灰，也只算一晚', not gray(r) and r['passes'] == [night], r['passes'])
    r = run(sh, None, 40, clock='14:00', sleep=R, at={5: req('skip')})
    check('白天点强制关闭没有效果，不占次数', r['passes'] == [] and r['skip'] is None and '还没到睡觉时间，没有灰屏可关' in r['log'], r['passes'])
    c2 = at_time('02:00', 1)
    r = run(sh, None, 30, clock=c2, sleep=R, passes=night, skip=str(ends))
    check('强制关掉后半夜重启，仍然不灰', not gray(r) and '锁定（' not in r['log'], r['skip'])
    c3 = at_time('22:59:30', 1)
    r = run(sh, None, 90, clock=c3, sleep=R, passes=night, skip=str(ends))
    check('第二晚照常变灰，昨晚的记号作废', gray(r) and r['skip'] is None and r['live'][-2:] == ['1', '1'], (r['skip'], r['live']))
    for bad in ('x', '99999', str(ends + 30 * 86400), f'{ends} 1'):
        r = run(sh, None, 30, clock=c, sleep=R, skip=bad)
        check(f'损坏的记号[{bad}]不能把灰屏关掉', gray(r) and r['skip'] is None, r['skip'])
    r = run(sh, None, 30, clock=c, sleep=R, passes='x\n\n123\n' + ago(1) + ' 9\n' + ago(2))
    check('损坏的次数记录只认得出的那几行', gray(r) and r['live'][-2:] == ['1', '1'], r['live'])
    r = run(sh, '600 0 hold', 100, clock=c, sleep=R, at={30: req('skip')})
    check('强制锁定中关灰屏：锁定照旧，到原定时间才放开', gray(r) and 480 <= int(r['left'] or 0) <= 600 and r['passes'] == [night], r['left'])
    r = run(sh, '600 0 hold', 640, clock=c, sleep=R, at={30: req('skip')})
    check('强制锁定结束后恢复彩色，今晚不再变灰', not gray(r) and r['log'].count('到点恢复') == 1, '')
    r = run(sh, None, 60, clock=at_time('06:59:30', 1), sleep=R, at={5: req('skip')})
    check('最后半分钟关掉也行，起床后不留痕迹', not gray(r), r['skip'])

    r = run(sh, None, 300, clock='14:00', at={5: req('780 1200 60'), 60: req('off')})
    check('首次设错时间，2 分钟内能撤回', not gray(r) and r['rule'] is None and '锁定（' not in r['log'], r['rule'])
    r = run(sh, None, 150, clock='14:00', at={5: req('780 1200 60')})
    check('首次设定且正在时段内，2 分钟后开始', gray(r), '')
    r = run(sh, None, 130, clock='22:59:30', sleep=R, at={2: 'echo 60 >$KANTODO_DIR/request'})
    check('手动锁定快结束时进入睡眠时段，接着锁', gray(r) and int(r['left']) > 28000, r['left'])
    for bad in ('1 1380 420', '1 08 420 60 28800 1700000000', '1 1380 1380 60 28800 1700000000', '1 0 1200 60 28800 1700000000', 'x', ''):
        r = run(sh, None, 15, clock='23:30', sleep=bad)
        check(f'损坏的设置[{bad}]不会锁屏', not gray(r) and '守护进程启动' in r['log'], '')

def hold_suite(sh):
    print('--- 强制锁定', sh)
    top = lambda p: f'echo {p} >$SIM/top'
    r = run(sh, '100 0 hold', 130, at={20: top('com.tencent.mm'), 40: top('com.android.launcher'), 115: top('com.tencent.mm')})
    check('开始就进锁定界面，切走 2 秒内拉回', len(r['pulls']) == 3 and r['pulls'][0] <= 2 and r['pulls'][1] <= 22 and r['pulls'][2] <= 42, r['pulls'])
    check('到时间后放开，不再拉回，恢复彩色', max(r['pulls']) < 100 and r['sat'] == 'false', r['pulls'])
    for name, kw, hook in (('拨号', {}, top('com.android.contacts')), ('通话中', {}, 'echo 2 >$SIM/call; ' + top('com.android.incallui')), ('闹钟响', {}, 'echo 1 >$SIM/alarm; ' + top('com.coloros.alarmclock')), ('语音来电', {}, 'echo 1 >$SIM/amode; ' + top('com.tencent.mm'))):
        r = run(sh, '100 0 hold', 60, at={20: hook}, **kw)
        check(name + '时不打断', len(r['pulls']) == 1, r['pulls'])
    r = run(sh, '100 0 hold', 60, at={20: top('com.autonavi.minimap')})
    check('地图不算例外，会拉回', len(r['pulls']) == 2, r['pulls'])
    r = run(sh, '100 0 hold', 60, at={20: 'echo 1 >$SIM/locked; ' + top('com.tencent.mm')})
    check('停在系统锁屏时不动作', len(r['pulls']) == 1, r['pulls'])
    r = run(sh, '100 0 hold', 60, top='moe.ouom.kantodo', at={20: top('moe.ouom.kantodo/.MainActivity')})
    check('停在 Kantodo 主界面也会切到锁定界面', len(r['pulls']) == 2 and r['pulls'][0] <= 2, r['pulls'])
    r = run(sh, '100 60 hold', 90, at={20: 'echo "5 0" >$KANTODO_DIR/request', 30: top('com.tencent.mm')})
    check('中途不能取消或缩短', len(r['pulls']) == 2 and r['sat'] == 'true', r['pulls'])
    r = run(sh, '100 0 hold', 60, noapp=1)
    check('应用打不开时不会卡死，只保留灰屏', r['sat'] == 'true' and r['log'].count('打不开锁定界面') == 1, '')
    r = run(sh, '43200 0 hold', 5); check('强制锁定最多 4 小时', 14380 < int(r['left'] or 0) <= 14400, r['left'])
    r = run(sh, '100 0', 60, at={20: top('com.tencent.mm')}); check('普通灰屏不会拉回', not r['pulls'], r['pulls'])
    c = at_time('22:59')
    r = run(sh, '100 0 hold', 160, clock=c, sleep=rule('23:00', '07:00', 0), at={80: top('com.tencent.mm'), 130: top('com.tencent.mm')})
    check('接上睡眠时段后只留灰屏，不会锁到早上', len(r['pulls']) == 2 and r['sat'] == 'true', r['pulls'])
    c = at_time('03:00', 1)
    r = run(sh, None, 30, clock=c, state=f'4 3600 null null 0 {c + 600} manual 1800')
    check('重启后按关机时间扣除，过期的强制锁定不再继续', not r['pulls'] and r['sat'] == 'true', r['left'])
    r = run(sh, None, 30, clock=c, state=f'4 3600 null null 0 {c + 3600} manual 1800')
    check('重启后没到时间就继续', len(r['pulls']) == 1, r['pulls'])

def wake_suite(sh):
    print('--- 到点叫醒应用', sh)
    c = at_time('14:00')
    kinds = lambda r: [k for _, k in r['kicks']]
    r = run(sh, None, 60, wake=f'{c + 33} w', answer='svc')
    check('到点叫一次，应用应了就不再叫', r['kicks'] == [(33, 'svc')] or r['kicks'] == [(34, 'svc')], r['kicks'])
    check('叫过的时刻从表里拿掉', r['wake'] == [], r['wake'])
    r = run(sh, None, 60, wake=f'{c + 20} w')
    t = [x for x, _ in r['kicks']]
    check('没回音：后台服务、前台服务、界面依次试', kinds(r) == ['svc', 'fg', 'ui'] and 3 <= t[1] - t[0] <= 6 and 3 <= t[2] - t[1] <= 6, r['kicks'])
    check('三种都试过就停，不会一直叫', len(r['kicks']) == 3 and '拉了一下界面' in r['log'], len(r['kicks']))
    r = run(sh, None, 60, wake=f'{c + 20} n')
    check('不要紧的（查娱乐占比）不拉界面', kinds(r) == ['svc', 'fg'], r['kicks'])
    r = run(sh, None, 200, wake=f'{c + 20} n', awake=0)
    check('屏幕黑着：不为查娱乐占比叫应用', not r['kicks'], r['kicks'])
    r = run(sh, None, 700, wake=f'{c + 20} n', awake=0, at={100: 'echo 1 >$SIM/awake'}, answer='svc')
    check('屏幕亮了以后几分钟内补上，只叫一次', len(r['kicks']) == 1 and 300 <= r['kicks'][0][0] <= 345, r['kicks'])
    r = run(sh, None, 60, wake=f'{c + 20} w', awake=0, answer='svc')
    check('屏幕黑着，到点的提醒照叫', kinds(r) == ['svc'], r['kicks'])
    r = run(sh, None, 60, wake=f'{c + 20} w', answer='fg')
    check('后台服务叫不动，前台服务叫动了就停', kinds(r) == ['svc', 'fg'], r['kicks'])
    r = run(sh, None, 60, wake=f'{c + 20} w', bg=1, answer='fg')
    check('系统不让起后台服务：马上换前台服务', kinds(r) == ['svc', 'fg'] and r['kicks'][0][0] == r['kicks'][1][0], r['kicks'])
    r = run(sh, None, 90, wake=f'{c + 20} w\n{c + 50} w\n{c + 5000} n', answer='svc', reply=f'{c + 50} w\n{c + 5000} n')
    check('一个一个到点叫，没到的留着', kinds(r) == ['svc', 'svc'] and r['kicks'][0][0] in (20, 21) and r['kicks'][1][0] in (50, 51) and r['wake'] == [f'{c + 5000} n'], (r['kicks'], r['wake']))
    r = run(sh, None, 30, wake=f'{c - 900} w\n{c - 30} n\n{c + 5000} w', answer='svc', reply=f'{c + 5000} w')
    check('守护进程停过：过了点的只补叫一次', kinds(r) == ['svc'] and r['kicks'][0][0] <= 1 and r['wake'] == [f'{c + 5000} w'], (r['kicks'], r['wake']))
    r = run(sh, None, 40, at={5: f'printf "%s\\n" "{c + 15} w" "{c + 9000} n" >$KANTODO_DIR/wake.request'}, answer='svc', reply=f'{c + 9000} n')
    check('应用新交来的时刻表马上生效', r['kicks'] and r['kicks'][0] in ((15, 'svc'), (16, 'svc')) and len(r['kicks']) == 1, r['kicks'])
    r = run(sh, None, 20, wake=f'{c + 9000} w', at={5: ': >$KANTODO_DIR/wake.request'})
    check('交来空表就是清空', r['wake'] == [] and not r['kicks'], r['wake'])
    r = run(sh, None, 20, wake=f'abc w\n{c + 9000}\n12 w\n{c + 9100} n extra\n')
    check('格式不对的时刻不认，没写要不要叫醒的按要叫醒算', not r['kicks'] and 'abc' not in r['log'], r['kicks'])
    r = run(sh, None, 30, ce='true', answer='svc')
    check('守护进程启动、手机解了锁：叫应用把闹钟登记上', r['kicks'] == [(0, 'svc')] and '叫应用把闹钟登记上' in r['log'], r['kicks'])
    r = run(sh, None, 30)
    check('手机还没解锁时不叫', not r['kicks'], r['kicks'])
    r = run(sh, None, 40, at={12: 'echo true >$SIM/ce'}, answer='svc')
    check('解锁以后才叫，只叫一次', len(r['kicks']) == 1 and 12 <= r['kicks'][0][0] <= 18, r['kicks'])
    r = run(sh, '300 60', 320, rewake=5, wake=f'{c + 100} w\n{c + 200} n', answer='svc', reply=f'{c + 200} n')
    s = r['sleeps']; gaps = [b - a for a, b in zip(s, s[1:])]
    check('锁定中照样到点叫，锁屏的节奏不受影响', kinds(r) == ['svc', 'svc'] and len(s) == 4 and all(60 <= x <= 68 for x in gaps), (r['kicks'], s))
    r = run(sh, '100 0 hold', 60, wake=f'{c + 20} w', at={30: 'echo com.tencent.mm >$SIM/top'})
    check('强制锁定时叫应用不会放人出去', kinds(r) == ['svc', 'fg', 'ui'] and len(r['pulls']) == 2 and r['sat'] == 'true', (r['kicks'], r['pulls']))
    # 只接受格式正确的输入
    with tempfile.TemporaryDirectory() as d:
        env = dict(os.environ, KANTODO_DIR=d, KANTODO_LIVE=d + '/live')
        cli = lambda *a: subprocess.run([sh, HERE + '/guard.sh', 'wake', *a], env=env, capture_output=True, text=True, timeout=20)
        ok = cli(str(c + 60), f'{c + 90}n')
        check('wake 命令把时刻写成请求', ok.returncode == 0 and open(d + '/wake.request').read().split('\n')[:2] == [f'{c + 60} w', f'{c + 90} n'], ok.stdout)
        bad = cli('12345')
        check('wake 命令不收乱写的时刻', bad.returncode == 2, bad.returncode)

def text_suite(sh):
    print('--- 通知文字', sh)
    keys = {'warn': '30', 'late': '30', 'used_up': '2', 'skipped': '23:00 1', 'eased': '23:00 07:00', 'soon': '5 23:00 07:00', 'bed': '07:00', 'gray': '12', 'morning': '', 'back': ''}
    seen = {}
    for tag in ('en-US', 'zh-CN', 'zh-Hans-CN', 'zh-TW', 'zh-Hant-HK', 'ja', 'ko-KR', 'es-ES', 'fr-FR,en-US', 'de-DE', 'pt-BR', 'ru-RU', 'it-IT', ''):
        script = f'APP=x; cmd() {{ echo "Locales for x are [{tag}]"; }}; getprop() {{ echo fr-FR; }}; . {HERE}/texts.sh; ' + '; '.join(f'say {k} {a}; printf "%s\\t%s\\n" "$T" "$B"' for k, a in keys.items())
        out = [x.split('\t') for x in subprocess.run([sh, '-c', script], capture_output=True, text=True).stdout.splitlines()]
        full = len(out) == len(keys) and all(len(x) == 2 and x[0] and x[1] and x[0] != 'Kantodo' for x in out)
        plain = not [x for row in out for x in row if set(x) & set('\'"$`\\')]
        args = all(v in ' '.join(row) for row, a in zip(out, keys.values()) for v in a.split())
        seen[tag] = out and out[6][0]
        check(f'{tag or "跟随系统"}：每条都有文字，数字都填上了', full and plain and args, out)
    check('各语言互不相同，繁简分开，没翻译的用英文，没单独选就跟随系统', len({seen[x] for x in ('en-US', 'zh-CN', 'zh-TW', 'ja', 'ko-KR', 'es-ES', 'de-DE', 'ru-RU', 'fr-FR,en-US')}) == 9 and seen['zh-Hant-HK'] == seen['zh-TW'] and seen['zh-Hans-CN'] == seen['zh-CN'] and seen['it-IT'] == seen['en-US'] and seen[''] == seen['fr-FR,en-US'], seen)
    r = run(sh, '200 60', 40, lang='ja'); check('日语界面收到日语通知', any('グレー' in x[1] for x in r['notes']), r['notes'])

if len(sys.argv) > 1:
    {'sleep': sleep_suite, 'hold': hold_suite, 'wake': wake_suite, 'text': text_suite}.get((sys.argv + [''])[2], suite)(sys.argv[1]); sys.exit(1 if fails else 0)
ps = [subprocess.Popen([sys.executable, __file__, s, *x], stdout=subprocess.PIPE, text=True) for x in ([], ['sleep'], ['hold'], ['wake'], ['text']) for s in SHELLS]
for p in ps: print(p.communicate()[0], end='')
sys.exit(any(p.returncode for p in ps))
