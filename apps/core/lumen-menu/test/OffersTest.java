// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * The adapter gate of a write (ProjectorFeatures.offers, FeatureId.row) on every profile: implemented() names rows (the
 * contract: every feature of the profile), a picture slider passes by its picture.pq row. Z9X HB 2026-11-30: its gate
 * checked the slider item itself, so every brightness, contrast, saturation and sharpness step was refused unseen; the
 * sharpness showed 13 under the finger and 50 again once the brightness moved. The user's sequence runs here on a
 * stand-in device that keeps what the gate lets through, for every profile. java org.lumen.menu.OffersTest &lt;gsi root&gt;.
 */
public final class OffersTest {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL " + what); }
    }

    /** A device as the adapters answer: a write the gate refuses changes nothing, the rest is stored and read back. */
    private static final class Store {
        final Set<FeatureId> implemented;
        final Map<FeatureId, Integer> values = new HashMap<>();

        Store(Set<FeatureId> implemented) { this.implemented = implemented; }

        boolean set(FeatureId f, int v) {
            if (!ProjectorFeatures.offers(implemented, f)) return false;
            values.put(f, v);
            return true;
        }
    }

    public static void main(String[] a) throws Exception {
        for (FeatureId f : FeatureId.values()) {
            check(f.parent == null ? f.row() == f : f.row() == f.parent && f.row() == FeatureId.PICTURE_PQ,
                    f + ": its row is " + (f.parent == null ? "itself" : "picture.pq"));
        }
        Set<FeatureId> none = EnumSet.noneOf(FeatureId.class);
        check(!ProjectorFeatures.offers(none, FeatureId.PQ_SHARPNESS), "no picture.pq row: no slider offered");
        check(!ProjectorFeatures.offers(null, FeatureId.PICTURE_MODE), "no implemented set: nothing offered");
        check(!ProjectorFeatures.offers(EnumSet.of(FeatureId.PICTURE_PQ), null), "no feature: nothing offered");
        int profiles = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(Paths.get(a[0], "devices"))) {
            for (Path d : ds) {
                Path j = d.resolve("menu.json");
                if (!Files.isRegularFile(j)) continue;
                MenuProfile p = MenuProfile.parse(new String(Files.readAllBytes(j), StandardCharsets.UTF_8));
                if (!p.ok()) continue;
                profiles++;
                String c = d.getFileName().toString();
                Set<FeatureId> rows = p.features();
                for (FeatureId f : rows) check(ProjectorFeatures.offers(rows, f), c + ": row " + f + " offered");
                for (FeatureId f : FeatureId.values()) {
                    if (f.parent == null && !rows.contains(f)) check(!ProjectorFeatures.offers(rows, f), c + ": " + f + " not offered");
                }
                if (!rows.contains(FeatureId.PICTURE_PQ)) continue;
                for (String it : p.items(FeatureId.PICTURE_PQ)) {
                    FeatureId f = FeatureId.pq(it);
                    check(f != null && !rows.contains(f), c + ": the profile names the row, never the slider " + it);
                    check(ProjectorFeatures.offers(rows, f), c + ": slider " + it + " offered by its picture.pq row");
                }
                Store dev = new Store(rows);
                for (String it : p.items(FeatureId.PICTURE_PQ)) dev.values.put(FeatureId.pq(it), 50);
                boolean sharp = dev.set(FeatureId.PQ_SHARPNESS, 13), bright = dev.set(FeatureId.PQ_BRIGHTNESS, 49);
                check(sharp && bright && dev.values.get(FeatureId.PQ_SHARPNESS) == 13 && dev.values.get(FeatureId.PQ_BRIGHTNESS) == 49,
                        c + ": sharpness 13, then brightness 49: both taken, the sharpness stays 13 " + dev.values);
            }
        }
        check(profiles >= 20, "profiles read: " + profiles);
        System.out.println("OffersTest: " + pass + " passed, " + fail + " failed (" + profiles + " profiles)");
        if (fail > 0) System.exit(1);
    }
}
