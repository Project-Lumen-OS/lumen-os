// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;

import org.lumen.system.UnitModel;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** summary.txt: which projector this is, how it is doing now, and what became of every section. */
final class ReportSummary {
    private ReportSummary() {}

    static String text(Context c, ReportDraft r, ReportKind kind, String note, List<Incident> incidents, String bluetooth, long now) {
        StringBuilder sb = new StringBuilder(4096);
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        int off = TimeZone.getDefault().getOffset(now) / 60_000;
        sb.append("Lumen OS problem report (format 2)\n");
        line(sb, "kind", kind.wire);
        if (!note.isEmpty()) line(sb, "what happened", note.replaceAll("\\s+", " "));
        line(sb, "created", utc.format(new Date(now)) + String.format(Locale.US, " (local time is UTC%s%02d:%02d)",
                off < 0 ? "-" : "+", Math.abs(off) / 60, Math.abs(off) % 60));
        for (Incident i : incidents) {
            line(sb, "incident", i.kind.wire + " " + i.process + " (" + i.tag + ", " + utc.format(new Date(i.time)) + ")");
        }
        line(sb, "install id", ReportPrefs.installId(c));
        line(sb, "model", UnitModel.code() + " (device " + prop("ro.product.device") + ", lumen device "
                + prop("ro.lumen.device") + ")");
        line(sb, "lumen", prop("ro.lumen.version") + " (version code " + prop("ro.lumen.version_code") + ")");
        line(sb, "build", Build.DISPLAY + " / " + Build.ID + " / " + Build.VERSION.INCREMENTAL + " / " + Build.TYPE
                + " / " + Build.TAGS);
        line(sb, "fingerprint", Build.FINGERPRINT);
        line(sb, "android", Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + "), security patch "
                + Build.VERSION.SECURITY_PATCH);
        line(sb, "slot", prop("ro.boot.slot_suffix"));
        line(sb, "system", "1".equals(prop("ro.gsid.image_running")) ? "trial run (the stock system stays)" : "installed");
        line(sb, "uptime", duration(SystemClock.elapsedRealtime()) + " (awake " + duration(SystemClock.uptimeMillis()) + ")");
        line(sb, "boot reason", "sys.boot.reason=" + prop("sys.boot.reason") + " ro.boot.bootreason="
                + prop("ro.boot.bootreason") + " persist.sys.boot.reason=" + prop("persist.sys.boot.reason"));
        int[] cuts = ReportPrefs.powerCuts(c);
        if (cuts[0] + cuts[1] > 0) {
            line(sb, "power cuts", cuts[0] + " with the picture on, " + cuts[1] + " asleep, the last one " + utc.format(new Date(ReportPrefs.lastPowerCut(c))));
        }
        line(sb, "lumen apps", lumenApps(c));
        line(sb, "language", Locale.getDefault().toLanguageTag());
        memory(c, sb);
        displays(c, sb);
        try {
            PowerManager pm = c.getSystemService(PowerManager.class);
            line(sb, "thermal status", pm == null ? "?" : String.valueOf(pm.getCurrentThermalStatus()));
        } catch (Throwable t) {
            line(sb, "thermal status", "?");
        }
        line(sb, "network", network(c));
        line(sb, "bluetooth", bluetooth);
        sb.append("\nSections:\n").append(r.notes());
        line(sb, "\npersonal data replacements", String.valueOf(r.scrubber.replacedCount()));
        return r.scrubber.scrubText(sb.toString());
    }

    private static void line(StringBuilder sb, String k, String v) {
        sb.append(k).append(": ").append(v == null || v.isEmpty() ? "-" : v).append('\n');
    }

    private static String lumenApps(Context c) {
        StringBuilder sb = new StringBuilder();
        try {
            List<PackageInfo> l = c.getPackageManager().getInstalledPackages(
                    PackageManager.PackageInfoFlags.of(PackageManager.MATCH_SYSTEM_ONLY));
            Collections.sort(l, (a, b) -> a.packageName.compareTo(b.packageName));
            for (PackageInfo pi : l) {
                if (!pi.packageName.startsWith("org.lumen.")) continue;
                if (sb.length() > 0) sb.append(", ");
                sb.append(pi.packageName.substring("org.lumen.".length())).append(' ').append(pi.versionName)
                        .append(" (").append(pi.getLongVersionCode()).append(')');
            }
        } catch (Throwable t) {
            return "? (" + t.getClass().getSimpleName() + ")";
        }
        return sb.toString();
    }

    private static void memory(Context c, StringBuilder sb) {
        try {
            ActivityManager am = c.getSystemService(ActivityManager.class);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            line(sb, "memory", "total " + mb(mi.totalMem) + ", available " + mb(mi.availMem) + ", low "
                    + mi.lowMemory + " (threshold " + mb(mi.threshold) + ")");
        } catch (Throwable t) {
            line(sb, "memory", "?");
        }
        try {
            StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
            line(sb, "storage /data", mb(fs.getAvailableBytes()) + " free of " + mb(fs.getTotalBytes()));
        } catch (Throwable t) {
            line(sb, "storage /data", "?");
        }
    }

    private static void displays(Context c, StringBuilder sb) {
        try {
            DisplayManager dm = c.getSystemService(DisplayManager.class);
            for (Display d : dm.getDisplays()) {
                Display.Mode m = d.getMode();
                StringBuilder v = new StringBuilder();
                v.append('"').append(d.getName()).append("\" mode ").append(mode(m));
                StringBuilder modes = new StringBuilder();
                for (Display.Mode x : d.getSupportedModes()) {
                    if (modes.length() > 0) modes.append(", ");
                    modes.append(mode(x));
                }
                v.append(", supported ").append(modes);
                v.append(", HDR ").append(Arrays.toString(m.getSupportedHdrTypes()));
                line(sb, "display " + d.getDisplayId(), v.toString());
            }
            DisplayMetrics dmx = c.getResources().getDisplayMetrics();
            line(sb, "app window", dmx.widthPixels + "x" + dmx.heightPixels + " @ " + dmx.densityDpi + " dpi");
        } catch (Throwable t) {
            line(sb, "display", "? (" + t.getClass().getSimpleName() + ")");
        }
    }

    private static String mode(Display.Mode m) {
        return m.getPhysicalWidth() + "x" + m.getPhysicalHeight() + "@" + String.format(Locale.US, "%.2f", m.getRefreshRate());
    }

    /** Transport type only: no network name, no address. */
    private static String network(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            Network n = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null) return "none";
            String t = nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "ethernet"
                    : nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi"
                    : nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? "vpn" : "other";
            return t + (nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? ", validated" : ", not validated")
                    + (nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? ", vpn" : "");
        } catch (Throwable t) {
            return "?";
        }
    }

    private static String mb(long bytes) {
        return (bytes >> 20) + " MB";
    }

    private static String duration(long ms) {
        long m = ms / 60_000;
        return (m / 60) + " h " + String.format(Locale.US, "%02d", m % 60) + " min";
    }

    static String prop(String k) {
        try {
            return ReportConfig.prop(k);
        } catch (Throwable t) {
            return "";
        }
    }
}
