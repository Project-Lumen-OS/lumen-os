// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

/**
 * Lumen 1.0.8, parity picture item 13: the colour temperature row of the Picture page. IGmpf 175 is the DLP lumens
 * mode, read raw (Snapshot.lumensMode). The stock G0082 node image_mode_3_color_temp_dapeng lists D65 = 16 and Colour
 * temp 1 = 17 (picture.json); Office (12) and Performance (15) are neither, and stock still shows the row with no
 * option marked (BrightFactory.setColorTemp): Office with the label "Colour temp 3", Performance empty (Lumen: the
 * dash); D65 is one key away. Hidden only when 175 itself failed (rule: hide, never disable). The RS 20 and T10
 * node image_mode_3_color_temp adds Colour temp 2 = 0; each line lists its own map (menu.json options). Plain Java:
 * sh test/picture/run.sh
 */
final class ColorTempRule {
    /**
     * Row order = ColorTemp order: D65, Colour temp 1 (the Z9X map image_mode_3_color_temp_dapeng), Colour temp 2
     * (the RS 20 and T10 map image_mode_3_color_temp adds lumens mode 0).
     */
    static final int[] WIRES = {16, 17, 0};
    /** The option token of each of {@link #WIRES} (menu.json picture.color_temp options). */
    static final String[] TOKENS = {"d65", "color_temp_1", "color_temp_2"};
    /** The short map (image_mode_3_color_temp_dapeng: D65 and Colour temp 1 only): the first two wires. */
    static final int SHORT_MAP = 2;
    /** Lumens mode of the Office picture mode (stock DisplayHelper). */
    static final int OFFICE = 12;

    private ColorTempRule() {}

    /** Option index of a raw 175 value in the Z9X map; -1 = none marked (12, 15, 0, anything not listed, or no read). */
    static int index(Integer raw) {
        return index(raw, SHORT_MAP);
    }

    /** Option index of a raw 175 value among the first {@code wires} of {@link #WIRES}; -1 = none marked. */
    static int index(Integer raw, int wires) {
        if (raw == null) return -1;
        for (int i = 0; i < Math.min(wires, WIRES.length); i++) if (WIRES[i] == raw) return i;
        return -1;
    }

    /** Selectable whenever 175 answered, whatever the lumens mode. */
    static boolean known(boolean ok, Integer raw) {
        return ok && raw != null;
    }

    /** GONE only when the read worked but 175 failed; while the whole read failed the row stays (disabled). */
    static boolean hidden(boolean ok, Integer raw) {
        return ok && raw == null;
    }

    /**
     * The option token of a raw 175 value: the one of {@link #TOKENS} whose wire it is when the line lists it
     * ({@code listed} null = the short map), else "" (nothing marked: Office, Performance, a mode of another map).
     */
    static String token(Integer raw, java.util.List<String> listed) {
        int i = index(raw, TOKENS.length);
        if (i < 0) return "";
        boolean shown = listed != null ? listed.contains(TOKENS[i]) : i < SHORT_MAP;
        return shown ? TOKENS[i] : "";
    }

    /** The Office lumens mode: stock labels the row "Colour temp 3". */
    static boolean isOffice(Integer raw) {
        return raw != null && raw == OFFICE;
    }
}
