// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.hal.HsyType;
import org.lumen.projector.hal.WbItem;

/**
 * What the vendor answered for the professional picture settings, a part of a {@link Snapshot}. Null: this read failed, or the
 * family has no such call. The step of a slider reads its own value again into a copy, so that nobody sees half a read. Plain Java.
 */
final class ProValues implements Cloneable {
    Integer colorSpace, gamma, localContrast, noise;
    Boolean colorOpt, hdrMapping, dynamicContrast, dynamicBlack;
    /** The level of the dynamic black where the stock has it in steps, and the place of its tuning. */
    String blackLevel;
    Integer blackTuning;
    /** The projector has a setting that the option Same contrast and DBLE everywhere can hold. */
    boolean holds;
    /** The 2-point white balance, in the order of WbItem. */
    private Integer[] wb = new Integer[WbItem.values().length];
    /** Per HsyType the values of the seven colours. */
    private int[][] colors = new int[HsyType.values().length][];
    /** The grey level of the 11-point white balance that was read, in percent, and its red, green and blue. */
    int level;
    int[] point;

    Integer wb(WbItem i) { return wb[i.ordinal()]; }

    void wb(WbItem i, Integer value) { wb[i.ordinal()] = value; }

    /** Whether one of the six was read: without them there is no page of the 2-point white balance. */
    boolean anyWb() {
        for (Integer v : wb) if (v != null) return true;
        return false;
    }

    int[] colors(HsyType t) { return colors[t.ordinal()]; }

    void colors(HsyType t, int[] values) { colors[t.ordinal()] = values; }

    /** Hue, saturation and lightness were read: the page of the colour correction needs all three. */
    boolean allColors() {
        for (int[] v : colors) if (v == null) return false;
        return true;
    }

    ProValues copy() {
        try {
            ProValues p = (ProValues) clone();
            p.wb = wb.clone();
            p.colors = colors.clone();
            return p;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }
}
