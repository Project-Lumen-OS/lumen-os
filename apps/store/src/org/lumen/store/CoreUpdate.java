// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The rules of a Lumen Core update through the Store (2026-12-13; the design notes "Lumen Core
 * updates"), plain Java: the Store on the unit and {@code kt store-catalog check} (this file is compiled into it) apply
 * the same ones.
 * <ul>
 * <li>Permissions: Android grants the update of a system app no privileged permission its factory copy did not request
 * (Android 14 PermissionManagerServiceImpl.shouldGrantPermissionByProtectionFlags), so a Core build that asks for any
 * permission the image's Core does not ask for would run without it. Such a build needs a new image: the catalog check
 * refuses it against the image table ({@link ImagePermissions}, apps/store/core_permissions.tsv) and the Store
 * refuses it against the factory Core of the unit itself.</li>
 * <li>Rollback: the image's watchdog (platform/image/lumen_core_watch.sh) takes an update away that does not report
 * healthy in time or keeps crashing, and writes its version into {@value #PROP_REFUSED}; the Store never offers that
 * version on that unit again.</li>
 * </ul>
 */
public final class CoreUpdate {
    private CoreUpdate() {}

    /** Versions of Core the watchdog rolled back on this unit: version codes separated by spaces. */
    public static final String PROP_REFUSED = "persist.lumen.core.refused";
    /** The last rollback: "PACKAGE VERSION_CODE REASON". */
    public static final String PROP_ROLLBACK = "persist.lumen.core.rollback";
    /** Core's health after its start: "PACKAGE VERSION_CODE" (LumenCore.start, read by the watchdog). */
    public static final String PROP_HEALTH = "sys.lumen.core.health";
    /** The watchdog script of the image: without it no Core update is offered (nothing would roll it back). */
    public static final String WATCH_SCRIPT = "/system/etc/lumen/lumen_core_watch.sh";

    /** The permissions {@code update} requests that {@code image} (the factory Core's request list) does not. */
    public static Set<String> newPermissions(Collection<String> update, Collection<String> image) {
        Set<String> out = new TreeSet<>();
        if (update == null) return out;
        Set<String> have = image == null ? Collections.emptySet() : new LinkedHashSet<>(image);
        for (String p : update) if (p != null && !have.contains(p)) out.add(p);
        return out;
    }

    private static final java.util.regex.Pattern USES =
            java.util.regex.Pattern.compile("<uses-permission(?:-sdk-23)?\\s+android:name=\"([^\"]+)\"");

    /**
     * The permissions a Core manifest requests (its uses-permission rows), with the unified diff of a model layer applied
     * by lines ({@code diff} null: none): the rows the diff takes away, then the ones it adds (a moved row stays).
     */
    public static Set<String> requested(String manifest, String diff) {
        Set<String> out = new TreeSet<>();
        java.util.regex.Matcher m = USES.matcher(manifest == null ? "" : manifest);
        while (m.find()) out.add(m.group(1));
        if (diff == null) return out;
        Set<String> minus = new TreeSet<>(), plus = new TreeSet<>();
        for (String line : diff.split("\n")) {
            if (line.startsWith("---") || line.startsWith("+++")) continue;
            java.util.regex.Matcher d = USES.matcher(line);
            while (d.find()) {
                if (line.startsWith("-")) minus.add(d.group(1));
                else if (line.startsWith("+")) plus.add(d.group(1));
            }
        }
        out.removeAll(minus);
        out.addAll(plus);
        return out;
    }

    /** The version codes of {@value #PROP_REFUSED}; anything that is not a positive number is skipped. */
    public static Set<Long> refused(String prop) {
        Set<Long> out = new TreeSet<>();
        if (prop == null) return out;
        for (String t : prop.trim().split("[\\s,]+")) {
            if (!t.matches("[0-9]{1,15}")) continue;
            long v = Long.parseLong(t);
            if (v > 0) out.add(v);
        }
        return out;
    }

    /**
     * What the image's Core requests, per Core recipe (apps/store/core_permissions.tsv): rows {@code family NAME MODEL...}
     * name the models whose image carries that recipe's Core, rows {@code perm NAME PERMISSION} its permissions. One
     * table for the catalog check and the tree guard (every Core manifest of the tree asks for nothing outside it).
     */
    public static final class ImagePermissions {
        public final Map<String, Set<String>> modelsOf = new LinkedHashMap<>();
        public final Map<String, Set<String>> permissionsOf = new LinkedHashMap<>();
        /** The manifest of each recipe and the diff its model layer applies (tree paths; the tree guard reads them). */
        public final Map<String, List<String>> sourcesOf = new LinkedHashMap<>();

        /** The table of {@code text}; a malformed row is an error (where and why). */
        public static ImagePermissions parse(String text) throws Catalog.Bad {
            ImagePermissions t = new ImagePermissions();
            int n = 0;
            for (String line : text.split("\n", -1)) {
                n++;
                String s = line.trim();
                if (s.isEmpty() || s.startsWith("#")) continue;
                String[] f = s.split("\t");
                String at = "core_permissions.tsv:" + n;
                if (f.length < 3 || !f[1].matches("[a-z][a-z0-9-]{1,30}")) throw new Catalog.Bad(at, "row");
                if ("family".equals(f[0])) {
                    if (t.modelsOf.containsKey(f[1])) throw new Catalog.Bad(at, "family " + f[1] + " twice");
                    Set<String> models = new LinkedHashSet<>();
                    for (int i = 2; i < f.length; i++) {
                        if (!f[i].matches("[a-z][a-z0-9]{1,15}")) throw new Catalog.Bad(at, "model " + f[i]);
                        if (t.familyOf(f[i]) != null || !models.add(f[i])) throw new Catalog.Bad(at, "model " + f[i] + " twice");
                    }
                    t.modelsOf.put(f[1], models);
                    t.permissionsOf.put(f[1], new TreeSet<>());
                } else if ("perm".equals(f[0]) && f.length == 3) {
                    Set<String> ps = t.permissionsOf.get(f[1]);
                    if (ps == null) throw new Catalog.Bad(at, "perm of an unknown family " + f[1]);
                    if (!f[2].matches(Catalog.PERMISSION)) throw new Catalog.Bad(at, "permission " + f[2]);
                    if (!ps.add(f[2])) throw new Catalog.Bad(at, "permission " + f[2] + " twice");
                } else if ("source".equals(f[0]) && f.length <= 4) {
                    if (!t.modelsOf.containsKey(f[1]) || t.sourcesOf.containsKey(f[1])) throw new Catalog.Bad(at, "source of " + f[1]);
                    List<String> paths = new ArrayList<>();
                    for (int i = 2; i < f.length; i++) {
                        if (!f[i].matches("[A-Za-z0-9_./-]+") || f[i].contains("..")) throw new Catalog.Bad(at, "path " + f[i]);
                        paths.add(f[i]);
                    }
                    t.sourcesOf.put(f[1], paths);
                } else {
                    throw new Catalog.Bad(at, "row " + f[0]);
                }
            }
            return t;
        }

        /** The family whose image carries {@code model}'s Core, or null. */
        public String familyOf(String model) {
            String m = model == null ? "" : model.toLowerCase(Locale.ROOT);
            for (Map.Entry<String, Set<String>> e : modelsOf.entrySet()) if (e.getValue().contains(m)) return e.getKey();
            return null;
        }
    }

    /**
     * The catalog check of the core builds of {@code c}: each names only models of ONE Core recipe of the table (one APK
     * per recipe and key) and requests no permission that recipe's image Core does not. Empty = every core build may go.
     */
    public static List<String> problems(Catalog c, ImagePermissions images) {
        List<String> out = new ArrayList<>();
        for (Catalog.Module m : c.modules) {
            if (m.kind != Catalog.Kind.CORE) continue;
            for (int i = 0; i < m.builds.size(); i++) {
                Catalog.Build b = m.builds.get(i);
                String at = m.id + ".builds[" + i + "] (version " + b.versionCode + ")";
                if (b.models.contains("*")) {
                    out.add(at + ": a Core build names its models (each Core recipe is its own APK)");
                    continue;
                }
                Set<String> families = new TreeSet<>();
                for (String model : b.models) {
                    String f = images.familyOf(model);
                    if (f == null) out.add(at + ": model " + model + " has no image Core in the table");
                    else families.add(f);
                }
                if (families.size() > 1) {
                    out.add(at + ": models of " + families.size() + " Core recipes " + families + " in one build");
                    continue;
                }
                for (String f : families) {
                    Set<String> extra = newPermissions(b.permissions, images.permissionsOf.get(f));
                    if (!extra.isEmpty()) out.add(at + ": permissions the image Core of " + f + " does not request "
                            + extra + " (Android would not grant them to an update: a new image first)");
                }
            }
        }
        return out;
    }
}
