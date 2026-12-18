/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* Lumen OS Google sign-in helper (liblumen_gmsprops.so), the PlayIntegrityFix port: the identity a listed Google
 * process sees, from a data file, ONLY in the processes of gmsprops_conf.h GP_PROCS the file lists.
 *
 * How it gets there: the init helper (lumen_gmsprops apply, gmsprops_init.c) sets wrap.<process> to
 * "LD_PRELOAD=liblumen_gmsprops.so" for each process the data file lists, while the Google services are there and
 * persist.sys.lumen.gms_compat is not 0. Zygote then starts that process through app_process with this library
 * preloaded (AOSP's wrap property). Nothing else is wrapped; with the switch off every wrap property is empty and
 * the processes start as on stock Android.
 *
 * What it does: answers the identity properties of the table (fingerprint, build id/type/tags/release/incremental,
 * product brand/name/device/manufacturer/model, security patch, first API level; their partition copies) with the
 * data file's values for every reader that goes through bionic's property functions. android.os.Build is filled
 * from these reads when WrapperInit preloads the classes, so Java and native readers agree (PlayIntegrityFix's
 * spoofBuild + spoofProps in one place). In DroidGuard only, PlayIntegrityFix's extras: adbd stopped, USB mtp,
 * board first API 32. Boot state, debuggable, SDK level and key properties are never changed (gp_name_denied). No
 * keystore, no signature, no attestation key.
 *
 * Visible: one logcat line (tag LumenGmsProps) per start; the switch is a Lumen setting; the data file is plain
 * text at /system/etc/lumen/gms_props.conf (image) and /data/system/lumen/gms_props.conf (signed update). */
#define _GNU_SOURCE
#include <android/log.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/system_properties.h>
#include <unistd.h>

#include "gmsprops_conf.h"

#define TAG "LumenGmsProps"
/* The runtime proof build (build.sh, out/proof) reads a debug switch and a /data/local/tmp file instead, so a
 * test on a unit writes nothing persistent; the image build uses these defaults. */
#ifndef SWITCH
#define SWITCH "persist.sys.lumen.gms_compat"
#endif
#ifndef SYS_FILE
#define SYS_FILE "/system/etc/lumen/gms_props.conf"
#endif
#ifndef DATA_FILE
#define DATA_FILE "/data/system/lumen/gms_props.conf"
#endif
#define GP_EXPORT __attribute__((visibility("default")))

typedef void (*gp_cb)(void *cookie, const char *name, const char *value, uint32_t serial);
typedef void (*real_read_callback_fn)(const prop_info *, gp_cb, void *);
typedef int (*real_get_fn)(const char *, char *);
typedef int (*real_read_fn)(const prop_info *, char *, char *);

static real_read_callback_fn real_read_callback;
static real_get_fn real_get;
static real_read_fn real_read;
static struct gp_table g_table;
static volatile int g_on;

static void resolve(void) {
    if (!real_read_callback) real_read_callback = (real_read_callback_fn)dlsym(RTLD_NEXT, "__system_property_read_callback");
    if (!real_get) real_get = (real_get_fn)dlsym(RTLD_NEXT, "__system_property_get");
    if (!real_read) real_read = (real_read_fn)dlsym(RTLD_NEXT, "__system_property_read");
}

static const char *spoof(const char *name) { return g_on && name ? gp_lookup(&g_table, name) : NULL; }

struct tramp { gp_cb cb; void *cookie; };

static void trampoline(void *c, const char *name, const char *value, uint32_t serial) {
    struct tramp *t = (struct tramp *)c;
    const char *v = spoof(name);
    t->cb(t->cookie, name, v ? v : value, serial);
}

GP_EXPORT void __system_property_read_callback(const prop_info *pi, gp_cb cb, void *cookie) {
    resolve();
    if (!real_read_callback) return;
    if (!g_on) {
        real_read_callback(pi, cb, cookie);
        return;
    }
    struct tramp t = {cb, cookie};
    real_read_callback(pi, trampoline, &t);
}

GP_EXPORT int __system_property_get(const char *name, char *value) {
    resolve();
    int n = real_get ? real_get(name, value) : 0;
    const char *v = spoof(name);
    if (!v) return n;
    size_t l = strlen(v); /* < GP_VALUE_MAX = PROP_VALUE_MAX, checked by the parser */
    memcpy(value, v, l + 1);
    return (int)l;
}

GP_EXPORT int __system_property_read(const prop_info *pi, char *name, char *value) {
    resolve();
    int n = real_read ? real_read(pi, name, value) : 0;
    const char *v = name ? spoof(name) : NULL;
    if (!v || !value) return n;
    size_t l = strlen(v);
    memcpy(value, v, l + 1);
    return (int)l;
}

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

__attribute__((constructor)) static void gp_init(void) {
    static char cmd[4096], sysf[GP_FILE_MAX + 1], dataf[GP_FILE_MAX + 1];
    char sw[PROP_VALUE_MAX] = "";
    resolve();
    unsetenv("LD_PRELOAD"); /* children of this process start without the helper */
    ssize_t n = slurp("/proc/self/cmdline", cmd, sizeof(cmd));
    int proc = n > 0 ? gp_proc_of_cmdline(cmd, (size_t)n) : -1;
    if (proc < 0) return; /* not one of the four Google processes: stay inert */
    if (real_get) real_get(SWITCH, sw);
    if (!strcmp(sw, "0")) {
        __android_log_print(ANDROID_LOG_INFO, TAG, "off in %s (%s=0)", GP_PROCS[proc], SWITCH);
        return;
    }
    ssize_t s = slurp(SYS_FILE, sysf, GP_FILE_MAX + 1);
    ssize_t d = slurp(DATA_FILE, dataf, GP_FILE_MAX + 1);
    int from = gp_pick(sysf, s > 0 ? (size_t)s : 0, dataf, d > 0 ? (size_t)d : 0, &g_table);
    if (!from || g_table.count == 0) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "no usable data in %s (system %zd bytes, data %zd bytes)",
                            GP_PROCS[proc], s, d);
        return;
    }
    if (!(g_table.procs & (1u << proc))) {
        __android_log_print(ANDROID_LOG_INFO, TAG, "%s is not listed in serial %ld: inert", GP_PROCS[proc],
                            g_table.serial);
        return;
    }
    if (gp_extras(&g_table, proc)) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "table full in %s: inert", GP_PROCS[proc]);
        return;
    }
    g_on = 1;
    __android_log_print(ANDROID_LOG_INFO, TAG, "on in %s: serial %ld from %s, %d properties, %s",
                        GP_PROCS[proc], g_table.serial, from == 'd' ? DATA_FILE : SYS_FILE, g_table.count,
                        gp_lookup(&g_table, "ro.build.fingerprint"));
}
