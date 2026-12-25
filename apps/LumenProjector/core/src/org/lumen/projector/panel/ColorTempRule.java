// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

/**
 * When the colour temperature row of the Picture page is there. IGmpf 175 is the DLP lumens mode, read raw
 * (Snapshot.lumensMode); which of its values are colour temperatures is the model's table (picture/PictureModes). Office
 * (12) and Performance (15) are none, and stock still shows the row with no option marked (BrightFactory.setColorTemp):
 * Office with the label "Colour temp 3", Performance empty; an option is one key away. Hidden only when 175 itself failed
 * (rule: hide, never disable). Plain Java.
 */
final class ColorTempRule {
    /** Lumens mode of the Office picture mode (stock DisplayHelper). */
    static final int OFFICE = 12;

    private ColorTempRule() {}

    /** Selectable whenever 175 answered, whatever the lumens mode. */
    static boolean known(boolean ok, Integer raw) {
        return ok && raw != null;
    }

    /** GONE only when the read worked but 175 failed; while the whole read failed the row stays (disabled). */
    static boolean hidden(boolean ok, Integer raw) {
        return ok && raw == null;
    }

    /** The Office lumens mode: stock labels the row "Colour temp 3". */
    static boolean isOffice(Integer raw) {
        return raw != null && raw == OFFICE;
    }
}
