// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.stats;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemProperties;
import android.provider.Settings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.privacy.StatisticsConsent;

/**
 * The apps of every model that take part in the statistics (a module of their recipe says consent=statistics): the build writes the
 * projector app and the updater into the list of the image (ro.lumen.stats.apps), so no other app may have such a module, and the two
 * have to find each other under the package visibility of Android 14, by their own manifests. The stand-in for the package manager follows
 * AppsFilterBase.shouldFilterApplication. Each pair runs the migration both ways round: the first app waits for the other, the second ends it.
 */
final class ConsentVisibilityTest {
    private static final String UPDATER = "org.lumen.updater";
    private static final Path TREE = Path.of(System.getProperty("lumen.root"));
    private static final Pattern PACKAGE = Pattern.compile("<manifest\\b[^>]*?\\bpackage=\"([^\"]+)\"", Pattern.DOTALL);
    private static final Pattern QUERIES = Pattern.compile("<queries>(.*?)</queries>", Pattern.DOTALL);
    private static final Pattern QUERY_PACKAGE = Pattern.compile("<package\\s+android:name=\"([^\"]+)\"");

    private static void eq(String what, Object want, Object got) {
        assertWithMessage(what).that(got).isEqualTo(want);
    }

    @AfterEach void everyAppSeesEveryOther() { PackageManager.APPS.clear(); }

    /** The lines of every recipe, by its model and its app. */
    private static Map<String, Map<String, List<String[]>>> recipes() throws IOException {
        Map<String, Map<String, List<String[]>>> out = new TreeMap<>();
        for (String line : Files.readAllLines(Path.of(System.getProperty("lumen.models"), "recipes.tsv"))) {
            String[] row = line.split("\t", 3);
            out.computeIfAbsent(row[0], k -> new TreeMap<>()).computeIfAbsent(row[1], k -> new ArrayList<>()).add(row[2].trim().split(" +"));
        }
        return out;
    }

    private static boolean takesPart(List<String[]> recipe) throws IOException {
        for (String[] line : recipe) {
            if (line[0].equals("module") && Files.readAllLines(TREE.resolve(line[1]).resolve("module.conf")).contains("consent=statistics")) return true;
        }
        return false;
    }

    /** The finished manifest of an app: the one of the model, or the one that is the same for all of them. */
    private static Path manifest(String model, String app) {
        Path all = Path.of(System.getProperty("lumen.manifests")), own = all.resolve(model).resolve(app + ".xml");
        return Files.isRegularFile(own) ? own : all.resolve("-").resolve(app + ".xml");
    }

    private static PackageManager.App facts(String manifest) {
        Set<String> queries = new HashSet<>();
        for (Matcher q = QUERIES.matcher(manifest); q.find(); ) {
            for (Matcher p = QUERY_PACKAGE.matcher(q.group(1)); p.find(); ) queries.add(p.group(1));
        }
        return new PackageManager.App(manifest.contains("android:sharedUserId=\"android.uid.system\""), manifest.contains("\"android.permission.QUERY_ALL_PACKAGES\""), queries);
    }

    @Test void theAppsOfEveryModelFindEachOther() throws IOException {
        Set<String> asked = new HashSet<>();
        for (Map.Entry<String, Map<String, List<String[]>>> model : recipes().entrySet()) {
            Map<String, Path> manifests = new TreeMap<>();
            for (Map.Entry<String, List<String[]>> app : model.getValue().entrySet()) {
                if (takesPart(app.getValue())) manifests.put(app.getKey(), manifest(model.getKey(), app.getKey()));
            }
            assertWithMessage(model.getKey() + ": the apps with a module that says consent=statistics").that(Set.of("LumenProjector", "LumenUpdater")).containsAtLeastElementsIn(manifests.keySet());
            Map<Path, String> texts = new TreeMap<>();
            for (Path manifest : manifests.values()) texts.put(manifest, Files.readString(manifest).replaceAll("(?s)<!--.*?-->", ""));
            if (manifests.isEmpty() || !asked.add(String.join("", texts.values()))) continue;
            Map<String, PackageManager.App> apps = new TreeMap<>();
            for (Path manifest : manifests.values()) {
                String text = texts.get(manifest);
                Matcher name = PACKAGE.matcher(text);
                assertWithMessage(manifest + " names its package").that(name.find()).isTrue();
                apps.put(name.group(1), facts(text));
            }
            String list = String.join(",", apps.keySet());
            for (String app : apps.keySet()) {
                if (apps.size() == 1) alone(model.getKey(), list, app, apps.get(app));
                else if (!app.equals(UPDATER)) pair(model.getKey(), list, app, apps.get(UPDATER), apps.get(app));
            }
        }
        assertThat(asked.size()).isAtLeast(2);
    }

    @Test void theStandInHidesAnAppAsAndroidDoes() {
        PackageManager.APPS.put("a.plain", new PackageManager.App(false, false, Set.of()));
        PackageManager.APPS.put("b.plain", new PackageManager.App(false, false, Set.of()));
        PackageManager.APPS.put("c.system", new PackageManager.App(true, false, Set.of()));
        eq("a plain app does not see another", false, PackageManager.visible("a.plain", "b.plain"));
        eq("a plain app sees one of the system", true, PackageManager.visible("a.plain", "c.system"));
        eq("an app of the system sees a plain one", true, PackageManager.visible("c.system", "a.plain"));
    }

    /** An image whose only app with statistics is APP: its first ask ends the migration. */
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

    /** The updater and the projector app of one image. */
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
}
