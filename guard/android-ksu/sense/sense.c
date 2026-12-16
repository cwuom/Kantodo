// 感知进程：按分钟记录设备移动和触屏活动，供睡眠检测使用。
// 不记录坐标和内容，不拦截输入，不持有唤醒锁。加速度计使用 1 Hz 并依赖硬件批处理。
// 
// 用法：sense <日志文件>
// 进程号写入 <日志文件>.pid，收到 USR1 时刷新缓冲
// 
// 日志格式：
// S <epoch> <版本> <能力>     启动。a 加速度 t 触屏 s 明显移动 p 拿起
// A <epoch> <分钟数> <级别>   移动级别：0 静止 1 碰了一下 2 断续 3 持续
// T <epoch> <分钟数>          有触摸的连续分钟
// W <epoch> <s
// p>             待机中触发：s 明显移动 p 拿起
#define _GNU_SOURCE
#include <android/looper.h>
#include <android/sensor.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <math.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/prctl.h>
#include <sys/signalfd.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#define VERSION 1
#define TYPE_SMD 17
#define TYPE_TILT 22
#define ID_SENSOR 1
#define ID_TOUCH 2
#define ID_SIGNAL 3

#define MOVE 0.12f  // 相邻读数差超过此值（m/s²）算移动，约为静置噪声的五倍以上
#define MIN_SAMPLES 20  // 每分钟最少读数，不足则丢弃
#define STILL_RUN 30  // 静止时合并的最大分钟数
#define BUSY_RUN 3  // 活动时合并的最大分钟数
#define MUTE_MS 5000  // 触摸后暂停监听的时长，减少事件处理
#define MAX_BYTES (384 * 1024)
#define KEEP_BYTES (256 * 1024)
#define MAX_TOUCH 16
#ifndef MADV_PAGEOUT
#define MADV_PAGEOUT 21
#endif

static const char *path;
static int written;
static int verbose;  // -v：把每分钟统计输出到 stderr

static int64_t clock_ns(clockid_t c) {
    struct timespec t;
    clock_gettime(c, &t);
    return t.tv_sec * 1000000000LL + t.tv_nsec;
}

// 超出大小时只保留末尾
static void trim(void) {
    struct stat st;
    if (stat(path, &st) != 0 || st.st_size <= MAX_BYTES) return;
    char tmp[512], line[128];
    snprintf(tmp, sizeof tmp, "%s.tmp", path);
    FILE *in = fopen(path, "r");
    if (!in) return;
    FILE *out = fopen(tmp, "w");
    if (!out) { fclose(in); return; }
    fseek(in, -KEEP_BYTES, SEEK_END);
    if (fgets(line, sizeof line, in)) {}  // 首行可能不完整
    while (fgets(line, sizeof line, in)) fputs(line, out);
    fclose(in);
    if (fclose(out) == 0) rename(tmp, path); else unlink(tmp);
}

static void put(const char *fmt, ...) {
    FILE *f = fopen(path, "a");
    if (!f) return;
    va_list ap;
    va_start(ap, fmt);
    vfprintf(f, fmt, ap);
    va_end(ap);
    fclose(f);
    if (++written % 500 == 0) trim();
}

// 把初始化传感器服务时载入的内存页交还系统，需要时会重新读入
static void shed(void) {
    FILE *f = fopen("/proc/self/maps", "r");
    if (!f) return;
    char line[512];
    while (fgets(line, sizeof line, f)) {
        unsigned long a, b;
        if (sscanf(line, "%lx-%lx", &a, &b) != 2 || strstr(line, "[v")) continue;
        madvise((void *)a, b - a, MADV_PAGEOUT);
    }
    fclose(f);
}

static int64_t run_start = -1;   // 分钟数，epoch / 60
static int run_len, run_level;

static void run_flush(void) {
    if (run_len > 0) put("A %lld %d %d\n", (long long)run_start * 60, run_len, run_level);
    run_len = 0;
}

static void run_add(int64_t minute, int level) {
    int cap = level == 0 ? STILL_RUN : BUSY_RUN;
    if (run_len > 0 && level == run_level && minute == run_start + run_len && run_len < cap) { run_len++; return; }
    run_flush();
    run_start = minute; run_len = 1; run_level = level;
}

static int64_t a_minute = -1, a_ts;
static int a_n, a_moving, a_has;
static float a_last[3];

static void minute_close(void) {
    if (verbose && a_minute >= 0) fprintf(stderr, "minute %lld samples %d moving %d\n", (long long)a_minute * 60, a_n, a_moving);
    if (a_minute >= 0 && a_n >= MIN_SAMPLES) {
        int per = a_moving * 60 / a_n;
        run_add(a_minute, a_moving == 0 ? 0 : per <= 3 ? 1 : per <= 15 ? 2 : 3);
    }
    a_n = a_moving = 0;
}

// 传感器时间戳为开机以来的纳秒，换算成 epoch 以归入正确的分钟
static int64_t wall(int64_t ts) {
    int64_t now = clock_ns(CLOCK_REALTIME);
    int64_t at = ts + now - clock_ns(CLOCK_BOOTTIME);
    if (ts <= 0 || at > now + 5000000000LL || at < now - 6 * 3600 * 1000000000LL) at = now;
    return at / 1000000000LL;
}

static void accel(int64_t ts, const float *v) {
    if (a_has && ts - a_ts < 800000000LL && ts >= a_ts) return;  // 其他应用请求更高频率时降采样
    int64_t minute = wall(ts) / 60;
    if (minute != a_minute) { minute_close(); a_minute = minute; }
    if (a_has && ts - a_ts < 3000000000LL && ts > a_ts) {
        float dx = v[0] - a_last[0], dy = v[1] - a_last[1], dz = v[2] - a_last[2];
        a_n++;
        if (sqrtf(dx * dx + dy * dy + dz * dz) > MOVE) a_moving++;
    }
    a_last[0] = v[0]; a_last[1] = v[1]; a_last[2] = v[2];
    a_ts = ts; a_has = 1;
}

static int touch_fd[MAX_TOUCH], touch_n;
static int64_t touch_resume;  // 单调时钟毫秒，0 为正在监听
static int64_t t_start = -1;
static int t_len;

static void touch_flush(void) {
    if (t_len > 0) put("T %lld %d\n", (long long)t_start * 60, t_len);
    t_len = 0;
}

static void touched(void) {
    int64_t minute = time(NULL) / 60;
    if (t_len > 0 && minute >= t_start && minute < t_start + t_len) return;
    if (t_len > 0 && minute == t_start + t_len && t_len < BUSY_RUN) { t_len++; return; }
    touch_flush();
    t_start = minute; t_len = 1;
}

// 清空事件缓冲，不处理内容
static int drain(int fd) {
    char buf[4096];
    int got = 0;
    while (read(fd, buf, sizeof buf) > 0) got = 1;
    return got;
}

static int has_bit(const unsigned long *bits, int bit) {
    return (bits[bit / (8 * sizeof(long))] >> (bit % (8 * sizeof(long)))) & 1;
}

// 查找触摸屏、电源键和音量键设备，只读打开，不使用 EVIOCGRAB
static void touch_open(void) {
    for (int i = 0; i < 32 && touch_n < MAX_TOUCH; i++) {
        char dev[64];
        unsigned long abs[(ABS_MAX + 1) / (8 * sizeof(long)) + 1];
        unsigned long key[(KEY_MAX + 1) / (8 * sizeof(long)) + 1];
        snprintf(dev, sizeof dev, "/dev/input/event%d", i);
        int fd = open(dev, O_RDONLY | O_NONBLOCK | O_CLOEXEC);
        if (fd < 0) continue;
        memset(abs, 0, sizeof abs);
        memset(key, 0, sizeof key);
        int screen = ioctl(fd, EVIOCGBIT(EV_ABS, sizeof abs), abs) >= 0 && has_bit(abs, ABS_MT_POSITION_X);
        int keys = ioctl(fd, EVIOCGBIT(EV_KEY, sizeof key), key) >= 0 && (has_bit(key, KEY_POWER) || has_bit(key, KEY_VOLUMEDOWN) || has_bit(key, KEY_VOLUMEUP));
        if (screen || keys) touch_fd[touch_n++] = fd;
        else close(fd);
    }
}

static void touch_listen(ALooper *looper, int on) {
    for (int i = 0; i < touch_n; i++) {
        if (on) ALooper_addFd(looper, touch_fd[i], ID_TOUCH, ALOOPER_EVENT_INPUT, NULL, NULL);
        else ALooper_removeFd(looper, touch_fd[i]);
    }
}

int main(int argc, char **argv) {
    if (argc < 2) { fprintf(stderr, "usage: sense <log>\n"); return 2; }
    path = argv[1];
    verbose = argc > 2 && strcmp(argv[2], "-v") == 0;
    umask(077);
    prctl(PR_SET_PDEATHSIG, SIGTERM);  // 父进程退出时一并退出
    if (getppid() == 1) return 0;

    sigset_t mask;
    sigemptyset(&mask);
    sigaddset(&mask, SIGTERM); sigaddset(&mask, SIGINT); sigaddset(&mask, SIGHUP); sigaddset(&mask, SIGUSR1);
    sigprocmask(SIG_BLOCK, &mask, NULL);
    int sig = signalfd(-1, &mask, SFD_NONBLOCK | SFD_CLOEXEC);

    char pid[512];
    snprintf(pid, sizeof pid, "%s.pid", path);
    FILE *pf = fopen(pid, "w");
    if (pf) { fprintf(pf, "%d\n", getpid()); fclose(pf); }

    ALooper *looper = ALooper_prepare(ALOOPER_PREPARE_ALLOW_NON_CALLBACKS);
    ALooper_addFd(looper, sig, ID_SIGNAL, ALOOPER_EVENT_INPUT, NULL, NULL);

    char caps[8];
    int c = 0;
    ASensorEventQueue *queue = NULL;
    const ASensor *smd = NULL;
    ASensorManager *mgr = ASensorManager_getInstanceForPackage("");
    if (mgr) queue = ASensorManager_createEventQueue(mgr, looper, ID_SENSOR, NULL, NULL);
    if (queue) {
        const ASensor *acc = ASensorManager_getDefaultSensor(mgr, ASENSOR_TYPE_ACCELEROMETER);
        // 1 Hz；唤醒时最多缓存一分钟，待机时留在硬件 FIFO
        if (acc && ASensorEventQueue_registerSensor(queue, acc, 1000000, 60000000) >= 0) caps[c++] = 'a';
        smd = ASensorManager_getDefaultSensorEx(mgr, TYPE_SMD, 1);
        if (smd && ASensorEventQueue_enableSensor(queue, smd) >= 0) caps[c++] = 's'; else smd = NULL;
        const ASensor *tilt = ASensorManager_getDefaultSensorEx(mgr, TYPE_TILT, 1);
        if (tilt && ASensorEventQueue_enableSensor(queue, tilt) >= 0) caps[c++] = 'p';
    }
    touch_open();
    if (touch_n > 0) caps[c++] = 't';
    touch_listen(looper, 1);
    caps[c] = 0;
    if (c == 0) return 3;  // 没有可用数据源
    trim();
    put("S %lld %d %s\n", (long long)time(NULL), VERSION, caps);

    int64_t woke[2] = {-1, -1};
    int64_t shed_at = clock_ns(CLOCK_MONOTONIC) / 1000000 + 90000;
    shed();
    for (;;) {
        int timeout = -1;
        int64_t mono = clock_ns(CLOCK_MONOTONIC) / 1000000;
        if (shed_at && mono >= shed_at) { shed(); shed_at = 0; }
        if (touch_resume) timeout = touch_resume > mono ? (int)(touch_resume - mono) : 0;
        if (t_len > 0) {
            // 触摸中断满一分钟后写出
            int64_t left = ((t_start + t_len + 1) * 60 - time(NULL)) * 1000;
            if (left < 0) left = 0;
            if (timeout < 0 || left < timeout) timeout = (int)left;
        }
        int fd = -1, events = 0;
        int id = ALooper_pollOnce(timeout, &fd, &events, NULL);
        if (id == ID_SENSOR) {
            ASensorEvent e[64];
            ssize_t n;
            while ((n = ASensorEventQueue_getEvents(queue, e, 64)) > 0) {
                if (verbose) fprintf(stderr, "batch %zd type %d ts %lld boot %lld\n", n, e[0].type, (long long)e[0].timestamp, (long long)clock_ns(CLOCK_BOOTTIME));
                for (ssize_t i = 0; i < n; i++) {
                    if (e[i].type == ASENSOR_TYPE_ACCELEROMETER) accel(e[i].timestamp, e[i].acceleration.v);
                    else if (e[i].type == TYPE_SMD || e[i].type == TYPE_TILT) {
                        int k = e[i].type == TYPE_SMD ? 0 : 1;
                        int64_t at = wall(e[i].timestamp);
                        if (at / 60 != woke[k]) put("W %lld %c\n", (long long)at, k == 0 ? 's' : 'p');
                        woke[k] = at / 60;
                        if (k == 0 && smd) ASensorEventQueue_enableSensor(queue, smd);  // 单次触发，需要重新启用
                    }
                }
            }
            if (n < 0 && n != -EAGAIN) break;  // 传感器服务重启，退出后由守护脚本拉起
            if (events & (ALOOPER_EVENT_ERROR | ALOOPER_EVENT_HANGUP)) break;
        } else if (id == ID_TOUCH) {
            if (events & (ALOOPER_EVENT_ERROR | ALOOPER_EVENT_HANGUP)) ALooper_removeFd(looper, fd);
            else {
                drain(fd);
                touched();
                touch_listen(looper, 0);
                touch_resume = clock_ns(CLOCK_MONOTONIC) / 1000000 + MUTE_MS;
            }
        } else if (id == ID_SIGNAL) {
            struct signalfd_siginfo si;
            int quit = 0;
            while (read(sig, &si, sizeof si) == sizeof si) if (si.ssi_signo != SIGUSR1) quit = 1;
            run_flush();
            touch_flush();
            if (quit) { unlink(pid); return 0; }
        } else if (id == ALOOPER_POLL_ERROR) break;

        mono = clock_ns(CLOCK_MONOTONIC) / 1000000;
        if (touch_resume && mono >= touch_resume) {
            int any = 0;
            for (int i = 0; i < touch_n; i++) any |= drain(touch_fd[i]);
            if (any) touched();
            touch_listen(looper, 1);
            touch_resume = 0;
        }
        if (t_len > 0 && time(NULL) / 60 > t_start + t_len) touch_flush();
    }
    minute_close();
    run_flush();
    touch_flush();
    unlink(pid);
    return 1;
}
