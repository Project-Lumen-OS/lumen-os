/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* Lumen OS Google sign-in helper: the check-in after boot (lumen_gmsprops checkin, gmsprops_init.c).
 *
 * Google keeps one verdict per device ID in the gservices table: uncertified_status 1 = allowed, 2 = allowed until
 * it expires, 3 = blocked (sign-in shows "Something went wrong"), with uncertified_status_expiration_time_ms. Only a
 * check-in renews it, and the check-in runs in com.google.android.gms, so it sees the identity only when that
 * process is in the wrap plan. GMS checks in on its own about twice a day, so after an update or a block the user
 * would wait hours. The helper therefore asks for ONE check-in after boot, once the network is up, when:
 *   - the identity is on in com.google.android.gms, and
 *   - no check-in the helper asked for has finished with the identity in use (first boot after an update from an
 *     image without the helper, a new print), or the verdict is not 1 (missing included),
 * and one more each time an allowed verdict has expired while the unit runs. It never deletes or writes Google's
 * data: it reads a copy of gservices.db and Checkin.xml, and keeps its own marker file.
 * Pure C, no Android headers: the host tests check exactly what the projector runs. */
#ifndef LUMEN_GMSPROPS_CHECKIN_H
#define LUMEN_GMSPROPS_CHECKIN_H

#include <stddef.h>

#include "gmsprops_conf.h"

#define GP_GMS 2             /* GP_PROCS index of com.google.android.gms, where Google's check-in runs */
#define GP_ID_MAX 160        /* an identity string (gp_identity) */
/* after an allowed verdict expires the helper reads it again this much later (GMS may renew it on its own first) */
#ifndef GP_EXPIRY_GRACE_MS
#define GP_EXPIRY_GRACE_MS (5 * 60 * 1000LL)
#endif
/* without a future expiry the verdict is read again this often (GMS's own check-ins can change it) */
#ifndef GP_REREAD_MS
#define GP_REREAD_MS (6 * 3600 * 1000LL)
#endif

/* why a check-in is due; GP_CI_NO = not now */
enum { GP_CI_NO, GP_CI_IDENTITY, GP_CI_STATUS, GP_CI_EXPIRED };

struct gp_ci {
    int on;                  /* the wrap plan has com.google.android.gms */
    const char *status;      /* uncertified_status, NULL or "" when it is not there or cannot be read */
    long long expiry_ms;     /* uncertified_status_expiration_time_ms, 0 when not there */
    long long now_ms;        /* wall clock */
    const char *identity;    /* gp_identity of the table in use */
    const char *last;        /* identity of the last check-in the helper saw finish (marker), NULL or "" = none */
    int boot_done;           /* this boot already asked for a check-in */
    long long expired_done;  /* the expiry a check-in was already asked for, 0 = none */
};

/* The reason a check-in is due now, GP_CI_NO when not. */
int gp_checkin_due(const struct gp_ci *c);

/* Short English name of a reason for the log. */
const char *gp_ci_reason(int why);

/* When to read the verdict again (wall clock ms): GP_EXPIRY_GRACE_MS after a future expiry of an allowed verdict,
 * else GP_REREAD_MS from now. */
long long gp_next_read_ms(const char *status, long long expiry_ms, long long now_ms);

/* What the check-in process is told: "serial S procs P FINGERPRINT", "" for a table that changes nothing. */
void gp_identity(const struct gp_table *t, char *out, size_t n);

/* The value of a "key=value" line (the sqlite3 query output); 0 found and copied, -1 not there or too long. */
int gp_kv(const char *text, size_t len, const char *key, char *out, size_t outlen);

/* The value of <long name="NAME" value="N" /> in a SharedPreferences file (Checkin.xml), -1 when not there. */
long long gp_xml_long(const char *text, size_t len, const char *name);

/* A millisecond time of 1..18 digits, 0 for anything else. */
long long gp_ms(const char *v);

#endif
