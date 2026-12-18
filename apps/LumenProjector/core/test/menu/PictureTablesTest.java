// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * The model's picture tables (panel/PictureTables, model data devices/<code>/hal/picture_modes.tsv): the image
 * model's file read as the stock tree gives it, a second model's file replacing it (the menu's option tables are live
 * views), every broken row refused with the rows read before kept, and no file = no options.
 *
 *   java -cp ... org.lumen.projector.panel.PictureTablesTest <the model's picture_modes.tsv>
 */
public final class PictureTablesTest {
    private static int pass, fail;

    private static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) pass++;
        else { fail++; System.out.println("FAIL " + what + ": want " + want + ", got " + got); }
    }

    private static List<Object> list(Map<String, Integer> m) {
        List<Object> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : m.entrySet()) { out.add(e.getKey()); out.add(e.getValue()); }
        return out;
    }

    private static void refused(String what, String text) {
        Map<String, Integer> before = PictureTables.rows(FeatureId.PICTURE_MODE);
        try {
            PictureTables.load(text);
            eq(what + " refused", "IllegalArgumentException", "loaded");
        } catch (IllegalArgumentException e) {
            pass++;
        }
        eq(what + ": the rows read before stay", before, PictureTables.rows(FeatureId.PICTURE_MODE));
    }

    public static void main(String[] a) throws Exception {
        String model = new String(Files.readAllBytes(Paths.get(a[0])), StandardCharsets.UTF_8);
        Map<String, Integer> view = PictureTables.view(FeatureId.PICTURE_MODE);

        // ---- no file: no options
        PictureTables.load("# nothing\n");
        eq("no rows, no picture modes", 0, view.size());

        // ---- the image model's stock tree (dapengse: newsettings node data, tree order)
        PictureTables.load(model);
        eq("picture modes", Arrays.asList("ai", 10, "standard", 1, "sport", 9, "color_accuracy", 29, "hdr_vivid", 26,
                "performance", 5), list(PictureTables.rows(FeatureId.PICTURE_MODE)));
        eq("user mode bases", Arrays.asList("standard", 1, "sport", 9, "color_accuracy", 29),
                list(PictureTables.rows(FeatureId.PICTURE_CUSTOM_BASE)));
        eq("colour temperatures", Arrays.asList("standard", 0, "movie", 16),
                list(PictureTables.rows(FeatureId.PICTURE_COLOR_TEMP)));
        eq("the live view reads the model's rows", PictureTables.rows(FeatureId.PICTURE_MODE), view);
        eq("the view's order is the file's", Arrays.asList(10, 1, 9, 29, 26, 5), new ArrayList<>(view.values()));
        eq("a feature without a table has no rows", 0, PictureTables.rows(FeatureId.PICTURE_MEMC).size());

        // ---- another model's tree replaces it: value 1 is its movie mode (mengqinpro), no standard mode
        PictureTables.load("picture.mode\tai\t10\timage_mode_ai\npicture.mode\tvivid\t28\timage_mode_dynamics\n"
                + "picture.mode\tmovie\t1\timage_mode_movice_v3\npicture.color_temp\tmovie\t16\n");
        eq("the other model's modes", Arrays.asList("ai", 10, "vivid", 28, "movie", 1), list(view));
        eq("the other model has no standard", null, view.get("standard"));
        eq("the other model has no user mode base", 0, PictureTables.rows(FeatureId.PICTURE_CUSTOM_BASE).size());

        // ---- broken rows: refused, nothing half read
        PictureTables.load(model);
        refused("an unknown table", "picture.memc\toff\t0\n");
        refused("a token twice", "picture.mode\tai\t10\npicture.mode\tai\t11\n");
        refused("a value twice", "picture.mode\tai\t10\npicture.mode\tsport\t10\n");
        refused("a value that is no number", "picture.mode\tai\tten\n");
        refused("a negative value", "picture.mode\tai\t-1\n");
        refused("a token with upper case", "picture.mode\tAi\t10\n");
        refused("two columns", "picture.mode\tai\n");
        refused("five columns", "picture.mode\tai\t10\tnode\tmore\n");
        refused("a bad row after good ones", "picture.mode\tai\t10\npicture.mode\tsport\t9\npicture.mode\n");
        eq("the model's rows after the refusals", Arrays.asList(10, 1, 9, 29, 26, 5), new ArrayList<>(view.values()));

        System.out.println("PictureTablesTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
