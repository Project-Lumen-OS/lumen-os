/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* Lumen OS Google sign-in helper: data file parser, property table and init rules (see gmsprops_conf.h). */
#include "gmsprops_conf.h"

#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

const char *const GP_PROCS[GP_NPROC] = {"com.google.android.gms.unstable", "com.android.vending",
                                        "com.google.android.gms", "com.google.android.gms.persistent"};

/* partitions whose copies of the identity properties GMS may read besides the plain ro.build.* / ro.product.* */
static const char *const PARTS[] = {"system", "vendor", "product", "odm", "system_ext"};
#define NPARTS ((int)(sizeof(PARTS) / sizeof(PARTS[0])))

/* never changed, whatever a data file says (also checked for every generated name, see gp_add) */
static const char *const DENY[] = {"boot", "verified", "flash", "vbmeta", "oem_unlock", "debuggable", "secure",
                                   "crypto", "warranty", "keystore", "keymint", "keymaster", "serialno", "selinux",
                                   "verity", "attest", "drm", "widevine", "sdk"};
#define NDENY ((int)(sizeof(DENY) / sizeof(DENY[0])))

/* the PROCESSES list is not a property value: it may be longer (all four names are 108 bytes) */
#define LIST_MAX 160

enum { K_SERIAL, K_FINGERPRINT, K_MANUFACTURER, K_MODEL, K_SECURITY_PATCH, K_INITIAL_SDK, K_PROCESSES, K_COUNT };
static const char *const KEYS[K_COUNT] = {"serial", "FINGERPRINT", "MANUFACTURER", "MODEL", "SECURITY_PATCH",
                                          "DEVICE_INITIAL_SDK_INT", "PROCESSES"};

static int fail(struct gp_table *t, char *err, size_t errlen, const char *fmt, ...) {
    t->serial = 0;
    t->procs = 0;
    t->count = 0;
    if (err && errlen) {
        va_list ap;
        va_start(ap, fmt);
        vsnprintf(err, errlen, fmt, ap);
        va_end(ap);
    }
    return -1;
}

int gp_name_denied(const char *name) {
    for (int i = 0; i < NDENY; i++)
        if (strstr(name, DENY[i])) return 1;
    return 0;
}

/* printable ASCII, 1..max-1 bytes, no space at either end */
static int printable(const char *v, size_t max) {
    size_t n = strlen(v);
    if (n == 0 || n >= max || v[0] == ' ' || v[n - 1] == ' ') return 0;
    for (size_t i = 0; i < n; i++)
        if ((unsigned char)v[i] < 0x20 || (unsigned char)v[i] > 0x7e) return 0;
    return 1;
}

static int digits(const char *v, int min_len, int max_len) {
    int n = (int)strlen(v);
    if (n < min_len || n > max_len) return 0;
    for (int i = 0; i < n; i++)
        if (v[i] < '0' || v[i] > '9') return 0;
    return 1;
}

int gp_add(struct gp_table *t, const char *name, const char *value) {
    if (t->count >= GP_MAX_ITEMS || strlen(name) >= GP_NAME_MAX || strlen(value) >= GP_VALUE_MAX) return -1;
    if (gp_name_denied(name)) return -1;
    struct gp_item *it = &t->items[t->count++];
    snprintf(it->name, sizeof(it->name), "%s", name);
    snprintf(it->value, sizeof(it->value), "%s", value);
    return 0;
}

/* name pattern with one %s filled by each partition, plus the plain name */
static int add_all(struct gp_table *t, const char *plain, const char *part_fmt, const char *value) {
    char n[GP_NAME_MAX];
    if (gp_add(t, plain, value)) return -1;
    for (int i = 0; i < NPARTS; i++) {
        snprintf(n, sizeof(n), part_fmt, PARTS[i]);
        if (gp_add(t, n, value)) return -1;
    }
    return 0;
}

/* "brand/product/device:release/id/incremental:user/release-keys" -> its parts; 0 ok */
struct fp { char brand[GP_VALUE_MAX], product[GP_VALUE_MAX], device[GP_VALUE_MAX], release[GP_VALUE_MAX],
            id[GP_VALUE_MAX], incremental[GP_VALUE_MAX], type[GP_VALUE_MAX], tags[GP_VALUE_MAX]; };

static int split(const char *s, char sep, int want, char out[][GP_VALUE_MAX]) {
    int k = 0;
    const char *start = s;
    for (const char *p = s;; p++) {
        if (*p == sep || *p == 0) {
            size_t n = (size_t)(p - start);
            if (k >= want || n == 0 || n >= GP_VALUE_MAX) return -1;
            memcpy(out[k], start, n);
            out[k][n] = 0;
            k++;
            if (*p == 0) break;
            start = p + 1;
        }
    }
    return k == want ? 0 : -1;
}

static int parse_fp(const char *v, struct fp *f) {
    char colon[3][GP_VALUE_MAX], a[3][GP_VALUE_MAX], b[3][GP_VALUE_MAX], c[2][GP_VALUE_MAX];
    if (strchr(v, ' ')) return -1;
    if (split(v, ':', 3, colon)) return -1;
    if (split(colon[0], '/', 3, a) || split(colon[1], '/', 3, b) || split(colon[2], '/', 2, c)) return -1;
    memcpy(f->brand, a[0], GP_VALUE_MAX);
    memcpy(f->product, a[1], GP_VALUE_MAX);
    memcpy(f->device, a[2], GP_VALUE_MAX);
    memcpy(f->release, b[0], GP_VALUE_MAX);
    memcpy(f->id, b[1], GP_VALUE_MAX);
    memcpy(f->incremental, b[2], GP_VALUE_MAX);
    memcpy(f->type, c[0], GP_VALUE_MAX);
    memcpy(f->tags, c[1], GP_VALUE_MAX);
    return 0;
}

static int patch_date(const char *v) {
    return strlen(v) == 10 && v[4] == '-' && v[7] == '-' && digits((char[]){v[0], v[1], v[2], v[3], 0}, 4, 4) &&
           digits((char[]){v[5], v[6], 0}, 2, 2) && digits((char[]){v[8], v[9], 0}, 2, 2);
}

static int proc_index(const char *s, size_t n) {
    for (int i = 0; i < GP_NPROC; i++)
        if (strlen(GP_PROCS[i]) == n && !memcmp(GP_PROCS[i], s, n)) return i;
    return -1;
}

/* "a,b" -> bit mask of GP_PROCS; 0 when a name is not in GP_PROCS, is named twice or a part is empty */
static unsigned parse_procs(const char *v) {
    unsigned mask = 0;
    const char *start = v;
    for (const char *p = v;; p++) {
        if (*p == ',' || *p == 0) {
            int i = proc_index(start, (size_t)(p - start));
            if (i < 0 || (mask & (1u << i))) return 0;
            mask |= 1u << i;
            if (*p == 0) break;
            start = p + 1;
        }
    }
    return mask;
}

int gp_parse(const char *text, size_t len, struct gp_table *t, char *err, size_t errlen) {
    char val[K_COUNT][LIST_MAX];
    int seen[K_COUNT] = {0};
    t->serial = 0;
    t->procs = 0;
    t->count = 0;
    if (!text || len == 0) return fail(t, err, errlen, "empty");
    if (len > GP_FILE_MAX) return fail(t, err, errlen, "file over %d bytes", GP_FILE_MAX);
    size_t i = 0;
    int lineno = 0;
    while (i < len) {
        char line[GP_NAME_MAX + LIST_MAX];
        size_t n = 0;
        lineno++;
        while (i < len && text[i] != '\n') {
            if (text[i] == 0) return fail(t, err, errlen, "line %d: NUL byte", lineno);
            if (n + 1 >= sizeof(line)) return fail(t, err, errlen, "line %d: too long", lineno);
            line[n++] = text[i++];
        }
        i++; /* the '\n' */
        if (n && line[n - 1] == '\r') n--;
        line[n] = 0;
        if (n == 0 || line[0] == '#') continue;
        char *eq = strchr(line, '=');
        if (!eq) return fail(t, err, errlen, "line %d: no '='", lineno);
        *eq = 0;
        int k = -1;
        for (int j = 0; j < K_COUNT; j++)
            if (!strcmp(line, KEYS[j])) k = j;
        if (k < 0) return fail(t, err, errlen, "line %d: unknown key '%s'", lineno, line);
        if (seen[k]) return fail(t, err, errlen, "line %d: '%s' twice", lineno, line);
        if (!printable(eq + 1, k == K_PROCESSES ? LIST_MAX : GP_VALUE_MAX))
            return fail(t, err, errlen, "line %d: bad value for %s", lineno, line);
        seen[k] = 1;
        snprintf(val[k], LIST_MAX, "%s", eq + 1);
    }
    if (!seen[K_SERIAL] || !digits(val[K_SERIAL], 1, 9) || atol(val[K_SERIAL]) < 1)
        return fail(t, err, errlen, "serial missing or not 1..999999999");
    if (!seen[K_FINGERPRINT] && (seen[K_MANUFACTURER] || seen[K_MODEL] || seen[K_SECURITY_PATCH] ||
                                 seen[K_INITIAL_SDK] || seen[K_PROCESSES]))
        return fail(t, err, errlen, "identity fields without FINGERPRINT");
    if (seen[K_FINGERPRINT] && !seen[K_PROCESSES]) return fail(t, err, errlen, "FINGERPRINT without PROCESSES");
    if (seen[K_SECURITY_PATCH] && !patch_date(val[K_SECURITY_PATCH]))
        return fail(t, err, errlen, "SECURITY_PATCH is not YYYY-MM-DD");
    if (seen[K_INITIAL_SDK] && (!digits(val[K_INITIAL_SDK], 2, 2) || atoi(val[K_INITIAL_SDK]) < 21))
        return fail(t, err, errlen, "DEVICE_INITIAL_SDK_INT is not 21..99");
    unsigned procs = 0;
    if (seen[K_PROCESSES] && !(procs = parse_procs(val[K_PROCESSES])))
        return fail(t, err, errlen, "PROCESSES names a process twice or one outside the allowed four");
    if (seen[K_FINGERPRINT]) {
        struct fp f;
        const char *v = val[K_FINGERPRINT];
        if (parse_fp(v, &f)) return fail(t, err, errlen, "FINGERPRINT is not brand/product/device:release/id/inc:type/tags");
        if (strcmp(f.type, "user") || strcmp(f.tags, "release-keys"))
            return fail(t, err, errlen, "FINGERPRINT is not user/release-keys");
        if (add_all(t, "ro.build.fingerprint", "ro.%s.build.fingerprint", v) ||
            add_all(t, "ro.build.id", "ro.%s.build.id", f.id) ||
            add_all(t, "ro.build.version.incremental", "ro.%s.build.version.incremental", f.incremental) ||
            add_all(t, "ro.build.type", "ro.%s.build.type", f.type) ||
            add_all(t, "ro.build.tags", "ro.%s.build.tags", f.tags) ||
            add_all(t, "ro.product.brand", "ro.product.%s.brand", f.brand) ||
            add_all(t, "ro.product.name", "ro.product.%s.name", f.product) ||
            add_all(t, "ro.product.device", "ro.product.%s.device", f.device) ||
            gp_add(t, "ro.build.version.release", f.release) ||
            (seen[K_MANUFACTURER] &&
             add_all(t, "ro.product.manufacturer", "ro.product.%s.manufacturer", val[K_MANUFACTURER])) ||
            (seen[K_MODEL] && add_all(t, "ro.product.model", "ro.product.%s.model", val[K_MODEL])) ||
            (seen[K_SECURITY_PATCH] && gp_add(t, "ro.build.version.security_patch", val[K_SECURITY_PATCH])) ||
            (seen[K_INITIAL_SDK] && gp_add(t, "ro.product.first_api_level", val[K_INITIAL_SDK])))
            return fail(t, err, errlen, "property table overflow");
    }
    t->serial = atol(val[K_SERIAL]);
    t->procs = procs;
    if (err && errlen) err[0] = 0;
    return 0;
}

int gp_pick(const char *sys, size_t syslen, const char *data, size_t datalen, struct gp_table *t) {
    struct gp_table *d = malloc(sizeof(*d));
    char e[96];
    int from = 0;
    if (!d) {
        t->serial = 0;
        t->procs = 0;
        t->count = 0;
        return 0;
    }
    int sok = gp_parse(sys, syslen, t, e, sizeof(e)) == 0;
    int dok = gp_parse(data, datalen, d, e, sizeof(e)) == 0;
    if (dok && (!sok || d->serial > t->serial)) {
        memcpy(t, d, sizeof(*t));
        from = 'd';
    } else if (sok) {
        from = 's';
    }
    free(d);
    return from;
}

const char *gp_lookup(const struct gp_table *t, const char *name) {
    if (!t || !name) return NULL;
    for (int i = 0; i < t->count; i++)
        if (!strcmp(t->items[i].name, name)) return t->items[i].value;
    return NULL;
}

int gp_proc_of_cmdline(const char *cmdline, size_t len) {
    static const char nice[] = "--nice-name=";
    size_t i = 0;
    while (i < len) {
        const char *arg = cmdline + i;
        size_t n = strnlen(arg, len - i);
        int p = -1;
        if (i == 0) p = proc_index(arg, n); /* a forked process: argv[0] is its name */
        else if (n > sizeof(nice) - 1 && !memcmp(arg, nice, sizeof(nice) - 1))
            p = proc_index(arg + sizeof(nice) - 1, n - (sizeof(nice) - 1)); /* zygote's wrap command line */
        if (p >= 0) return p;
        i += n + 1;
    }
    return -1;
}

int gp_extras(struct gp_table *t, int proc) {
    if (proc != GP_DROIDGUARD) return 0;
    return gp_add(t, "init.svc.adbd", "stopped") || gp_add(t, "sys.usb.state", "mtp") ||
                   gp_add(t, "ro.board.first_api_level", "32")
               ? -1
               : 0;
}

int gp_helper_on(const char *sw, const char *gapps, const char *gapps_old) {
    if (sw && !strcmp(sw, "0")) return 0;
    if (gapps && gapps[0]) return !strcmp(gapps, "builtin") || (!strncmp(gapps, "mounted:", 8) && gapps[8] != 0);
    return gapps_old && (!strcmp(gapps_old, "ok") || !strcmp(gapps_old, "skip"));
}

void gp_wrap_plan(const struct gp_table *t, int on, const char *out[GP_NPROC]) {
    for (int i = 0; i < GP_NPROC; i++)
        out[i] = on && t && t->count > 0 && (t->procs & (1u << i)) ? GP_WRAP : "";
}
