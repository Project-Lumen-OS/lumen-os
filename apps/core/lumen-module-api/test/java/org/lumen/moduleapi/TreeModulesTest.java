// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import static com.google.common.truth.Truth.assertThat;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The Store modules of the tree (apps/modules/<id>): each one's rows file parses (a bad file would show nothing on a
 * projector), every title and label it names is a string of the module in English and Russian, and a screen row's
 * activity is declared by the module's manifest, guarded by MODULE_HOST so only the menu opens it.
 */
public final class TreeModulesTest {
    static File root() { return new File(System.getProperty("lumen.gsi")); }

    static String read(File f) throws Exception { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }

    static List<String> names(File strings) throws Exception {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("<string name=\"([a-z0-9_]+)\"").matcher(read(strings));
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /**
     * The string names a module's APK holds in one values folder: its own res, and the res of every Lumen module its
     * recipe layers in (app.layers `module NAME` = apps/core/NAME; lumen-hdmi-report brings its texts that way).
     */
    static List<String> names(File m, String values) throws Exception {
        List<String> out = new ArrayList<>(names(new File(m, "res/" + values + "/strings.xml")));
        File layers = new File(m, "app.layers");
        if (!layers.isFile()) return out;
        for (String line : read(layers).split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 2 || !f[0].equals("module")) continue;
            File[] xs = new File(root(), "apps/core/" + f[1] + "/res/" + values).listFiles((d, n) -> n.endsWith(".xml"));
            if (xs != null) for (File x : xs) out.addAll(names(x));
        }
        return out;
    }

    @Test
    public void everyModuleIsWhole() throws Exception {
        File[] mods = new File(root(), "apps/modules").listFiles(File::isDirectory);
        assertThat(mods).isNotNull();
        assertThat(mods.length).isAtLeast(1);
        for (File m : mods) {
            File rows = new File(m, "assets/" + CoreProtocol.ROWS_ASSET);
            assertThat(rows.isFile()).isTrue();
            ModuleRows r = ModuleRows.parse(read(rows));
            assertThat(r.rows()).isNotEmpty();                                   // every module declares its rows
            String manifest = read(new File(m, "AndroidManifest.xml"));
            String pkg = manifest.replaceAll("(?s).*package=\"([^\"]+)\".*", "$1");
            assertThat(pkg).startsWith("org.lumen.module.");
            if (r.runs()) {
                // a module that runs while its run row is on (Dynamic laser, Turn off light on black frames): its service
                // of the run action, which only this image's platform-signed apps (Core) may bind, and the Core permission
                assertThat(manifest).contains("android:name=\"" + CoreProtocol.ACTION_RUN + "\"");
                assertThat(manifest).contains("android:permission=\"" + CoreProtocol.HOST_PERMISSION + "\"");
            }
            if (!new File(m, "res/values/strings.xml").isFile()) {
                // a module whose texts come from the menu's own string files (its recipe takes them, every locale)
                assertThat(manifest).contains("android:name=\"" + CoreProtocol.PERMISSION + "\"");
                continue;
            }
            List<String> en = names(m, "values");
            List<String> ru = names(m, "values-ru");
            assertThat(manifest).contains("android:name=\"" + CoreProtocol.PERMISSION + "\"");
            for (ModuleRows.Row row : r.rows()) {
                assertThat(en).contains(row.title);
                assertThat(ru).contains(row.title);
                if (row.summary() != null) {
                    assertThat(en).contains(row.summary());
                    assertThat(ru).contains(row.summary());
                }
                for (String label : row.options.values()) {
                    assertThat(en).contains(label);
                    assertThat(ru).contains(label);
                }
                String a = row.activity(pkg);
                if (row.kind == ModuleRows.Kind.SCREEN) {
                    assertThat(a).startsWith(pkg + ".");
                    String local = a.substring(pkg.length());
                    Matcher act = Pattern.compile("(?s)<activity[^>]*android:name=\"" + Pattern.quote(local) + "\"[^>]*>")
                            .matcher(manifest);
                    assertThat(act.find()).isTrue();
                    assertThat(act.group()).contains("android:permission=\"" + CoreProtocol.HOST_PERMISSION + "\"");
                }
            }
        }
    }
}
