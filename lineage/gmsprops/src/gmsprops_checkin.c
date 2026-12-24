/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* Lumen OS Google sign-in helper: when to ask Google for a check-in (see gmsprops_checkin.h). */
#include "gmsprops_checkin.h"

#include <stdio.h>
#include <string.h>

int gp_checkin_due(const struct gp_ci *c) {
    if (!c->on) return GP_CI_NO;
    int allowed = c->status && !strcmp(c->status, "1");
    /* an expired verdict: once per expiry, even after this boot's check-in */
    if (allowed && c->expiry_ms > 0 && c->now_ms >= c->expiry_ms)
        return c->expiry_ms == c->expired_done ? GP_CI_NO : GP_CI_EXPIRED;
    if (c->boot_done) return GP_CI_NO;
    if (!c->last || !c->identity || strcmp(c->last, c->identity)) return GP_CI_IDENTITY;
    return allowed ? GP_CI_NO : GP_CI_STATUS;
}

const char *gp_ci_reason(int why) {
    switch (why) {
    case GP_CI_IDENTITY: return "no check-in with this identity yet";
    case GP_CI_STATUS: return "not allowed";
    case GP_CI_EXPIRED: return "allowed status expired";
    default: return "not needed";
    }
}

long long gp_next_read_ms(const char *status, long long expiry_ms, long long now_ms) {
    if (status && !strcmp(status, "1") && expiry_ms > now_ms) return expiry_ms + GP_EXPIRY_GRACE_MS;
    return now_ms + GP_REREAD_MS;
}

void gp_identity(const struct gp_table *t, char *out, size_t n) {
    const char *fp = t ? gp_lookup(t, "ro.build.fingerprint") : NULL;
    if (!n) return;
    if (!fp) {
        out[0] = 0;
        return;
    }
    snprintf(out, n, "serial %ld procs %u %s", t->serial, t->procs, fp);
}

int gp_kv(const char *text, size_t len, const char *key, char *out, size_t outlen) {
    size_t k = strlen(key), i = 0;
    while (i < len) {
        size_t e = i;
        while (e < len && text[e] != '\n' && text[e] != 0) e++;
        size_t end = e;
        if (end > i && text[end - 1] == '\r') end--;
        if (end - i > k && !memcmp(text + i, key, k) && text[i + k] == '=') {
            size_t v = end - (i + k + 1);
            if (v >= outlen) return -1;
            memcpy(out, text + i + k + 1, v);
            out[v] = 0;
            return 0;
        }
        if (e < len && text[e] == 0) break;
        i = e + 1;
    }
    return -1;
}

long long gp_ms(const char *v) {
    long long r = 0;
    size_t n = v ? strlen(v) : 0;
    if (n == 0 || n > 18) return 0;
    for (size_t i = 0; i < n; i++) {
        if (v[i] < '0' || v[i] > '9') return 0;
        r = r * 10 + (v[i] - '0');
    }
    return r;
}

long long gp_xml_long(const char *text, size_t len, const char *name) {
    char pat[128];
    int pn = snprintf(pat, sizeof(pat), "<long name=\"%s\" value=\"", name);
    if (pn <= 0 || (size_t)pn >= sizeof(pat)) return -1;
    for (size_t i = 0; i + (size_t)pn <= len; i++) {
        if (memcmp(text + i, pat, (size_t)pn)) continue;
        char digits[20];
        size_t j = i + (size_t)pn, d = 0;
        while (j < len && text[j] != '"' && d < sizeof(digits) - 1) digits[d++] = text[j++];
        if (j >= len || text[j] != '"') return -1;
        digits[d] = 0;
        long long v = gp_ms(digits);
        return v > 0 || !strcmp(digits, "0") ? v : -1;
    }
    return -1;
}
