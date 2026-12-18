// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.content.pm;

import android.content.Context;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Host test stand-in: the packages of the device are the ones Context.INSTALLED names. With {@link #APPS} filled, a
 * lookup also follows Android 14's package visibility for the asking app (frameworks/base AppsFilterBase
 * shouldFilterApplication: never filtered when the caller's or the target's app id is below FIRST_APPLICATION_UID,
 * that is an android.uid.system app, or both are one app id; else the caller needs QUERY_ALL_PACKAGES or a queries
 * package entry for the target): a hidden package answers NameNotFoundException, as on the projector.
 */
public class PackageManager {
    public static class NameNotFoundException extends Exception {
        public NameNotFoundException(String name) { super(name); }
    }

    /** The visibility facts of one app, as its manifest gives them. */
    public static final class App {
        public final boolean systemUid, queryAll;
        public final Set<String> queries;

        public App(boolean systemUid, boolean queryAll, Set<String> queries) {
            this.systemUid = systemUid;
            this.queryAll = queryAll;
            this.queries = queries;
        }
    }

    /** The apps whose visibility a test models; empty = no filtering (every installed package answers). */
    public static final Map<String, App> APPS = new HashMap<>();
    /** How often an app asked for one package (a migration that has ended asks no more). */
    public static int asked;

    private final String caller;

    public PackageManager() { this(null); }

    public PackageManager(String caller) { this.caller = caller; }

    /** True when the caller may see TARGET (the first branch of AppsFilterBase.shouldFilterApplication and queries). */
    public static boolean visible(String caller, String target) {
        if (APPS.isEmpty()) return true;
        App c = APPS.get(caller), t = APPS.get(target);
        if (c == null || t == null) return false;
        if (c.systemUid || t.systemUid || caller.equals(target)) return true;
        return c.queryAll || c.queries.contains(target);
    }

    public PackageInfo getPackageInfo(String pkg, int flags) throws NameNotFoundException {
        asked++;
        if (!Context.INSTALLED.contains(pkg) || !visible(caller, pkg)) throw new NameNotFoundException(pkg);
        PackageInfo info = new PackageInfo();
        info.packageName = pkg;
        return info;
    }

    public java.util.List<PackageInfo> getInstalledPackages(int flags) {
        java.util.List<PackageInfo> out = new java.util.ArrayList<>();
        for (String pkg : Context.INSTALLED) {
            PackageInfo info = new PackageInfo();
            info.packageName = pkg;
            out.add(info);
        }
        return out;
    }
}
