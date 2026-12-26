/* SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0 */
/* Host checks of the Google sign-in helper: data file, property table, processes and init rules (IdentityTest). */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "../src/gmsprops_checkin.h"
#include "../src/gmsprops_conf.h"

static int checks, fails;

#define CHECK(what, cond)                                   \
    do {                                                    \
        checks++;                                           \
        if (!(cond)) {                                      \
            fails++;                                        \
            printf("FAIL %s (line %d)\n", what, __LINE__);  \
        }                                                   \
    } while (0)

static const char *FP = "google/bluejay_beta/bluejay:CANARY/ZP11.261016.008/16754936:user/release-keys";
#define DG "com.google.android.gms.unstable"
#define VENDING "com.android.vending"
#define GMS "com.google.android.gms"
#define PERSISTENT "com.google.android.gms.persistent"
#define F1 "serial=1\nFINGERPRINT=google/a/b:14/X/1:user/release-keys\nPROCESSES=" DG "\n"

static int parse(const char *s, struct gp_table *t, char *err) { return gp_parse(s, strlen(s), t, err, 128); }

static void eqs(const char *what, const char *want, const char *got) {
    checks++;
    if (!got || strcmp(want, got)) {
        fails++;
        printf("FAIL %s: want '%s', got '%s'\n", what, want, got ? got : "(null)");
    }
}

static void refused(const char *what, const char *text) {
    static struct gp_table t;
    char err[128];
    int rc = parse(text, &t, err);
    checks++;
    if (rc == 0 || t.count != 0 || t.serial != 0 || t.procs != 0) {
        fails++;
        printf("FAIL refuse %s: rc %d count %d\n", what, rc, t.count);
    }
}

static int procs_of(const char *list) {
    static struct gp_table t;
    char buf[512], err[128];
    snprintf(buf, sizeof(buf), "serial=1\nFINGERPRINT=google/a/b:14/X/1:user/release-keys\nPROCESSES=%s\n", list);
    return parse(buf, &t, err) ? -1 : (int)t.procs;
}

static int proc_of(const char *cmd, size_t len) { return gp_proc_of_cmdline(cmd, len); }

static int due(int on, const char *status, long long expiry, const char *last, int boot_done, long long expired_done) {
    struct gp_ci c = {on, status, expiry, 1000000, "I", last, boot_done, expired_done};
    return gp_checkin_due(&c);
}

/* the check-in after boot (gmsprops_checkin.h) */
static void checkin_tests(void) {
    const long long now = 1000000;
    /* only while the check-in process has the identity */
    CHECK("off: blocked", due(0, "3", 0, "I", 0, 0) == GP_CI_NO);
    CHECK("off: never checked in", due(0, "1", 0, "", 0, 0) == GP_CI_NO);
    CHECK("off: expired", due(0, "1", now - 1, "I", 0, 0) == GP_CI_NO);
    /* the normal boot: allowed, not expired, checked in with this identity before */
    CHECK("allowed", due(1, "1", now + 1, "I", 0, 0) == GP_CI_NO);
    CHECK("allowed without expiry", due(1, "1", 0, "I", 0, 0) == GP_CI_NO);
    CHECK("allowed without expiry, after an expiry re-run", due(1, "1", 0, "I", 0, now - 5) == GP_CI_NO);
    CHECK("allowed without expiry, no marker", due(1, "1", 0, "", 0, 0) == GP_CI_IDENTITY);
    /* not allowed or missing: once per boot */
    CHECK("blocked", due(1, "3", 0, "I", 0, 0) == GP_CI_STATUS);
    CHECK("allowed until expiry (2) is not 1", due(1, "2", now + 1, "I", 0, 0) == GP_CI_STATUS);
    CHECK("missing", due(1, "", 0, "I", 0, 0) == GP_CI_STATUS);
    CHECK("not readable", due(1, NULL, 0, "I", 0, 0) == GP_CI_STATUS);
    CHECK("11 is not 1", due(1, "11", 0, "I", 0, 0) == GP_CI_STATUS);
    CHECK("blocked, boot done", due(1, "3", 0, "I", 1, 0) == GP_CI_NO);
    CHECK("missing, boot done", due(1, "", 0, "I", 1, 0) == GP_CI_NO);
    /* the first boot after an update from an image without the helper, or a new print */
    CHECK("no marker, allowed", due(1, "1", now + 1, "", 0, 0) == GP_CI_IDENTITY);
    CHECK("no marker file", due(1, "1", now + 1, NULL, 0, 0) == GP_CI_IDENTITY);
    CHECK("other identity", due(1, "1", now + 1, "J", 0, 0) == GP_CI_IDENTITY);
    CHECK("identity prefix", due(1, "1", now + 1, "I2", 0, 0) == GP_CI_IDENTITY);
    CHECK("no marker, blocked", due(1, "3", 0, "", 0, 0) == GP_CI_IDENTITY);
    CHECK("no marker, boot done", due(1, "1", now + 1, "", 1, 0) == GP_CI_NO);
    {
        struct gp_ci c = {1, "1", now + 1, now, NULL, "I", 0, 0};
        CHECK("no identity", gp_checkin_due(&c) == GP_CI_IDENTITY);
    }
    /* an allowed verdict that expired: again, once per expiry, also after this boot's check-in */
    CHECK("expired now", due(1, "1", now, "I", 0, 0) == GP_CI_EXPIRED);
    CHECK("expired before", due(1, "1", now - 1, "I", 0, 0) == GP_CI_EXPIRED);
    CHECK("expires later", due(1, "1", now + 1, "I", 0, 0) == GP_CI_NO);
    CHECK("expired, boot done", due(1, "1", now - 1, "I", 1, 0) == GP_CI_EXPIRED);
    CHECK("expired, already asked", due(1, "1", now - 1, "I", 1, now - 1) == GP_CI_NO);
    CHECK("expired, asked for an older expiry", due(1, "1", now - 1, "I", 1, now - 2) == GP_CI_EXPIRED);
    CHECK("expired first, then identity", due(1, "1", now - 1, "", 0, 0) == GP_CI_EXPIRED);
    CHECK("blocked with an old expiry", due(1, "3", now - 1, "I", 0, 0) == GP_CI_STATUS);
    CHECK("blocked with an old expiry, boot done", due(1, "3", now - 1, "I", 1, 0) == GP_CI_NO);
    eqs("reason identity", "no check-in with this identity yet", gp_ci_reason(GP_CI_IDENTITY));
    eqs("reason status", "not allowed", gp_ci_reason(GP_CI_STATUS));
    eqs("reason expired", "allowed status expired", gp_ci_reason(GP_CI_EXPIRED));
    eqs("reason none", "not needed", gp_ci_reason(GP_CI_NO));

    /* the read schedule: just after a future expiry of an allowed verdict, else every six hours */
    CHECK("grace is 5 min", GP_EXPIRY_GRACE_MS == 300000LL);
    CHECK("reread is 6 h", GP_REREAD_MS == 21600000LL);
    CHECK("next: after expiry", gp_next_read_ms("1", now + 10, now) == now + 10 + GP_EXPIRY_GRACE_MS);
    CHECK("next: expiry now", gp_next_read_ms("1", now, now) == now + GP_REREAD_MS);
    CHECK("next: expired", gp_next_read_ms("1", now - 10, now) == now + GP_REREAD_MS);
    CHECK("next: no expiry", gp_next_read_ms("1", 0, now) == now + GP_REREAD_MS);
    CHECK("next: blocked", gp_next_read_ms("3", now + 10, now) == now + GP_REREAD_MS);
    CHECK("next: not readable", gp_next_read_ms(NULL, now + 10, now) == now + GP_REREAD_MS);

    /* the identity the marker keeps: serial, processes and print; nothing for a table that changes nothing */
    {
        static struct gp_table t;
        char buf[512], err[128], id[GP_ID_MAX];
        snprintf(buf, sizeof(buf), "serial=2\nFINGERPRINT=%s\nPROCESSES=%s\n", FP, DG "," VENDING "," GMS "," PERSISTENT);
        CHECK("identity file", parse(buf, &t, err) == 0);
        gp_identity(&t, id, sizeof(id));
        snprintf(buf, sizeof(buf), "serial 2 procs 15 %s", FP);
        eqs("identity", buf, id);
        CHECK("identity fits", strlen(id) < GP_ID_MAX - 1);
        char small[8];
        gp_identity(&t, small, sizeof(small));
        eqs("identity cut", "serial ", small);
        snprintf(buf, sizeof(buf), "serial=2\nFINGERPRINT=%s\nPROCESSES=%s\n", FP, DG "," VENDING);
        parse(buf, &t, err);
        gp_identity(&t, id, sizeof(id));
        snprintf(buf, sizeof(buf), "serial 2 procs 3 %s", FP);
        eqs("identity knows the processes", buf, id);
        parse("serial=3\n", &t, err);
        gp_identity(&t, id, sizeof(id));
        eqs("identity of an inert table", "", id);
        gp_identity(NULL, id, sizeof(id));
        eqs("identity of no table", "", id);
    }

    /* the sqlite3 output and Checkin.xml */
    {
        static const char out[] = "uncertified_status=1\r\nuncertified_status_expiration_time_ms=1794776060000\n";
        static const char only_exp[] = "uncertified_status_expiration_time_ms=1794776060000\n";
        char v[16];
        CHECK("kv status", gp_kv(out, strlen(out), "uncertified_status", v, sizeof(v)) == 0);
        eqs("kv status value", "1", v);
        CHECK("kv expiry", gp_kv(out, strlen(out), "uncertified_status_expiration_time_ms", v, sizeof(v)) == 0);
        eqs("kv expiry value", "1794776060000", v);
        CHECK("kv: a longer key is not the key", gp_kv(only_exp, strlen(only_exp), "uncertified_status", v, sizeof(v)) == -1);
        CHECK("kv: a key with a suffix", gp_kv("uncertified_status_x=7\n", 23, "uncertified_status", v, sizeof(v)) == -1);
        {
            static const char later[] = "uncertified_status_expiration_time_ms=17\nuncertified_status=3\n";
            CHECK("kv: the key after a longer one", gp_kv(later, strlen(later), "uncertified_status", v, sizeof(v)) == 0);
            eqs("kv: the key after a longer one, value", "3", v);
        }
        CHECK("kv: missing", gp_kv("android_id=5\n", 13, "uncertified_status", v, sizeof(v)) == -1);
        CHECK("kv: too long", gp_kv(out, strlen(out), "uncertified_status_expiration_time_ms", v, 13) == -1);
        CHECK("kv: empty value", gp_kv("uncertified_status=\n", 20, "uncertified_status", v, sizeof(v)) == 0 && !v[0]);
        CHECK("kv: no newline at the end", gp_kv("a=1\nuncertified_status=3", 24, "uncertified_status", v, sizeof(v)) == 0);
        eqs("kv: last line", "3", v);
        CHECK("kv: within len", gp_kv(out, 10, "uncertified_status", v, sizeof(v)) == -1);
        CHECK("ms", gp_ms("1794776060000") == 1794776060000LL);
        CHECK("ms 18 digits", gp_ms("999999999999999999") == 999999999999999999LL);
        CHECK("ms 19 digits", gp_ms("1000000000000000000") == 0);
        CHECK("ms empty", gp_ms("") == 0 && gp_ms(NULL) == 0);
        CHECK("ms letters", gp_ms("12a") == 0 && gp_ms("-5") == 0 && gp_ms(" 5") == 0);
        static const char xml[] =
            "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
            "    <long name=\"CheckinInterval_IntervalSeconds\" value=\"40212\" />\n"
            "    <long name=\"CheckinService_lastCheckinSuccessTimeOld\" value=\"5\" />\n"
            "    <long name=\"CheckinService_lastCheckinSuccessTime\" value=\"1794686062625\" />\n"
            "    <long name=\"CheckinTask_bookmark\" value=\"0\" />\n"
            "    <string name=\"CheckinService_lastCheckinSuccessTime2\">7</string>\n</map>\n";
        CHECK("xml last check-in", gp_xml_long(xml, strlen(xml), "CheckinService_lastCheckinSuccessTime") == 1794686062625LL);
        CHECK("xml zero", gp_xml_long(xml, strlen(xml), "CheckinTask_bookmark") == 0);
        CHECK("xml prefix name", gp_xml_long(xml, strlen(xml), "CheckinService_lastCheckin") == -1);
        CHECK("xml missing", gp_xml_long(xml, strlen(xml), "CheckinService_lastCheckinSuccessTime2") == -1);
        CHECK("xml within len", gp_xml_long(xml, strstr(xml, "1794686062625") - xml + 4, "CheckinService_lastCheckinSuccessTime") == -1);
        CHECK("xml not digits", gp_xml_long("<long name=\"a\" value=\"1x\" />", 27, "a") == -1);
        CHECK("xml empty value", gp_xml_long("<long name=\"a\" value=\"\" />", 25, "a") == -1);
        CHECK("xml empty", gp_xml_long("", 0, "a") == -1);
    }
}

int main(void) {
    static struct gp_table t;
    char err[128], buf[GP_FILE_MAX * 2];

    /* a full file (a PlayIntegrityFix pif.prop + serial + PROCESSES): every identity property and its copies */
    snprintf(buf, sizeof(buf),
             "# comment\r\nserial=7\r\nFINGERPRINT=%s\nMANUFACTURER=Google\nMODEL=Pixel 6a\n\nSECURITY_PATCH=2026-11-05\n"
             "DEVICE_INITIAL_SDK_INT=32\nPROCESSES=" DG "," VENDING "\n", FP);
    CHECK("full file parses", parse(buf, &t, err) == 0);
    CHECK("serial", t.serial == 7);
    CHECK("processes", t.procs == 3u);
    CHECK("item count", t.count == 63);
    eqs("fingerprint", FP, gp_lookup(&t, "ro.build.fingerprint"));
    eqs("vendor fingerprint", FP, gp_lookup(&t, "ro.vendor.build.fingerprint"));
    eqs("system_ext fingerprint", FP, gp_lookup(&t, "ro.system_ext.build.fingerprint"));
    eqs("build id", "ZP11.261016.008", gp_lookup(&t, "ro.build.id"));
    eqs("incremental", "16754936", gp_lookup(&t, "ro.build.version.incremental"));
    eqs("release (Build.VERSION.RELEASE as PlayIntegrityFix sets it)", "CANARY",
        gp_lookup(&t, "ro.build.version.release"));
    eqs("type", "user", gp_lookup(&t, "ro.build.type"));
    eqs("odm tags", "release-keys", gp_lookup(&t, "ro.odm.build.tags"));
    eqs("brand", "google", gp_lookup(&t, "ro.product.brand"));
    eqs("product name", "bluejay_beta", gp_lookup(&t, "ro.product.name"));
    eqs("product device", "bluejay", gp_lookup(&t, "ro.product.product.device"));
    eqs("model with space", "Pixel 6a", gp_lookup(&t, "ro.product.model"));
    eqs("vendor model", "Pixel 6a", gp_lookup(&t, "ro.product.vendor.model"));
    eqs("manufacturer", "Google", gp_lookup(&t, "ro.product.manufacturer"));
    eqs("security patch", "2026-11-05", gp_lookup(&t, "ro.build.version.security_patch"));
    eqs("first api level", "32", gp_lookup(&t, "ro.product.first_api_level"));
    CHECK("no sdk change", gp_lookup(&t, "ro.build.version.sdk") == NULL);
    CHECK("no vendor patch change", gp_lookup(&t, "ro.vendor.build.security_patch") == NULL);
    CHECK("no adb in the identity", gp_lookup(&t, "init.svc.adbd") == NULL && gp_lookup(&t, "sys.usb.state") == NULL);
    CHECK("no board api in the identity", gp_lookup(&t, "ro.board.first_api_level") == NULL);

    /* nothing the table makes is a denied name; denied names are never answered */
    for (int i = 0; i < t.count; i++) CHECK(t.items[i].name, !gp_name_denied(t.items[i].name));
    static const char *const sensitive[] = {
        "ro.boot.verifiedbootstate", "ro.boot.flash.locked", "ro.boot.vbmeta.device_state", "ro.boot.veritymode",
        "ro.boot.warranty_bit", "ro.warranty_bit", "ro.debuggable", "ro.secure", "ro.adb.secure",
        "ro.oem_unlock_supported", "sys.oem_unlock_allowed", "ro.crypto.state", "ro.serialno", "ro.boot.serialno",
        "ro.build.selinux", "ro.boot.selinux", "ro.hardware.keystore", "ro.hardware.keymint", "ro.boot.bootloader",
        "ro.bootimage.build.fingerprint", "ro.bootloader", "ro.build.version.sdk", "ro.system.build.version.sdk",
        "ro.hardware.drm", "ro.com.widevine.cachesize", "ro.product.attestation.brand"};
    for (size_t i = 0; i < sizeof(sensitive) / sizeof(*sensitive); i++) {
        CHECK(sensitive[i], gp_name_denied(sensitive[i]));
        CHECK(sensitive[i], gp_lookup(&t, sensitive[i]) == NULL);
    }

    /* PlayIntegrityFix's spoofProps extras: DroidGuard only, exactly three */
    {
        static struct gp_table x;
        memcpy(&x, &t, sizeof(x));
        CHECK("vending: no extras", gp_extras(&x, 1) == 0 && x.count == 63);
        CHECK("gms: no extras", gp_extras(&x, 2) == 0 && gp_extras(&x, 3) == 0 && x.count == 63);
        CHECK("not a listed process: no extras", gp_extras(&x, -1) == 0 && x.count == 63);
        CHECK("droidguard extras", gp_extras(&x, GP_DROIDGUARD) == 0 && x.count == 66);
        eqs("adbd stopped", "stopped", gp_lookup(&x, "init.svc.adbd"));
        eqs("usb mtp", "mtp", gp_lookup(&x, "sys.usb.state"));
        eqs("board first api", "32", gp_lookup(&x, "ro.board.first_api_level"));
        CHECK("usb config untouched", gp_lookup(&x, "sys.usb.config") == NULL);
        CHECK("adb secure untouched", gp_lookup(&x, "ro.adb.secure") == NULL);
        x.count = GP_MAX_ITEMS - 1;
        CHECK("extras on a full table", gp_extras(&x, GP_DROIDGUARD) == -1);
    }

    /* the table itself refuses a denied name, whoever asks */
    {
        static struct gp_table x;
        CHECK("add ok", gp_add(&x, "ro.product.model", "m") == 0 && x.count == 1);
        CHECK("add denied", gp_add(&x, "ro.boot.verifiedbootstate", "green") == -1 && x.count == 1);
        CHECK("add sdk denied", gp_add(&x, "ro.build.version.sdk", "32") == -1 && x.count == 1);
        CHECK("add long name", gp_add(&x, "ro.product.aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "m") == -1);
        char v92[100];
        memset(v92, 'm', 92);
        v92[92] = 0;
        CHECK("add 92-byte value", gp_add(&x, "ro.product.model", v92) == -1 && x.count == 1);
        CHECK("add 91-byte value", gp_add(&x, "ro.product.model", v92 + 1) == 0 && x.count == 2);
    }
    {
        /* PROCESSES may be longer than a property value, but not without a bound */
        char f[400], list[300];
        snprintf(list, sizeof(list), "%s", DG "," VENDING "," GMS "," PERSISTENT);
        snprintf(f, sizeof(f), "serial=1\nFINGERPRINT=google/a/b:14/X/1:user/release-keys\nPROCESSES=%s\n", list);
        CHECK("all four fit", parse(f, &t, err) == 0 && t.procs == 15u);
        snprintf(f, sizeof(f), "serial=1\nFINGERPRINT=google/a/b:14/X/1:user/release-keys\nPROCESSES=%s%0*d\n", DG ",",
                 160, 0);
        refused("160-byte list", f);
    }

    /* serial only: valid, changes nothing, no process */
    CHECK("serial only parses", parse("serial=1\n", &t, err) == 0 && t.count == 0 && t.serial == 1 && t.procs == 0);

    /* PROCESSES: the allowed four only, each once */
    CHECK("dg", procs_of(DG) == 1);
    CHECK("vending", procs_of(VENDING) == 2);
    CHECK("check-in", procs_of(GMS) == 4);
    CHECK("sign-in", procs_of(PERSISTENT) == 8);
    CHECK("all four", procs_of(DG "," VENDING "," GMS "," PERSISTENT) == 15);
    CHECK("order free", procs_of(PERSISTENT "," DG) == 9);
    CHECK("netflix", procs_of(DG ",com.netflix.ninja") == -1);
    CHECK("widevine", procs_of("android.hardware.drm") == -1);
    CHECK("gms ui", procs_of("com.google.android.gms.ui") == -1);
    CHECK("prefix", procs_of("com.google.android.gms.unstable2") == -1);
    CHECK("short", procs_of("com.google.android") == -1);
    CHECK("twice", procs_of(DG "," DG) == -1);
    CHECK("empty part", procs_of(DG ",," VENDING) == -1);
    CHECK("trailing comma", procs_of(DG ",") == -1);
    CHECK("leading comma", procs_of("," DG) == -1);
    CHECK("space", procs_of(DG ", " VENDING) == -1);

    /* refused files */
    refused("empty", "");
    refused("no serial", "FINGERPRINT=google/a/b:14/X/1:user/release-keys\nPROCESSES=" DG "\n");
    refused("serial 0", "serial=0\n");
    refused("serial letters", "serial=1a\n");
    refused("serial too long", "serial=1234567890\n");
    refused("unknown key", "serial=1\nspoofProvider=1\n");
    refused("pif option", F1 "spoofVendingSdk=true\n");
    refused("boot state key", "serial=1\nro.boot.verifiedbootstate=green\n");
    refused("lower case key", "serial=1\nfingerprint=google/a/b:14/X/1:user/release-keys\n");
    refused("duplicate", "serial=1\nserial=2\n");
    refused("duplicate processes", F1 "PROCESSES=" VENDING "\n");
    refused("no equals", "serial=1\nFINGERPRINT\n");
    refused("fingerprint without processes", "serial=1\nFINGERPRINT=google/a/b:14/X/1:user/release-keys\n");
    refused("processes without fingerprint", "serial=1\nPROCESSES=" DG "\n");
    refused("bad process", "serial=1\nFINGERPRINT=google/a/b:14/X/1:user/release-keys\nPROCESSES=com.netflix.ninja\n");
    refused("userdebug", "serial=1\nFINGERPRINT=google/a/b:14/X/1:userdebug/release-keys\nPROCESSES=" DG "\n");
    refused("test-keys", "serial=1\nFINGERPRINT=google/a/b:14/X/1:user/test-keys\nPROCESSES=" DG "\n");
    refused("short fingerprint", "serial=1\nFINGERPRINT=google/a:14/X/1:user/release-keys\nPROCESSES=" DG "\n");
    refused("empty part", "serial=1\nFINGERPRINT=google//b:14/X/1:user/release-keys\nPROCESSES=" DG "\n");
    refused("empty release", "serial=1\nFINGERPRINT=google/a/b:/X/1:user/release-keys\nPROCESSES=" DG "\n");
    refused("extra colon", "serial=1\nFINGERPRINT=google/a/b:14/X/1:user/release-keys:x\nPROCESSES=" DG "\n");
    refused("space in fingerprint", "serial=1\nFINGERPRINT=google/a/b:14/X 1/1:user/release-keys\nPROCESSES=" DG "\n");
    refused("model without fingerprint", "serial=1\nMODEL=Pixel 6a\n");
    refused("leading space", F1 "MODEL= Pixel\n");
    refused("non ascii", F1 "MODEL=Pix\xc3\xa9l\n");
    refused("bad patch", F1 "SECURITY_PATCH=2024-9-05\n");
    refused("sdk 20", F1 "DEVICE_INITIAL_SDK_INT=20\n");
    refused("sdk 100", F1 "DEVICE_INITIAL_SDK_INT=100\n");
    refused("old key name", F1 "FIRST_API_LEVEL=32\n");
    {
        char nul[] = "serial=1\nMODEL=a\0b\n";
        CHECK("NUL byte refused", gp_parse(nul, sizeof(nul) - 1, &t, err, sizeof(err)) < 0 && t.count == 0);
    }
    {
        /* value length: 91 bytes fit an inline property, 92 do not */
        char v91[100], v92[100], f[400];
        memset(v91, 'm', 91);
        v91[91] = 0;
        memset(v92, 'm', 92);
        v92[92] = 0;
        snprintf(f, sizeof(f), F1 "MODEL=%s\n", v91);
        CHECK("91-byte value accepted", parse(f, &t, err) == 0);
        snprintf(f, sizeof(f), F1 "MODEL=%s\n", v92);
        refused("92-byte value", f);
    }
    {
        static char big[GP_FILE_MAX + 100];
        memset(big, '#', sizeof(big) - 1);
        big[sizeof(big) - 1] = 0;
        memcpy(big, "serial=1\n", 9);
        refused("file over the limit", big);
    }

    /* pick: higher serial wins, /system wins a tie, an invalid file never wins */
    {
        char s[256], d[256];
        snprintf(s, sizeof(s), "serial=5\nFINGERPRINT=%s\nPROCESSES=" DG "\n", FP);
        snprintf(d, sizeof(d), "serial=6\nFINGERPRINT=google/x/y:14/Z/2:user/release-keys\nPROCESSES=" GMS "\n");
        CHECK("data newer wins", gp_pick(s, strlen(s), d, strlen(d), &t) == 'd' && t.serial == 6 && t.procs == 4);
        eqs("data value used", "y", gp_lookup(&t, "ro.product.device"));
        snprintf(d, sizeof(d), "serial=5\nFINGERPRINT=google/x/y:14/Z/2:user/release-keys\nPROCESSES=" GMS "\n");
        CHECK("tie: system", gp_pick(s, strlen(s), d, strlen(d), &t) == 's' && t.procs == 1);
        eqs("system value used", "bluejay", gp_lookup(&t, "ro.product.device"));
        snprintf(d, sizeof(d), "serial=9\nFINGERPRINT=google/x/y:14/Z/2:userdebug/test-keys\nPROCESSES=" GMS "\n");
        CHECK("bad data: system", gp_pick(s, strlen(s), d, strlen(d), &t) == 's' && t.serial == 5);
        snprintf(d, sizeof(d), "serial=3\nFINGERPRINT=google/x/y:14/Z/2:user/release-keys\nPROCESSES=" GMS "\n");
        CHECK("older data: system", gp_pick(s, strlen(s), d, strlen(d), &t) == 's');
        CHECK("no system, data", gp_pick("", 0, d, strlen(d), &t) == 'd' && t.serial == 3);
        CHECK("neither", gp_pick("x", 1, "y", 1, &t) == 0 && t.count == 0 && t.serial == 0 && t.procs == 0);
        snprintf(d, sizeof(d), "serial=8\n");
        CHECK("newer inert data turns it off", gp_pick(s, strlen(s), d, strlen(d), &t) == 'd' && t.count == 0);
    }

    /* the process of a command line: the four only, exact names, argv[0] or zygote's --nice-name */
    {
        static const char wrap[] = "/system/bin/app_process32\0/system/bin\0--application\0"
                                   "--nice-name=" DG "\0com.android.internal.os.WrapperInit\0" "42\0" "34\0";
        static const char wrapv[] = "/system/bin/app_process32\0/system/bin\0--application\0--nice-name=" VENDING "\0";
        static const char wrapg[] = "/system/bin/app_process32\0/system/bin\0--application\0--nice-name=" GMS "\0";
        static const char wrapp[] = "/system/bin/app_process32\0/system/bin\0--application\0--nice-name=" PERSISTENT "\0";
        static const char ui[] = "app_process32\0--nice-name=com.google.android.gms.ui\0";
        static const char near[] = "app_process32\0--nice-name=com.google.android.gms.unstable2\0";
        static const char netflix[] = "app_process32\0--nice-name=com.netflix.ninja\0";
        static const char later[] = "/system/bin/sh\0" DG "\0";
        static const char bare[] = "app_process32\0--nice-name=\0";
        static const char zyg[] = DG;
        static const char zygv[] = VENDING "\0\0\0";
        CHECK("wrap dg", proc_of(wrap, sizeof(wrap) - 1) == 0);
        CHECK("wrap vending", proc_of(wrapv, sizeof(wrapv) - 1) == 1);
        CHECK("wrap gms", proc_of(wrapg, sizeof(wrapg) - 1) == 2);
        CHECK("wrap persistent", proc_of(wrapp, sizeof(wrapp) - 1) == 3);
        CHECK("forked dg", proc_of(zyg, sizeof(zyg)) == 0);
        CHECK("forked vending, padded", proc_of(zygv, sizeof(zygv) - 1) == 1);
        CHECK("gms ui", proc_of(ui, sizeof(ui) - 1) == -1);
        CHECK("prefix only", proc_of(near, sizeof(near) - 1) == -1);
        CHECK("netflix", proc_of(netflix, sizeof(netflix) - 1) == -1);
        CHECK("a name as a later argument", proc_of(later, sizeof(later) - 1) == -1);
        CHECK("empty nice name", proc_of(bare, sizeof(bare) - 1) == -1);
        CHECK("empty cmdline", proc_of("", 0) == -1);
    }

    /* on: Google services there and the switch not 0 (unset = on). The shared signal sys.lumen.gapps (every model's
     * add-on reader) decides when set; the old name sys.z9x.gapps only while it is unset (a reader older than it). */
    CHECK("shared: an add-on, unset", gp_helper_on("", "mounted:6", "") == 1);
    CHECK("shared: an add-on, 1", gp_helper_on("1", "mounted:6", "") == 1);
    CHECK("shared: an add-on, 0", gp_helper_on("0", "mounted:6", "") == 0);
    CHECK("shared: the Play 6 add-on", gp_helper_on("", "mounted:5", "") == 1);
    CHECK("shared: mounted without a count", gp_helper_on("", "mounted:", "") == 0);
    CHECK("shared: the Google edition", gp_helper_on("", "builtin", "") == 1);
    CHECK("shared: the Google edition, 0", gp_helper_on("0", "builtin", "") == 0);
    CHECK("shared: no add-on", gp_helper_on("1", "none", "") == 0);
    CHECK("shared: add-on refused", gp_helper_on("1", "bad:size", "") == 0);
    CHECK("shared: add-on off after failed starts", gp_helper_on("1", "off", "") == 0);
    CHECK("shared: the Play 6 mount failed", gp_helper_on("", "mount_failed", "") == 0);
    CHECK("shared: an unknown word", gp_helper_on("", "ok", "") == 0);
    CHECK("shared and old name agree: on", gp_helper_on("", "mounted:6", "ok") == 1);
    CHECK("shared and old name agree: the Google edition", gp_helper_on("", "builtin", "skip") == 1);
    CHECK("shared and old name agree: off", gp_helper_on("", "none", "none") == 0);
    CHECK("the shared signal decides over the old name (off)", gp_helper_on("", "none", "ok") == 0);
    CHECK("the shared signal decides over the old name (on)", gp_helper_on("", "mounted:6", "bad:size") == 1);
    CHECK("old name only: the add-on", gp_helper_on("", "", "ok") == 1);
    CHECK("old name only: the add-on, 0", gp_helper_on("0", "", "ok") == 0);
    CHECK("old name only: the Google edition", gp_helper_on("", "", "skip") == 1);
    CHECK("old name only: no add-on", gp_helper_on("1", "", "none") == 0);
    CHECK("old name only: refused", gp_helper_on("1", "", "bad:size") == 0);
    CHECK("old name only: off after failed starts", gp_helper_on("1", "", "off") == 0);
    CHECK("old name only: a shared word is not an old one", gp_helper_on("", "", "mounted:6") == 0);
    CHECK("nothing set", gp_helper_on("", "", "") == 0);
    CHECK("null props", gp_helper_on(NULL, NULL, NULL) == 0);
    CHECK("null shared, old name ok", gp_helper_on(NULL, NULL, "ok") == 1);

    /* the wrap plan: GP_WRAP for listed processes while on, "" for every other */
    {
        const char *plan[GP_NPROC];
        snprintf(buf, sizeof(buf), "serial=2\nFINGERPRINT=%s\nPROCESSES=" DG "," GMS "\n", FP);
        CHECK("plan file", parse(buf, &t, err) == 0);
        gp_wrap_plan(&t, 1, plan);
        eqs("plan dg", GP_WRAP, plan[0]);
        eqs("plan vending", "", plan[1]);
        eqs("plan gms", GP_WRAP, plan[2]);
        eqs("plan persistent", "", plan[3]);
        gp_wrap_plan(&t, 0, plan);
        for (int i = 0; i < GP_NPROC; i++) eqs("plan off", "", plan[i]);
        parse("serial=3\n", &t, err);
        gp_wrap_plan(&t, 1, plan);
        for (int i = 0; i < GP_NPROC; i++) eqs("plan inert data", "", plan[i]);
        gp_wrap_plan(NULL, 1, plan);
        for (int i = 0; i < GP_NPROC; i++) eqs("plan no table", "", plan[i]);
        {
            static struct gp_table z;
            z.serial = 1;
            z.procs = 15u;
            gp_wrap_plan(&z, 1, plan);
            for (int i = 0; i < GP_NPROC; i++) eqs("plan: processes but no property", "", plan[i]);
        }
        eqs("wrap value", "LD_PRELOAD=liblumen_gmsprops.so", GP_WRAP);
        CHECK("wrap value fits a property", strlen(GP_WRAP) < GP_VALUE_MAX);
    }

    /* the allow-list itself: the four Google processes of GMS 23.48.16, nothing else */
    eqs("proc 0", DG, GP_PROCS[0]);
    eqs("proc 1", VENDING, GP_PROCS[1]);
    eqs("proc 2", GMS, GP_PROCS[2]);
    eqs("proc 3", PERSISTENT, GP_PROCS[3]);
    CHECK("four", GP_NPROC == 4);
    eqs("check-in process", GMS, GP_PROCS[GP_GMS]);

    checkin_tests();

    printf("%d checks, %d failed\n", checks, fails);
    return fails ? 1 : 0;
}
