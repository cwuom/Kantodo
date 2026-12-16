// 在指定时刻唤醒设备并通知守护进程。
// 守护脚本使用 sleep 等待，设备挂起时不计时，因此用 CLOCK_REALTIME_ALARM。
// 
// 用法：kantodo-wake <epoch 秒> <守护进程的进程号>
// 只向父进程发信号，父进程退出时一并退出
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/timerfd.h>
#include <time.h>
#include <unistd.h>

static void put(const char *path, const char *text) {
    int fd = open(path, O_WRONLY | O_CLOEXEC);
    if (fd < 0) return;
    ssize_t n = write(fd, text, strlen(text));
    (void)n;
    close(fd);
}

int main(int argc, char **argv) {
    if (argc != 3) { fprintf(stderr, "usage: kantodo-wake <epoch> <pid>\n"); return 2; }
    long long at = atoll(argv[1]);
    pid_t daemon = (pid_t)atoi(argv[2]);
    if (at <= 0 || daemon <= 1) return 2;
    // 守护进程退出时由内核发送 TERM
    prctl(PR_SET_PDEATHSIG, SIGTERM);
    // 进程号可能被复用，只接受自己的父进程
    if (getppid() != daemon) return 1;

    int fd = timerfd_create(CLOCK_REALTIME_ALARM, TFD_CLOEXEC);
    // 没有 CAP_WAKE_ALARM 时退回普通定时器
    if (fd < 0) fd = timerfd_create(CLOCK_REALTIME, TFD_CLOEXEC);
    if (fd < 0) return 1;
    struct itimerspec its;
    memset(&its, 0, sizeof its);
    its.it_value.tv_sec = (time_t)at;
    for (;;) {
        if (timerfd_settime(fd, TFD_TIMER_ABSTIME | TFD_TIMER_CANCEL_ON_SET, &its, NULL) < 0) return 1;
        uint64_t fired;
        ssize_t n = read(fd, &fired, sizeof fired);
        if (n == (ssize_t)sizeof fired) break;
        // 系统时间变化后重新计时
        if (n < 0 && (errno == ECANCELED || errno == EINTR)) continue;
        return 1;
    }
    // 持有 5 秒带超时的唤醒锁，进程被杀也会自动释放
    put("/sys/power/wake_lock", "kantodo_wake 5000000000");
    if (getppid() == daemon) kill(daemon, SIGUSR1);
    sleep(3);
    put("/sys/power/wake_unlock", "kantodo_wake");
    return 0;
}
