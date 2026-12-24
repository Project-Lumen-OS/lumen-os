/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* lumen_gmsprops (/system/bin): the init side of the Google sign-in helper (lumen_gmsprops.rc runs it as root).
 *   lumen_gmsprops apply     sets wrap.<process> of each GP_PROCS entry to GP_WRAP or "" (gp_wrap_plan) from the
 *                            switch, the Google services props and the data files the library reads
 *   lumen_gmsprops restart   the same, then stops every running process whose wrap property changed or that is on,
 *                            so a switch or data change takes effect at once (Android starts them again on demand)
 *   lumen_gmsprops status    prints the plan, the current wrap properties and the check-in state, changes nothing
 *   lumen_gmsprops checkin   the service init starts once per boot (sys.boot_completed): asks Google for one
 *                            check-in when gp_checkin_due says so, once the network is up, reads the verdict again
 *                            and keeps watching its expiry (gmsprops_checkin.h). It reads a COPY of gservices.db
 *                            and reads Checkin.xml, it never writes or deletes Google's data.
 * One logcat line (tag LumenGmsProps) per apply/restart run and per check-in decision. */
#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include <android/log.h>
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <netdb.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/system_properties.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#include "gmsprops_checkin.h"
#include "gmsprops_conf.h"

#define TAG "LumenGmsProps"
#define SWITCH "persist.sys.lumen.gms_compat"
/* The host simulation (test/checkin_sim.sh) builds this file with its own paths and short times; the image build
 * uses these defaults (test/run.sh checks them). */
#ifndef SYS_FILE
#define SYS_FILE "/system/etc/lumen/gms_props.conf"
#endif
#ifndef DATA_FILE
#define DATA_FILE "/data/system/lumen/gms_props.conf"
#endif
#ifndef GSERVICES
#define GSERVICES "/data/data/com.google.android.gsf/databases/gservices.db"
#endif
#ifndef CHECKIN_XML
#define CHECKIN_XML "/data/data/com.google.android.gms/shared_prefs/Checkin.xml"
#endif
#ifndef MARKER
#define MARKER "/data/system/lumen/gms_checkin.state"
#endif
#ifndef COPY_DIR
#define COPY_DIR "/data/system/lumen/.gservices"
#endif
#ifndef AM
#define AM "/system/bin/am"
#endif
#ifndef SQLITE
#define SQLITE "/system/bin/sqlite3"
#endif
#ifndef NET_HOST
#define NET_HOST "android.clients.google.com"
#endif
#ifndef NET_PORT
#define NET_PORT "443"
#endif
#ifndef NET_POLL_S
#define NET_POLL_S 30        /* network check while a check-in waits for it */
#endif
#ifndef SETTLE_S
#define SETTLE_S 60          /* after the network first comes up: GMS's own boot check-in goes first */
#endif
#ifndef ROUND_S
#define ROUND_S 1800         /* between two looks at the plan and the read schedule */
#endif
#ifndef CHECKIN_WAIT_S
#define CHECKIN_WAIT_S 180   /* how long a check-in may take to finish */
#endif
#ifndef STEP_S
#define STEP_S 5             /* between two looks at Checkin.xml while a check-in runs */
#endif
#ifndef LAG_S
#define LAG_S 20             /* gservices may land a moment after the check-in */
#endif
#define CHECKIN_ACTION "android.server.checkin.CHECKIN"
#define PATH_DEFAULT "/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:/system_ext/bin:/system/bin:/system/xbin:/odm/bin:/vendor/bin:/vendor/xbin"

static char sysf[GP_FILE_MAX + 1], dataf[GP_FILE_MAX + 1];

struct plan {
    struct gp_table t;
    int from, on;
    const char *wrap[GP_NPROC];
    char sw[PROP_VALUE_MAX], gapps[PROP_VALUE_MAX], gapps_old[PROP_VALUE_MAX];
};

static ssize_t slurp(const char *path, char *buf, size_t cap) {
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return -1;
    size_t n = 0;
    while (n < cap) {
        ssize_t r = read(fd, buf + n, cap - n);
        if (r <= 0) break;
        n += (size_t)r;
    }
    close(fd);
    return (ssize_t)n;
}

/* the switch, the Google services props (gmsprops_conf.h GP_GAPPS, GP_GAPPS_OLD) and both data files -> the plan */
static void load(struct plan *p) {
    p->sw[0] = p->gapps[0] = p->gapps_old[0] = 0;
    __system_property_get(SWITCH, p->sw);
    __system_property_get(GP_GAPPS, p->gapps);
    __system_property_get(GP_GAPPS_OLD, p->gapps_old);
    ssize_t s = slurp(SYS_FILE, sysf, GP_FILE_MAX + 1);
    ssize_t d = slurp(DATA_FILE, dataf, GP_FILE_MAX + 1);
    p->from = gp_pick(sysf, s > 0 ? (size_t)s : 0, dataf, d > 0 ? (size_t)d : 0, &p->t);
    p->on = gp_helper_on(p->sw, p->gapps, p->gapps_old);
    gp_wrap_plan(&p->t, p->on, p->wrap);
}

/* every process whose argv[0] is exactly NAME goes to FN; the number FN returned 1 for */
static int each_proc(const char *name, int (*fn)(int pid)) {
    DIR *d = opendir("/proc");
    int k = 0;
    if (!d) return 0;
    for (struct dirent *e; (e = readdir(d));) {
        char path[300], cmd[256];
        if (e->d_name[0] < '1' || e->d_name[0] > '9') continue;
        snprintf(path, sizeof(path), "/proc/%s/cmdline", e->d_name);
        ssize_t n = slurp(path, cmd, sizeof(cmd) - 1);
        if (n <= 0) continue;
        cmd[n] = 0;
        if (!strcmp(cmd, name)) k += fn(atoi(e->d_name));
    }
    closedir(d);
    return k;
}

static int kill_pid(int pid) { return kill(pid, SIGKILL) == 0; }

/* 1 when the process maps the library (zygote started it through its wrap property) */
static int wrapped(int pid) {
    char path[64], line[1024];
    int hit = 0;
    snprintf(path, sizeof(path), "/proc/%d/maps", pid);
    FILE *f = fopen(path, "re");
    if (!f) return 0;
    while (!hit && fgets(line, sizeof(line), f)) hit = strstr(line, "liblumen_gmsprops.so") != NULL;
    fclose(f);
    return hit;
}

static int kill_unwrapped(int pid) { return !wrapped(pid) && kill_pid(pid); }

/* ---- the check-in service ---- */

static long long wall_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_REALTIME, &ts);
    return ts.tv_sec * 1000LL + ts.tv_nsec / 1000000;
}

static long long mono_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return ts.tv_sec * 1000LL + ts.tv_nsec / 1000000;
}

/* SEC seconds of boot time: standby counts, so an expiry that passed in standby is seen soon after waking */
static void nap(int sec) {
    struct timespec ts = {sec, 0};
    int r;
    while ((r = clock_nanosleep(CLOCK_BOOTTIME, 0, &ts, &ts)) == EINTR) {}
    if (r) sleep((unsigned)sec);
}

/* 1 when a TCP connection to Google's check-in server opens within 5 s (closed at once, nothing is sent) */
static int net_up(void) {
    struct addrinfo hints, *res = NULL;
    int ok = 0;
    memset(&hints, 0, sizeof(hints));
    hints.ai_socktype = SOCK_STREAM;
    if (getaddrinfo(NET_HOST, NET_PORT, &hints, &res) || !res) return 0;
    for (struct addrinfo *a = res; a && !ok; a = a->ai_next) {
        int fd = socket(a->ai_family, a->ai_socktype | SOCK_NONBLOCK | SOCK_CLOEXEC, a->ai_protocol);
        if (fd < 0) continue;
        if (connect(fd, a->ai_addr, a->ai_addrlen) == 0) {
            ok = 1;
        } else if (errno == EINPROGRESS) {
            struct pollfd pf = {fd, POLLOUT, 0};
            int err = 0;
            socklen_t l = sizeof(err);
            ok = poll(&pf, 1, 5000) == 1 && !getsockopt(fd, SOL_SOCKET, SO_ERROR, &err, &l) && !err;
        }
        close(fd);
    }
    freeaddrinfo(res);
    return ok;
}

/* runs ARGV (absolute path, no shell), its stdout into OUT (CAP > 0); the exit code, -1 on failure or timeout */
static int run(char *const argv[], char *out, size_t cap, int timeout_s) {
    int pfd[2];
    if (pipe2(pfd, O_CLOEXEC)) return -1;
    pid_t pid = fork();
    if (pid < 0) {
        close(pfd[0]);
        close(pfd[1]);
        return -1;
    }
    if (pid == 0) {
        int nul = open("/dev/null", O_RDWR);
        dup2(nul, 0);
        dup2(pfd[1], 1);
        dup2(nul, 2);
        execv(argv[0], argv);
        _exit(127);
    }
    close(pfd[1]);
    long long end = mono_ms() + timeout_s * 1000LL;
    size_t n = 0;
    for (;;) {
        long long left = end - mono_ms();
        struct pollfd pf = {pfd[0], POLLIN, 0};
        char tmp[512];
        if (left <= 0 || poll(&pf, 1, (int)left) <= 0) break;
        ssize_t r = read(pfd[0], tmp, sizeof(tmp));
        if (r <= 0) break;
        size_t k = (size_t)r < cap - 1 - n ? (size_t)r : cap - 1 - n;
        memcpy(out + n, tmp, k);
        n += k;
    }
    out[n] = 0;
    close(pfd[0]);
    int st = 0;
    for (;;) {
        pid_t w = waitpid(pid, &st, WNOHANG);
        if (w == pid) return WIFEXITED(st) ? WEXITSTATUS(st) : -1;
        if (w < 0) return -1;
        if (mono_ms() >= end) {
            kill(pid, SIGKILL);
            waitpid(pid, &st, 0);
            return -1;
        }
        usleep(100 * 1000);
    }
}

static int copy_file(const char *from, const char *to) {
    static char buf[64 * 1024];
    int in = open(from, O_RDONLY | O_CLOEXEC), out, ok = 1;
    if (in < 0) return -1;
    out = open(to, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (out < 0) {
        close(in);
        return -1;
    }
    for (ssize_t r; ok && (r = read(in, buf, sizeof(buf))) != 0;) ok = r > 0 && write(out, buf, (size_t)r) == r;
    close(in);
    close(out);
    return ok ? 0 : -1;
}

static void drop_copy(void) {
    unlink(COPY_DIR "/g.db");
    unlink(COPY_DIR "/g.db-wal");
    unlink(COPY_DIR "/g.db-shm");
    unlink(COPY_DIR "/g.db-journal");
    rmdir(COPY_DIR);
}

struct verdict {
    char status[16];         /* "" = not there or not readable */
    long long expiry_ms;     /* 0 = not there */
};

/* Google's verdict, from a private copy of gservices.db and its WAL: Google's own files are only read */
static void read_verdict(struct verdict *v) {
    static char out[1024];
    char exp[32];
    v->status[0] = 0;
    v->expiry_ms = 0;
    for (int attempt = 0; attempt < 2; attempt++) {
        drop_copy();
        if (mkdir(COPY_DIR, 0700) && errno != EEXIST) break;
        if (copy_file(GSERVICES, COPY_DIR "/g.db")) break;
        copy_file(GSERVICES "-wal", COPY_DIR "/g.db-wal");
        char *const argv[] = {SQLITE, "-batch", COPY_DIR "/g.db",
                              "select name || '=' || value from main where name in "
                              "('uncertified_status', 'uncertified_status_expiration_time_ms');",
                              NULL};
        if (run(argv, out, sizeof(out), 20) != 0) continue;
        gp_kv(out, strlen(out), "uncertified_status", v->status, sizeof(v->status));
        if (!gp_kv(out, strlen(out), "uncertified_status_expiration_time_ms", exp, sizeof(exp)))
            v->expiry_ms = gp_ms(exp);
        break;
    }
    drop_copy();
}

/* when GMS last finished a check-in (Checkin.xml), -1 when it never did */
static long long last_checkin(void) {
    static char x[64 * 1024 + 1];
    ssize_t n = slurp(CHECKIN_XML, x, sizeof(x) - 1);
    if (n <= 0) return -1;
    x[n] = 0;
    return gp_xml_long(x, (size_t)n, "CheckinService_lastCheckinSuccessTime");
}

static void read_marker(char *out, size_t n) {
    ssize_t r = slurp(MARKER, out, n - 1);
    out[r > 0 ? r : 0] = 0;
    char *nl = strchr(out, '\n');
    if (nl) *nl = 0;
}

static void write_marker(const char *id) {
    int fd = open(MARKER ".new", O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (fd < 0) return;
    int ok = dprintf(fd, "%s\n", id) > 0 && fsync(fd) == 0;
    close(fd);
    if (!ok || rename(MARKER ".new", MARKER)) unlink(MARKER ".new");
}

static void say_verdict(char *buf, size_t n, const struct verdict *v, long long now) {
    if (!v->status[0]) snprintf(buf, n, "status none");
    else if (!v->expiry_ms) snprintf(buf, n, "status %s", v->status);
    else snprintf(buf, n, "status %s, expires in %lld min", v->status, (v->expiry_ms - now) / 60000);
}

/* one check-in with the identity: listed Google processes running without the library (started before their
 * wrap property) are stopped first, then the broadcast, the wait for it to finish and the verdict into V */
static void checkin_once(const struct plan *p, int why, struct verdict *v, const char *id) {
    char a[96], b[96], res[128];
    struct verdict before = *v;
    int stopped = 0;
    for (int i = 0; i < GP_NPROC; i++)
        if (p->wrap[i][0]) stopped += each_proc(GP_PROCS[i], kill_unwrapped);
    if (stopped) nap(STEP_S);
    long long was = last_checkin();
    char *const argv[] = {AM, "broadcast", "-a", CHECKIN_ACTION, NULL};
    int rc = run(argv, res, sizeof(res), 60);
    int done = 0;
    for (int waited = 0; !done && waited < CHECKIN_WAIT_S; waited += STEP_S) {
        nap(STEP_S);
        done = last_checkin() > was;
    }
    if (done) nap(STEP_S);
    read_verdict(v);
    if (done && strcmp(v->status, "1") && !strcmp(v->status, before.status) && v->expiry_ms == before.expiry_ms) {
        nap(LAG_S);
        read_verdict(v);
    }
    if (done) write_marker(id);
    long long now = wall_ms();
    say_verdict(a, sizeof(a), &before, now);
    say_verdict(b, sizeof(b), v, now);
    __android_log_print(done ? ANDROID_LOG_INFO : ANDROID_LOG_WARN, TAG,
                        "checkin: %s, asked for a check-in (broadcast %s), %s, %s -> %s%s", gp_ci_reason(why),
                        rc == 0 ? "sent" : "failed", done ? "it finished" : "no finished check-in seen", a, b,
                        stopped ? " (Google processes without the identity restarted first)" : "");
}

/* the fresh reads one decision needs */
static int decide(struct plan *p, struct verdict *v, char *id, int boot_done, long long expired_done) {
    char last[GP_ID_MAX];
    load(p);
    read_verdict(v);
    read_marker(last, sizeof(last));
    gp_identity(&p->t, id, GP_ID_MAX);
    struct gp_ci c = {p->wrap[GP_GMS][0] != 0, v->status, v->expiry_ms, wall_ms(), id, last, boot_done, expired_done};
    return gp_checkin_due(&c);
}

/* the check-in service: one per boot, runs for the whole boot, mostly asleep */
static int checkin_service(void) {
    static struct plan p;
    struct verdict v;
    char id[GP_ID_MAX], line[128];
    int boot_done = 0, settled = 0, told = 0;
    long long expired_done = 0, next_read = 0;
    setenv("PATH", PATH_DEFAULT, 0);
#ifdef TEST_ROUNDS
    for (int round = 0; round < TEST_ROUNDS; round++) {
#else
    for (;;) {
#endif
        load(&p);
        if (p.wrap[GP_GMS][0] && wall_ms() >= next_read) {
            int why = decide(&p, &v, id, boot_done, expired_done);
            if (why && !told++) __android_log_print(ANDROID_LOG_INFO, TAG, "checkin: %s, asking once the network is up",
                                                    gp_ci_reason(why));
            else if (!why && !told++) {
                say_verdict(line, sizeof(line), &v, wall_ms());
                __android_log_print(ANDROID_LOG_INFO, TAG, "checkin: not needed, %s", line);
            }
            while (why && !net_up()) {
                nap(NET_POLL_S);
                load(&p);
                if (!p.wrap[GP_GMS][0]) why = GP_CI_NO;
            }
            if (why && !settled) {
                settled = 1;
                nap(SETTLE_S);
                why = decide(&p, &v, id, boot_done, expired_done); /* GMS may have checked in by itself */
            }
            if (why) {
                long long expiry = v.expiry_ms;
                checkin_once(&p, why, &v, id);
                boot_done = 1;
                if (why == GP_CI_EXPIRED) expired_done = expiry;
            }
            next_read = gp_next_read_ms(v.status, v.expiry_ms, wall_ms());
        }
        nap(ROUND_S);
    }
    return 0;
}

int main(int argc, char **argv) {
    static struct plan p;
    const char *mode = argc > 1 ? argv[1] : "";
    int restart = !strcmp(mode, "restart"), status = !strcmp(mode, "status");
    if (!strcmp(mode, "checkin")) return checkin_service();
    if (!restart && !status && strcmp(mode, "apply")) {
        fprintf(stderr, "usage: lumen_gmsprops apply|restart|status|checkin\n");
        return 2;
    }
    load(&p);
    char line[512];
    int len = snprintf(line, sizeof(line), "%s: switch %s, google %s%s%s%s, serial %ld from %s:", mode,
                       p.sw[0] ? p.sw : "unset", p.gapps[0] ? p.gapps : "-", p.gapps_old[0] ? " (old name " : "",
                       p.gapps_old, p.gapps_old[0] ? ")" : "", p.t.serial,
                       p.from == 'd' ? DATA_FILE : p.from == 's' ? SYS_FILE : "none");
    for (int i = 0; i < GP_NPROC; i++) {
        char name[GP_NAME_MAX + 8], cur[PROP_VALUE_MAX] = "";
        snprintf(name, sizeof(name), "wrap.%s", GP_PROCS[i]);
        __system_property_get(name, cur);
        int changed = strcmp(cur, p.wrap[i]) != 0, stopped = 0;
        if (status) {
            printf("%s want '%s' now '%s'\n", name, p.wrap[i], cur);
            continue;
        }
        if (changed && __system_property_set(name, p.wrap[i]) != 0) {
            __android_log_print(ANDROID_LOG_ERROR, TAG, "cannot set %s", name);
            continue;
        }
        if (restart && (changed || p.wrap[i][0])) stopped = each_proc(GP_PROCS[i], kill_pid);
        if (len > 0 && (size_t)len < sizeof(line))
            len += snprintf(line + len, sizeof(line) - (size_t)len, " %s=%s%s", GP_PROCS[i],
                            p.wrap[i][0] ? "on" : "off", stopped ? " (restarted)" : "");
    }
    if (!status) {
        __android_log_print(ANDROID_LOG_INFO, TAG, "%s", line);
        return 0;
    }
    printf("%s\n", line);
    struct verdict v;
    char id[GP_ID_MAX], last[GP_ID_MAX], vs[96];
    read_verdict(&v);
    read_marker(last, sizeof(last));
    gp_identity(&p.t, id, sizeof(id));
    say_verdict(vs, sizeof(vs), &v, wall_ms());
    printf("checkin: %s, helper check-in %s, GMS last checked in at %lld\n", vs,
           !last[0] ? "never finished" : strcmp(last, id) ? "finished with another identity" : "finished with this identity",
           last_checkin());
    return 0;
}
