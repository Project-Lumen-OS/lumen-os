/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* What the helper takes from Android and from the clock, for CheckinTest: each call goes to the program of that name on the
 * PATH (getprop, setprop, log, sleep, date), which the test stands in for. So an hour of the helper takes no time. The test
 * is built with -Dclock_nanosleep=host_sleep and -Dclock_gettime=host_clock. */
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#include "android/log.h"
#include "sys/system_properties.h"

/* runs ARGV and takes the first line of its output into OUT */
static int ask(char *out, size_t cap, char *const argv[]) {
    int pfd[2], st = 0;
    size_t n = 0;
    if (pipe(pfd)) abort();
    pid_t pid = fork();
    if (pid == 0) {
        dup2(pfd[1], 1);
        close(pfd[0]);
        close(pfd[1]);
        execvp(argv[0], argv);
        _exit(127);
    }
    close(pfd[1]);
    for (ssize_t r; n < cap - 1 && (r = read(pfd[0], out + n, cap - 1 - n)) > 0;) n += (size_t)r;
    out[n] = 0;
    out[strcspn(out, "\n")] = 0;
    close(pfd[0]);
    waitpid(pid, &st, 0);
    return WIFEXITED(st) ? WEXITSTATUS(st) : -1;
}

int __system_property_get(const char *name, char *value) {
    ask(value, PROP_VALUE_MAX, (char *const[]){"getprop", (char *)name, NULL});
    return (int)strlen(value);
}

int __system_property_set(const char *name, const char *value) {
    char none[8];
    return ask(none, sizeof(none), (char *const[]){"setprop", (char *)name, (char *)value, NULL});
}

int __android_log_print(int prio, const char *tag, const char *fmt, ...) {
    char text[1024], none[8];
    va_list ap;
    (void)prio;
    va_start(ap, fmt);
    vsnprintf(text, sizeof(text), fmt, ap);
    va_end(ap);
    ask(none, sizeof(none), (char *const[]){"log", "-t", (char *)tag, text, NULL});
    return 1;
}

int host_sleep(clockid_t id, int flags, const struct timespec *want, struct timespec *left) {
    char seconds[24], none[8];
    (void)id, (void)flags, (void)left;
    snprintf(seconds, sizeof(seconds), "%lld", (long long)want->tv_sec);
    ask(none, sizeof(none), (char *const[]){"sleep", seconds, NULL});
    return 0;
}

/* the day of the test. How long a program takes is asked of the real clock */
int host_clock(clockid_t id, struct timespec *now) {
    char seconds[24];
    if (id != CLOCK_REALTIME) return (int)syscall(SYS_clock_gettime, id, now);
    ask(seconds, sizeof(seconds), (char *const[]){"date", "+%s", NULL});
    now->tv_sec = atoll(seconds);
    now->tv_nsec = 0;
    return 0;
}
