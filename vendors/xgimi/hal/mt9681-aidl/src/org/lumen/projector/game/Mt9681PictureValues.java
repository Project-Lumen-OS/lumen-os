// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.ColorGmpf;
import org.lumen.projector.hal.StereoGmpf;
import org.lumen.projector.picture.ColorSequences;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PictureHoldTable;
import org.lumen.projector.picture.PicturePageSequences;

import java.util.Set;

/** {@link PictureValues} over the calls of the MT9681 projectors: the picture page, the colour pages, the dynamic black page, the HDR screen. */
public final class Mt9681PictureValues implements PictureValues {
    private final PictureHal hal;
    private final ColorGmpf color;
    private final StereoGmpf stereo;
    private final Set<FeatureId> rows;

    /** {@code rows}: what this unit's menu has. */
    public Mt9681PictureValues(PictureHal hal, ColorGmpf color, StereoGmpf stereo, Set<FeatureId> rows) {
        this.hal = hal;
        this.color = color;
        this.stereo = stereo;
        this.rows = rows;
    }

    @Override public int single(int item) throws Exception { return item < WHITE ? hal.pictureGet(PictureHal.Item.values()[item]) : color.wb2(item - WHITE); }

    @Override public void setSingle(int item, int value) throws Exception {
        if (item < WHITE) hal.pictureSet(PictureHal.Item.values()[item], value);
        else color.wb2Set(item - WHITE, value);
    }

    @Override public int[] levels() { return ColorSequences.WB_LEVELS; }

    @Override public int[] point(int level) throws Exception { return color.wbPoint(level); }

    @Override public void setPoint(int level, int red, int green, int blue) throws Exception { color.wbPointSet(level, red, green, blue); }

    @Override public int[] colors(int kind) throws Exception {
        byte[] b = color.hsy(kind);
        if (b == null) return null;
        int[] out = new int[b.length];
        for (int i = 0; i < b.length; i++) out[i] = b[i];
        return out;
    }

    @Override public void setColors(int kind, int[] all) throws Exception {
        byte[] b = new byte[all.length];
        for (int i = 0; i < all.length; i++) b[i] = (byte) all[i];
        color.hsySet(kind, b);
    }

    /** The switch (174) and, where the stock has a row of it, its level (175). */
    @Override public int[] black() throws Exception {
        if (!rows.contains(FeatureId.PICTURE_DB_SWITCH) && !rows.contains(FeatureId.PICTURE_DYNAMIC_BLACK)) return null;
        int on = hal.dynamicBlack();
        return rows.contains(FeatureId.PICTURE_DB_LEVEL) || rows.contains(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL) ? new int[] {on, hal.dynamicBlackLevel()} : new int[] {on};
    }

    @Override public void setBlack(int[] was) throws Exception {
        boolean on = PicturePageSequences.dynamicBlackOn(was[0]);
        // no choice of the user: under an add-on what was read is its off, and the user's own stays owed
        if (PicturePageSequences.dynamicBlackOn(hal.dynamicBlack()) != on) PicturePageSequences.dynamicBlackSet(hal, on);
        if (was.length > 1 && was[1] >= PictureHal.DYNAMIC_BLACK_LOW && hal.dynamicBlackLevel() != was[1]) hal.dynamicBlackLevelSet(was[1]);
    }

    @Override public void blackReset(boolean everywhere) { PictureHoldTable.blackReset(hal, stereo, everywhere); }

    /** Only while the page of the HDR screen is there (78). */
    @Override public void screenAgain() throws Exception {
        if (rows.contains(FeatureId.PICTURE_HDR_SCREEN_SIZE) && ColorSequences.hdrPageShown(color.hdrType())) ColorSequences.SCREEN.again(color);
    }
}
