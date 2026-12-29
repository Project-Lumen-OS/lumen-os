// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.privacy;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The one device-wide choice for usage statistics and automatic problem reports: every send that needs it (the
 * statistics ping of lumen-stats StatsClient, each automatic problem report of lumen-report AutoReports and
 * ReportSender) asks {@link #on} right before it goes out.
 *
 * <p>Settings.Global has no compare-and-set (SettingsProvider's call methods get, put, delete or reset one value), so
 * a migration that read "no choice yet" may still write after the user chose. The migration therefore never writes
 * the user's key; each writer has its own keys:
 * <ul>
 * <li>{@code lumen_statistics}: the user's explicit choice, written only by {@link #set}. When it is there it wins.</li>
 * <li>{@code lumen_statistics_checked_<app>}: each app that asks imports its own old stores (lumen_stats/on,
 *     lumen_report/auto, the updater's own file live in the sandbox of the app that wrote them, no app can read
 *     another's) the first time it asks, which every app of {@link #apps} does at boot: "1" no old choice,
 *     {@value #CHOSE_ON} an old explicit on, "0:revocation" an old opt-out (an opt-out in any of the app's stores wins
 *     over an on in another). An old opt-out of any app is also written to {@code lumen_statistics_refused}.</li>
 * <li>{@code lumen_statistics_default}: the migration's record, "1" or "0" (an old explicit on of a listed app, else
 *     the choice carried in from Lumen OS Live, else on), stored once every app of {@link #apps} has its marker.</li>
 * </ul>
 * Without an explicit choice the answer is on only while every fact behind the default holds at the moment of the
 * ask, read again every time (a stored "1" alone is never consent): {@value #APPS_PROP} parses fully (a non-empty
 * comma list of valid package ids, nothing else), every listed package is installed and has its marker "1" or
 * {@value #CHOSE_ON}, the stored default is "1", no app found an old opt-out, and a listed app found an old explicit
 * on or the carried-in choice is not off (the latest explicit choice wins: one made in the installed system came
 * after Lumen OS Live). Anything else is off: a
 * missing, empty or malformed list, a listed package that is not installed or has not imported its stores yet, a
 * refusal anywhere, a setting that cannot be read.
 *
 * <p>An app that is not in the list never sends: {@link #on} is false for it in every state (it only imports its old
 * opt-out). The apps are data, not code: {@value #APPS_PROP}, the consent apps the image installs, which
 * the image build writes (the Projector and the Updater, if the image has them). The wait is bounded:
 * when a listed app has not checked {@value #BOUND_BOOTS} boots or {@value #BOUND_MS} ms of uptime after an app first
 * found it missing, the migration ends as off (the default key holds {@value #WAITED}) and the other apps stop
 * waiting; if that app checks later, its own first ask stores the default then. The updater sees org.lumen.projector
 * through an exact {@code <queries>} package entry; a projector app that runs as android.uid.system is visible to every
 * app without one (Android 14 AppsFilterBase.shouldFilterApplication returns false for a target app id below
 * FIRST_APPLICATION_UID), and the projector apps see the updater (QUERY_ALL_PACKAGES of their manifests, or the
 * system uid).
 *
 * <p>One exception to the list: a Lumen Core that the Store has put into an image from before it ({@link OlderImage}).
 * There Lumen Core speaks for itself alone, by the same rules, and its default holds only if the updater of that image,
 * which keeps its own switch, has not been switched off. Every other app without a list still never sends.
 */
public final class StatisticsConsent {
    private static final String SETTING = "lumen_statistics";
    private static final String DEFAULT = "lumen_statistics_default";
    private static final String CHECKED = "lumen_statistics_checked_";
    private static final String REFUSED = "lumen_statistics_refused";
    private static final String SINCE = "lumen_statistics_since";
    private static final String SEEN_REVOCATION = "statistics_revocation";
    /** The migration ended before every listed app had checked: off, until that app checks. */
    static final String WAITED = "w";
    /** The marker of an app whose old store held an explicit on (and no opt-out). */
    static final String CHOSE_ON = "e";
    static final int BOUND_BOOTS = 2;
    static final long BOUND_MS = 24L * 60 * 60 * 1000;
    /** The image's list of the apps that held an old store and send: package ids, comma separated. */
    public static final String APPS_PROP = "ro.lumen.stats.apps";
    /** An Android package id: two or more segments, each a letter followed by letters, digits or underscores. */
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");

    private StatisticsConsent() {}

    /** The package ids of {@value #APPS_PROP}, in order; null when it is missing, empty or not fully a package list. */
    public static List<String> apps() {
        String v = SystemProperties.get(APPS_PROP, "");
        if (v == null || v.isEmpty()) return null;
        List<String> out = new ArrayList<>();
        for (String pkg : v.split(",", -1)) {
            if (!PACKAGE.matcher(pkg).matches()) return null;
            if (!out.contains(pkg)) out.add(pkg);
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * Whether the calling app may send now. Only a declared participant ever may: an app whose own package is not in
     * {@value #APPS_PROP} (or with no valid list at all) gets false whatever else is stored, the user's explicit
     * choice included; it still imports its old opt-out, so a refusal it held keeps the listed apps off too.
     */
    public static boolean on(Context c) {
        try {
            laterRefusal(c);
            List<String> apps = apps();
            boolean alone = apps == null && OlderImage.here() && OlderImage.core(c.getPackageName());
            if (alone) apps = Collections.singletonList(c.getPackageName());
            if (apps == null) return false;   // no list, or not a list: off, whatever was stored before
            if (!apps.contains(c.getPackageName())) {
                if (get(c, CHECKED + c.getPackageName()) == null) migrate(c, apps);   // its refusal still counts
                return false;   // not a declared participant: it never sends
            }
            String explicit = get(c, SETTING);
            if (explicit != null) return isOn(explicit);
            String stored = get(c, DEFAULT);
            if (get(c, CHECKED + c.getPackageName()) == null || stored == null || WAITED.equals(stored)) migrate(c, apps);
            explicit = get(c, SETTING);   // the user may have chosen meanwhile
            if (explicit != null) return isOn(explicit);
            return defaultHolds(c, apps) && (!alone || OlderImage.agrees());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * What a question about it shows before it is answered: the answer that the user has given, else off after a refusal from before (of an older
     * switch, or in Lumen OS Live), else on. {@link #on} still says no while another app of the list has not looked for its old switch. To
     * show it stores no answer.
     */
    public static boolean offered(Context c) {
        try {
            if (on(c)) return true;
            String explicit = get(c, SETTING);
            if (explicit != null) return isOn(explicit);
            return apps() != null && get(c, DEFAULT) == null && !refused(c) && Choice.statsDefault(SystemProperties.get(Choice.STATS_PROP, ""), true);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean isOn(String v) {
        return "1".equals(v) || v.startsWith("1:");
    }

    /**
     * The migrated default, only while every fact behind it still holds (read now, never taken from the store). The
     * latest explicit choice wins: the old stores of the installed system hold no time, but every choice made there
     * came after the one carried in from Lumen OS Live (Live precedes the installation), so an explicit on found in a
     * listed app's old store beats a carried-in off; a refusal found in any app's old store beats both (fail closed
     * when the installed system's apps disagree).
     */
    private static boolean defaultHolds(Context c, List<String> apps) {
        if (!"1".equals(get(c, DEFAULT)) || get(c, REFUSED) != null) return false;
        boolean chosenOn = false;
        for (String app : apps) {
            String marker = get(c, CHECKED + app);
            if (!("1".equals(marker) || CHOSE_ON.equals(marker)) || !installed(c, app)) return false;
            if (CHOSE_ON.equals(marker)) chosenOn = true;
        }
        return chosenOn || Choice.statsDefault(SystemProperties.get(Choice.STATS_PROP, ""), true);
    }

    /**
     * An old switch of this app is off although the import found it otherwise: the user has refused later, in an older
     * Lumen Core that the watchdog had brought back. That is his last word, over a stored yes too. The new mark says that
     * it has been read, so a yes after it counts again.
     */
    private static void laterRefusal(Context c) {
        String marker = get(c, CHECKED + c.getPackageName());
        if (marker == null || marker.startsWith("0") || legacy(c) >= 0) return;
        String id = UUID.randomUUID().toString();
        if (!Settings.Global.putString(c.getContentResolver(), REFUSED, "0:" + id)) return;
        String explicit = get(c, SETTING);
        if (explicit != null && isOn(explicit) && !Settings.Global.putString(c.getContentResolver(), SETTING, "0:" + id)) return;
        Settings.Global.putString(c.getContentResolver(), CHECKED + c.getPackageName(), "0:" + id);
    }

    /** Whether the user has refused as far as this app can tell: his choice, a refusal that was found, or an old switch of this app. */
    public static boolean refused(Context c) {
        try {
            String explicit = get(c, SETTING);
            return explicit != null ? !isOn(explicit) : get(c, REFUSED) != null || legacy(c) < 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * The watchdog has taken this Core out of an older image, and with it the data of the app. The Core that comes back
     * knows only its own switches and takes a missing one for a yes, so a refusal is written there again. A stored yes
     * goes: whatever the user chooses in that Core is newer, and nobody there writes it into the common setting.
     */
    public static void leave(Context c, boolean refused) {
        if (refused) {
            for (String[] at : new String[][] {{"lumen_stats", "on"}, {"lumen_report", "auto"}}) {
                try {
                    c.getSharedPreferences(at[0], Context.MODE_PRIVATE).edit().putBoolean(at[1], false).commit();
                } catch (RuntimeException ignored) {
                    // the other one, and the restart that follows, must not suffer
                }
            }
        }
        try {
            String explicit = get(c, SETTING);
            if (explicit != null && isOn(explicit)) Settings.Global.putString(c.getContentResolver(), SETTING, null);
        } catch (RuntimeException ignored) {
            // as above
        }
    }

    /** The user's own choice, null when there is none. */
    public static Boolean chosen(Context c) {
        try {
            String explicit = get(c, SETTING);
            return explicit == null ? null : isOn(explicit);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Whether a listed app's old store held an explicit on (and none an opt-out: the caller checks that). */
    private static boolean chosenOn(Context c, List<String> apps) {
        for (String app : apps) {
            if (CHOSE_ON.equals(get(c, CHECKED + app))) return true;
        }
        return false;
    }

    /** The value a revocation is taken from: the explicit choice, else a refusal found by the migration. */
    private static String effective(Context c) {
        String explicit = get(c, SETTING);
        if (explicit != null) return explicit;
        String refused = get(c, REFUSED);
        if (refused != null) return refused;
        List<String> apps = apps();
        if (apps != null) {
            for (String app : apps) {
                String marker = get(c, CHECKED + app);
                if (marker != null && marker.startsWith("0")) return marker;
            }
        }
        return get(c, DEFAULT);
    }

    /** A Settings.Global value; null when it is absent or empty. */
    private static String get(Context c, String key) {
        String v = Settings.Global.getString(c.getContentResolver(), key);
        return v == null || v.isEmpty() ? null : v;
    }

    /**
     * Import this app's old choice (any app that asks: a refusal anywhere counts), then store the default when every
     * listed app has done the same.
     */
    private static void migrate(Context c, List<String> apps) {
        String me = c.getPackageName();
        if (get(c, CHECKED + me) == null) {
            int old = legacy(c);
            String marker = old < 0 ? "0:" + UUID.randomUUID() : old > 0 ? CHOSE_ON : "1";
            if (old < 0 && !Settings.Global.putString(c.getContentResolver(), REFUSED, marker)) return;
            if (!Settings.Global.putString(c.getContentResolver(), CHECKED + me, marker)) return;
        }
        if (!apps.contains(me)) return;   // an app the image does not list vouches for no other app
        boolean all = true;
        for (String app : apps) {
            if (get(c, CHECKED + app) == null) all = false;
        }
        String stored = get(c, DEFAULT);
        if (all) {
            // only the default key: a late write here cannot undo a choice the user made meanwhile
            if (stored == null || WAITED.equals(stored)) {
                boolean on = chosenOn(c, apps) || Choice.statsDefault(SystemProperties.get(Choice.STATS_PROP, ""), true);
                Settings.Global.putString(c.getContentResolver(), DEFAULT, on ? "1" : "0");
            }
        } else if (stored == null && waitedLongEnough(c)) {
            Settings.Global.putString(c.getContentResolver(), DEFAULT, WAITED);
        }
    }

    private static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** {@value #BOUND_BOOTS} boots, or {@value #BOUND_MS} ms of uptime, since an app first found another missing. */
    private static boolean waitedLongEnough(Context c) {
        int boot = Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        long now = SystemClock.elapsedRealtime();
        String since = get(c, SINCE);
        int colon = since == null ? -1 : since.indexOf(':');
        int sinceBoot;
        long sinceMs;
        try {
            if (colon < 0) throw new NumberFormatException("no start");
            sinceBoot = Integer.parseInt(since.substring(0, colon));
            sinceMs = Long.parseLong(since.substring(colon + 1));
        } catch (NumberFormatException e) {
            Settings.Global.putString(c.getContentResolver(), SINCE, boot + ":" + now);
            return false;
        }
        if (boot >= sinceBoot + BOUND_BOOTS) return true;
        // the same boot counts from the first miss; a later boot (or one the count did not show) from its start
        long waited = boot == sinceBoot && now >= sinceMs ? now - sinceMs : now;
        return waited >= BOUND_MS;
    }

    /** Forget delivery state once after an opt-out, even if the switch went back on while this app was stopped. */
    public static void resetDelivery(Context c, SharedPreferences prefs, String... keys) {
        try {
            String revocation = revocation(effective(c));
            if (revocation.isEmpty()) return;
            synchronized (prefs) {
                if (revocation.equals(prefs.getString(SEEN_REVOCATION, ""))) return;
                SharedPreferences.Editor edit = prefs.edit().putString(SEEN_REVOCATION, revocation);
                for (String key : keys) edit.remove(key);
                edit.apply();
            }
        } catch (RuntimeException ignored) {
            // The network gate also reads the setting and fails closed if it is unavailable.
        }
    }

    private static String revocation(String saved) {
        return saved != null && saved.length() > 2 && saved.charAt(1) == ':' ? saved.substring(2) : "";
    }

    /**
     * This app's old explicit choice: -1 an opt-out in any of its old stores (wins), 1 an explicit on (a stored true:
     * the old menus wrote these keys only on the user's toggle; absent meant the carried-in default) and no opt-out,
     * 0 no choice. A key is stored when both defaults read the same value.
     */
    private static int legacy(Context c) {
        SharedPreferences[] stores = {
            c.getSharedPreferences("lumen_stats", Context.MODE_PRIVATE),
            c.getSharedPreferences("lumen_report", Context.MODE_PRIVATE),
            c.createDeviceProtectedStorageContext().getSharedPreferences("ota", Context.MODE_PRIVATE)};
        String[] keys = {"on", "auto", "stats"};
        int out = 0;
        for (int i = 0; i < stores.length; i++) {
            if (!stores[i].getBoolean(keys[i], true)) return -1;
            if (stores[i].getBoolean(keys[i], false)) out = 1;
        }
        return out;
    }

    /** Writes the user's choice (the platform-signed menu and updater hold WRITE_SECURE_SETTINGS). */
    public static boolean set(Context c, boolean on) {
        try {
            String revocation = on ? revocation(effective(c)) : UUID.randomUUID().toString();
            String value = (on ? "1" : "0") + (revocation.isEmpty() ? "" : ":" + revocation);
            return Settings.Global.putString(c.getContentResolver(), SETTING, value);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
