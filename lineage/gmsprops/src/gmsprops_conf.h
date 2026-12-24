/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* Lumen OS Google sign-in helper, the PlayIntegrityFix port: the data file, the property table built from it and
 * the rules of the init helper. Pure C, no Android headers, so the host tests (test/run.sh) check exactly what the
 * projector runs.
 *
 * Data file (key=value lines, '#' comments, every key at most once, nothing else allowed). The identity keys are
 * the ones of PlayIntegrityFix's pif.prop, so a print of its device list drops in unchanged:
 *   serial=12                       required, 1..999999999; the higher serial of /system and /data wins
 *   FINGERPRINT=b/p/d:rel/id/inc:user/release-keys   optional (no FINGERPRINT = the helper changes nothing)
 *   MANUFACTURER=...  MODEL=...     optional, printable ASCII
 *   SECURITY_PATCH=YYYY-MM-DD       optional
 *   DEVICE_INITIAL_SDK_INT=21..99   optional (ro.product.first_api_level)
 *   PROCESSES=name,name             required with FINGERPRINT: which of GP_PROCS get the identity
 * Which properties these become is fixed here (gp_parse, gp_extras), so a data file can never reach boot state,
 * debuggable, keystore or any other property (gp_name_denied, tested) and never a process outside GP_PROCS. */
#ifndef LUMEN_GMSPROPS_CONF_H
#define LUMEN_GMSPROPS_CONF_H

#include <stddef.h>

#define GP_VALUE_MAX 92      /* PROP_VALUE_MAX: a replacement must fit an inline property value */
#define GP_NAME_MAX 64
#define GP_MAX_ITEMS 80
#define GP_FILE_MAX 8192
#define GP_NPROC 4
/* the wrap property value the init helper sets for a listed process (AOSP zygote reads wrap.<process name>) */
#define GP_WRAP "LD_PRELOAD=liblumen_gmsprops.so"
#define GP_DROIDGUARD 0

/* The only processes the helper can ever act in; index i is bit i of gp_table.procs (GMS 23.48.16 manifest):
 *   0 com.google.android.gms.unstable    DroidGuard (Play Integrity, the sign-in's droidguard_results)
 *   1 com.android.vending                Play Store (Integrity API, Play Protect certification)
 *   2 com.google.android.gms             check-in (CheckinService: the per-device uncertified_status)
 *   3 com.google.android.gms.persistent  account sign-in (BaseGetTokenFromAuthCodeOperation sends Build fields) */
extern const char *const GP_PROCS[GP_NPROC];

struct gp_item {
    char name[GP_NAME_MAX];
    char value[GP_VALUE_MAX];
};

struct gp_table {
    long serial;             /* 0 = no valid table */
    unsigned procs;          /* bit i set: GP_PROCS[i] gets the table */
    int count;
    struct gp_item items[GP_MAX_ITEMS];
};

/* Parses one data file. 0 = ok (t filled, t->count may be 0), < 0 = refused (t empty, err says why). The whole
 * file is refused on any unknown key, duplicate, bad value, a fingerprint that is not user/release-keys or a
 * process outside GP_PROCS. */
int gp_parse(const char *text, size_t len, struct gp_table *t, char *err, size_t errlen);

/* The table to use: the valid one with the higher serial; /system wins a tie (it came with the image).
 * Returns 's', 'd' or 0 (neither valid: t is empty). */
int gp_pick(const char *sys, size_t syslen, const char *data, size_t datalen, struct gp_table *t);

/* Replacement value for a property name, NULL when the table does not change it. */
const char *gp_lookup(const struct gp_table *t, const char *name);

/* Adds one replacement (gp_parse and gp_extras use it for every name they make); -1 when the table is full, a part
 * is too long or the name is denied, so even a wrong entry in this file can never reach a denied property. */
int gp_add(struct gp_table *t, const char *name, const char *value);

/* 1 when a property name must never be changed by this helper (boot state, debuggable, keys, serial number ...). */
int gp_name_denied(const char *name);

/* The process of a command line (NUL separated, as /proc/self/cmdline): its index in GP_PROCS, -1 for any other. */
int gp_proc_of_cmdline(const char *cmdline, size_t len);

/* PlayIntegrityFix's spoofProps additions, in DroidGuard only: adbd stopped, USB in mtp, board first API 32.
 * Nothing for any other process. -1 when the table is full. */
int gp_extras(struct gp_table *t, int proc);

/* The Google services properties. GP_GAPPS is the one signal of every model's Google services add-on reader
 * (release/ota/image/lumen_gapps_addon.sh: Z9X, Z9X HB, X50 family, TITAN, RS 20; devices/g0058/image/lumen_gapps.sh: Play 6):
 * mounted:<n> = an add-on is mounted over /system, builtin = the image carries Google services itself, any other word
 * (none, off, mount_failed, bad:<why>) = they are not there. GP_GAPPS_OLD is the Z9X reader's own result (ok, skip =
 * the Google edition), read only while GP_GAPPS is unset: a reader older than the shared signal says it only there. */
#define GP_GAPPS "sys.lumen.gapps"
#define GP_GAPPS_OLD "sys.z9x.gapps"

/* 1 when the helper is on: Google services are there (GP_GAPPS, else GP_GAPPS_OLD) and the switch
 * persist.sys.lumen.gms_compat is not "0" (unset = on). */
int gp_helper_on(const char *sw, const char *gapps, const char *gapps_old);

/* The wrap property value of each GP_PROCS entry: GP_WRAP for a listed process while on and the table changes
 * something, "" otherwise. */
void gp_wrap_plan(const struct gp_table *t, int on, const char *out[GP_NPROC]);

#endif
