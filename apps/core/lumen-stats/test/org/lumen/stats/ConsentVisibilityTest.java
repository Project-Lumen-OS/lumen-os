// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.stats;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemProperties;
import android.provider.Settings;
import org.lumen.privacy.StatisticsConsent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The images' lists and the manifests together (test/run.sh: the tree and the output of tools/build/build.py
 * stats-apps, the ro.lumen.stats.apps every image plan gets from the consent apps it installs): every listed app has
 * a manifest in the tree, and on every pair of the updater's manifest and a listed app's manifest the two find each
 * other in the package manager under Android 14's package visibility (the stub PackageManager follows AppsFilterBase
 * shouldFilterApplication: an android.uid.system app is never hidden, a same-uid pair neither; else
 * QUERY_ALL_PACKAGES or a queries package entry). Each pair also runs the migration both ways round: the first app
 * waits for the other (it sees it installed and unchecked), the second ends it; an image without the updater ends it
 * with its one app.
 */
public final class ConsentVisibilityTest {
    private static final String UPDATER = "org.lumen.updater";
    private static final Pattern PACKAGE = Pattern.compile("<manifest\\b[^>]*?\\bpackage=\"([^\"]+)\"", Pattern.DOTALL);
    private static final Pattern MANIFEST_TAG = Pattern.compile("<manifest\\b[^>]*>", Pattern.DOTALL);
    private static final Pattern QUERY_ALL = Pattern.compile(
            "<uses-permission\\s+android:name=\"android\\.permission\\.QUERY_ALL_PACKAGES\"");
    private static final Pattern QUERIES = Pattern.compile("<queries>(.*?)</queries>", Pattern.DOTALL);
    private static final Pattern QUERY_PACKAGE = Pattern.compile("<package\\s+android:name=\"([^\"]+)\"");
    private static int fails, checks;

    private static void eq(String what, Object want, Object got) {
        checks++;
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            fails++;
            if (fails < 40) System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] a) throws Exception {
        Path g = Paths.get(a[0]);
        // the images' lists: build.py stats-apps (CODENAME, VARIANT, VERSION, LIST: the consent apps each plan installs)
        Set<String> lists = new TreeSet<>();
        for (String row : Files.readAllLines(Paths.get(a[1]), StandardCharsets.UTF_8)) {
            String[] w = row.split("\t", -1);
            if (w.length == 4 && !w[3].isEmpty()) lists.add(w[3]);
        }
        Map<String, Map<String, PackageManager.App>> manifests = new TreeMap<>();   // package -> manifest path -> facts
        for (String top : new String[] {"apps", "devices", "vendors"}) {
            try (Stream<Path> s = Files.walk(g.resolve(top))) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    String rel = g.relativize(p).toString().replace('\\', '/');
                    if (rel.contains("/build/") || rel.contains("/test/") || !Files.isRegularFile(p)) continue;
                    String name = p.getFileName().toString();
                    if (name.equals("AndroidManifest.xml") || name.endsWith(".manifest.xml")) facts(rel, read(p), manifests);
                }
            }
        }
        eq("the plans have statistics app lists", true, lists.size() >= 2);
        eq("the updater has a manifest", true, manifests.containsKey(UPDATER));
        // the stub models the platform rule: a plain app without a queries entry is hidden, a system-uid one is not
        PackageManager.APPS.clear();
        PackageManager.APPS.put("a.plain", new PackageManager.App(false, false, Set.of()));
        PackageManager.APPS.put("b.plain", new PackageManager.App(false, false, Set.of()));
        PackageManager.APPS.put("c.system", new PackageManager.App(true, false, Set.of()));
        eq("model: a plain app hides another", false, PackageManager.visible("a.plain", "b.plain"));
        eq("model: a system-uid app is visible to a plain one", true, PackageManager.visible("a.plain", "c.system"));
        eq("model: a system-uid app sees a plain one", true, PackageManager.visible("c.system", "a.plain"));
        int pairs = 0;
        for (String list : lists) {
            List<String> apps = List.of(list.split(","));
            for (String app : apps) {
                eq(list + ": " + app + " has a manifest in the tree", true, manifests.containsKey(app));
                if (app.equals(UPDATER) || !manifests.containsKey(app)) continue;
                if (!apps.contains(UPDATER)) {
                    // an image without the updater: the listed apps alone end the migration
                    for (Map.Entry<String, PackageManager.App> p : manifests.get(app).entrySet()) {
                        pairs++;
                        alone(list + ": " + p.getKey(), list, app, p.getValue());
                    }
                    continue;
                }
                for (Map.Entry<String, PackageManager.App> u : manifests.get(UPDATER).entrySet()) {
                    for (Map.Entry<String, PackageManager.App> p : manifests.get(app).entrySet()) {
                        pairs++;
                        pair(list + ": " + u.getKey() + " x " + p.getKey(), list, app, u.getValue(), p.getValue());
                    }
                }
            }
        }
        PackageManager.APPS.clear();
        System.out.println(fails == 0 ? "ConsentVisibilityTest: " + checks + " passed (" + lists.size() + " lists, " + pairs
                + " manifest pairs)" : "ConsentVisibilityTest: " + fails + " of " + checks + " failed");
        if (fails != 0) System.exit(1);
    }

    /** An image whose only consent app is APP: its first ask ends the migration. */
    private static void alone(String what, String list, String app, PackageManager.App facts) {
        PackageManager.APPS.clear();
        PackageManager.APPS.put(app, facts);
        Context.INSTALLED.clear();
        Context.INSTALLED.add(app);
        Settings.Global.VALUES.clear();
        SystemProperties.VALUES.clear();
        SystemProperties.VALUES.put(StatisticsConsent.APPS_PROP, list);
        eq(what + ": the app finds itself", true, found(app, app));
        eq(what + ": the one app ends the migration", true, StatisticsConsent.on(ctx(app)));
    }

    /** One updater manifest and one listed app's manifest on one image. */
    private static void pair(String what, String list, String app, PackageManager.App updater, PackageManager.App other) {
        PackageManager.APPS.clear();
        PackageManager.APPS.put(UPDATER, updater);
        PackageManager.APPS.put(app, other);
        Context.INSTALLED.clear();
        Context.INSTALLED.add(UPDATER);
        Context.INSTALLED.add(app);
        eq(what + ": the updater finds the app", true, found(UPDATER, app));
        eq(what + ": the app finds the updater", true, found(app, UPDATER));
        for (String first : new String[] {UPDATER, app}) {
            String second = first.equals(UPDATER) ? app : UPDATER;
            Settings.Global.VALUES.clear();
            SystemProperties.VALUES.clear();
            SystemProperties.VALUES.put(StatisticsConsent.APPS_PROP, list);
            eq(what + ": " + first + " first waits for " + second, false, StatisticsConsent.on(ctx(first)));
            eq(what + ": " + second + " ends the migration", true, StatisticsConsent.on(ctx(second)));
        }
    }

    private static boolean found(String caller, String target) {
        try {
            ctx(caller).getPackageManager().getPackageInfo(target, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private static Context ctx(String pkg) {
        Context c = new Context();
        c.packageName = pkg;
        return c;
    }

    private static void facts(String rel, String text, Map<String, Map<String, PackageManager.App>> out) {
        String t = text.replaceAll("(?s)<!--.*?-->", "");
        Matcher pkg = PACKAGE.matcher(t), tag = MANIFEST_TAG.matcher(t);
        if (!pkg.find() || !tag.find()) return;
        Set<String> queries = new HashSet<>();
        for (Matcher q = QUERIES.matcher(t); q.find(); ) {
            for (Matcher p = QUERY_PACKAGE.matcher(q.group(1)); p.find(); ) queries.add(p.group(1));
        }
        boolean system = tag.group().contains("android:sharedUserId=\"android.uid.system\"");
        out.computeIfAbsent(pkg.group(1), k -> new TreeMap<>())
                .put(rel, new PackageManager.App(system, QUERY_ALL.matcher(t).find(), queries));
    }

    private static String read(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }
}
