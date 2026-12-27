// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.mem;

import android.app.ActivityManager;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.util.Log;

import org.lumen.system.ServingApps;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Packages that "Close" in Recent apps never force-stops (computed live): Lumen apps
 * (org.lumen.*), the current HOME, what serves by a setting (ServingApps: keyboards, accessibility services, notification
 * listeners, the screensaver, the speech services), the owner of an active VPN (ByeDPI) and any app with a
 * running VpnService, persistent apps, and the Google platform pieces (GMS, GSF, Play Store, Chromecast
 * built-in, Speech Services, TvProvider). For them Close only removes the card.
 */
final class ProtectedSet {
    private static final String TAG = "LumenMem";
    private static final Set<String> FIXED = Set.of(
            "android", "com.android.systemui", "com.android.providers.tv", "com.android.bluetooth",
            "com.android.networkstack", "com.android.providers.settings", "com.android.tv.settings",
            "com.google.android.gms", "com.google.android.gsf", "com.android.vending",
            "com.google.android.apps.mediashell", "com.google.android.tts", "com.google.android.leanbacklauncher",
            "com.google.android.inputmethod.latin", "com.google.android.tvrecommendations");

    private ProtectedSet() {}

    static Set<String> compute(Context ctx) {
        Set<String> s = new HashSet<>(FIXED);
        s.add(ctx.getPackageName());
        try {
            RoleManager rm = ctx.getSystemService(RoleManager.class);
            if (rm != null) {
                s.addAll(rm.getRoleHolders(RoleManager.ROLE_HOME));
                s.addAll(rm.getRoleHolders(RoleManager.ROLE_ASSISTANT));
            }
        } catch (Throwable t) {
            Log.w(TAG, "roles: " + t);
        }
        s.addAll(ServingApps.packages(ctx));
        addVpnOwners(ctx, s);
        addVpnServices(ctx, s);
        return s;
    }

    static boolean isProtected(Context ctx, Set<String> set, String pkg) {
        if (pkg == null || set.contains(pkg) || pkg.startsWith("org.lumen.")) return true;
        try {
            ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkg, 0);
            return (ai.flags & ApplicationInfo.FLAG_PERSISTENT) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** NETWORK_SETTINGS keeps the owner uid of a VPN. */
    private static void addVpnOwners(Context ctx, Set<String> s) {
        try {
            ConnectivityManager cm = ctx.getSystemService(ConnectivityManager.class);
            if (cm == null) return;
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc == null || !nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || nc.getOwnerUid() <= 0) continue;
                String[] pkgs = ctx.getPackageManager().getPackagesForUid(nc.getOwnerUid());
                if (pkgs != null) Collections.addAll(s, pkgs);
            }
        } catch (Throwable t) {
            Log.w(TAG, "vpn networks: " + t);
        }
    }

    /** Every running VpnService. */
    private static void addVpnServices(Context ctx, Set<String> s) {
        try {
            ActivityManager am = ctx.getSystemService(ActivityManager.class);
            @SuppressWarnings("deprecation")
            List<ActivityManager.RunningServiceInfo> rs = am == null ? null : am.getRunningServices(200);
            if (rs == null) return;
            for (ActivityManager.RunningServiceInfo r : rs) if (r.service != null && isVpn(ctx, r.service)) s.add(r.service.getPackageName());
        } catch (Throwable t) {
            Log.w(TAG, "vpn services: " + t);
        }
    }

    private static boolean isVpn(Context ctx, ComponentName service) {
        try {
            return "android.permission.BIND_VPN_SERVICE".equals(ctx.getPackageManager().getServiceInfo(service, 0).permission);
        } catch (Throwable gone) {                              // with its app
            return false;
        }
    }
}
