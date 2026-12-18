// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Host check of the colour temperature row (parity picture item 13, {@link ColorTempRule}): Office (12) and
 * Performance (15) keep the row with nothing marked, only a failed 175 hides it. sh test/picture/run.sh
 */
public final class ColorTempRuleTest {
    private static int failed, passed;

    private static void eq(String what, Object want, Object got) {
        if (String.valueOf(want).equals(String.valueOf(got))) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    public static void main(String[] a) throws Exception {
        // ---- listed temperatures (stock map 16, 17)
        eq("D65", 0, ColorTempRule.index(16));
        eq("Colour temp 1", 1, ColorTempRule.index(17));
        // ---- Office / Performance / custom / others: row stays, nothing marked, selectable
        for (int raw : new int[] {12, 15, 6, 0, 7, 8}) {
            eq("index " + raw, -1, ColorTempRule.index(raw));
            eq("known " + raw, true, ColorTempRule.known(true, raw));
            eq("shown " + raw, false, ColorTempRule.hidden(true, raw));
        }
        // ---- 175 failed alone: hidden; whole read failed: kept, not selectable
        eq("175 failed hidden", true, ColorTempRule.hidden(true, null));
        eq("175 failed not known", false, ColorTempRule.known(true, null));
        eq("read failed kept", false, ColorTempRule.hidden(false, null));
        eq("read failed not known", false, ColorTempRule.known(false, null));
        eq("no read index", -1, ColorTempRule.index(null));
        // ---- the wire list matches ColorTemp (row order = CT_ORDER)
        String src = new String(Files.readAllBytes(Paths.get(a[0], "../../../vendors/xgimi/hal/hidl-gmpf/src/org/lumen/projector/hal/ColorTemp.java")),
                StandardCharsets.UTF_8);
        eq("enum order", true, src.contains("D65(16), COLOR_TEMP_1(17), COLOR_TEMP_2(0);"));
        eq("3 wires", 3, ColorTempRule.WIRES.length);
        // ---- the RS 20 / T10 map (image_mode_3_color_temp: 16, 17, 0) has Colour temp 2; the Z9X map does not
        eq("short map: 0 marks nothing", -1, ColorTempRule.index(0, ColorTempRule.SHORT_MAP));
        eq("long map: 0 = Colour temp 2", 2, ColorTempRule.index(0, ColorTempRule.WIRES.length));
        eq("long map: 17", 1, ColorTempRule.index(17, ColorTempRule.WIRES.length));
        eq("long map: Office 12 marks nothing", -1, ColorTempRule.index(12, ColorTempRule.WIRES.length));
        // ---- the row value of a raw 175 per listed map (null = the short map), as the rules put it
        java.util.List<String> longMap = java.util.Arrays.asList("d65", "color_temp_1", "color_temp_2");
        java.util.List<String> shortMap = java.util.Arrays.asList("d65", "color_temp_1");
        Object[][] rows = {{16, null, "d65"}, {17, null, "color_temp_1"}, {0, null, ""}, {12, null, ""},
                {16, shortMap, "d65"}, {0, shortMap, ""}, {0, longMap, "color_temp_2"}, {17, longMap, "color_temp_1"},
                {15, longMap, ""}, {12, longMap, ""}, {null, longMap, ""}, {null, null, ""}};
        for (Object[] r : rows) {
            @SuppressWarnings("unchecked") java.util.List<String> l = (java.util.List<String>) r[1];
            eq("token " + r[0] + " of " + l, r[2], ColorTempRule.token((Integer) r[0], l));
        }
        eq("a token per wire", ColorTempRule.WIRES.length, ColorTempRule.TOKENS.length);
        // ---- Office label (stock "Colour temp 3" for lumens mode 12 only)
        eq("office 12", true, ColorTempRule.isOffice(12));
        eq("performance 15", false, ColorTempRule.isOffice(15));
        eq("D65 not office", false, ColorTempRule.isOffice(16));
        eq("no read not office", false, ColorTempRule.isOffice(null));

        System.out.println("ColorTempRuleTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
