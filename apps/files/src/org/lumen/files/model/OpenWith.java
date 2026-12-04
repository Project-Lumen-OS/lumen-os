// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Files' own "Open with" list (the system chooser of Android 14 QPR3 and later takes no focus from a remote): which
 * apps it shows, in which order, and the app the user picked with "Always" for a group of files. Videos, music and
 * photos are one group each; any other file is grouped by its type. Plain Java, tested on the host.
 */
public final class OpenWith {
    /** Lumen Play: the player of every Lumen image, first in the list when nothing is remembered. */
    public static final String LUMEN_PLAY = "com.xgimiru.player";
    /**
     * Android TV's placeholder app (TvFrameworkPackageStubs, in every Lumen image): its activities only say that no app
     * opens the file, at priority -1. A row "None" in the list would be a dead end, so Files says it itself.
     */
    static final String TV_STUBS = "com.android.tv.frameworkpackagestubs";

    private OpenWith() {}

    /** One app that opens a file: its activity and the name the user reads. */
    public static final class App {
        public final String pkg, cls, label;
        /** The intent filter's priority (ResolveInfo.priority). */
        public final int priority;

        public App(String pkg, String cls, String label) {
            this(pkg, cls, label, 0);
        }

        public App(String pkg, String cls, String label, int priority) {
            this.pkg = pkg;
            this.cls = cls;
            this.label = label == null ? "" : label;
            this.priority = priority;
        }

        /** What is stored for "Always": package/activity. */
        public String id() {
            return pkg + "/" + cls;
        }
    }

    /** The group a remembered app serves, or null for what never asks (folders open in Files, APKs in the installer). */
    public static String group(Kind kind, String mime) {
        if (kind == null) return null;
        switch (kind) {
            case FOLDER:
            case APK:
                return null;
            case VIDEO:
                return "video";
            case MUSIC:
                return "music";
            case PHOTO:
                return "photo";
            default:
                String m = mime == null ? "" : mime.trim().toLowerCase(Locale.ROOT);
                return "type:" + (m.isEmpty() ? "*/*" : m);
        }
    }

    /**
     * The rows of the list: like the system chooser only the apps of the best priority, without the TV placeholder; the
     * remembered app first, then Lumen Play, then by name; one row per activity, never Files itself.
     */
    public static List<App> order(List<App> apps, String remembered, String self) {
        Map<String, App> one = new LinkedHashMap<>();
        int best = Integer.MIN_VALUE;
        for (App a : apps) {
            if (a == null || a.pkg.equals(self) || a.pkg.equals(TV_STUBS)) continue;
            one.putIfAbsent(a.id(), a);
            best = Math.max(best, a.priority);
        }
        List<App> l = new ArrayList<>();
        for (App a : one.values()) if (a.priority == best) l.add(a);
        l.sort((x, y) -> {
            int r = Integer.compare(rank(x, remembered), rank(y, remembered));
            return r != 0 ? r : x.label.compareToIgnoreCase(y.label);
        });
        return l;
    }

    private static int rank(App a, String remembered) {
        if (a.id().equals(remembered)) return 0;
        return LUMEN_PLAY.equals(a.pkg) ? 1 : 2;
    }

    /** The app stored for a group while it is still installed and opens the file, else null (then it is forgotten). */
    public static App remembered(List<App> apps, String id, String self) {
        if (id == null || id.indexOf('/') <= 0) return null;
        for (App a : apps) if (a != null && a.id().equals(id) && !a.pkg.equals(self)) return a;
        return null;
    }
}
