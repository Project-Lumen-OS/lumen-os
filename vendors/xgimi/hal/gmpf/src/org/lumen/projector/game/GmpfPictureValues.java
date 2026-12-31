// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import org.lumen.aipq.DynamicBlack;
import org.lumen.aipq.HdrScreen;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HsyType;
import org.lumen.projector.hal.PqItem;
import org.lumen.projector.hal.WbItem;
import org.lumen.projector.picture.ContrastHold;

/** {@link PictureValues} over the two clients of the gmpf projectors. */
final class GmpfPictureValues implements PictureValues {
    private final GmpfClient g;
    private final Gmpf2Client g2;

    GmpfPictureValues(GmpfClient g, Gmpf2Client g2) {
        this.g = g;
        this.g2 = g2;
    }

    @Override public int single(int item) throws Exception { return item < WHITE ? g.getPq(PqItem.values()[item]) : g.getWb(WbItem.values()[item - WHITE]); }

    @Override public void setSingle(int item, int value) throws Exception {
        if (item < WHITE) g.setPq(PqItem.values()[item], value);
        else g.setWb(WbItem.values()[item - WHITE], value);
    }

    @Override public int[] levels() { return Gmpf2Client.WB_POINTS; }

    @Override public int[] point(int level) throws Exception { return g2.getMultiPointWb(level); }

    @Override public void setPoint(int level, int red, int green, int blue) throws Exception { g2.setMultiPointWb(level, red, green, blue); }

    @Override public int[] colors(int kind) throws Exception { return g2.getHsyColorModel(HsyType.values()[kind]); }

    @Override public void setColors(int kind, int[] all) throws Exception { g2.setHsyColorModel(HsyType.values()[kind], all); }

    /** The switch, and the level where the stock has one. */
    @Override public int[] black() throws Exception {
        if (!g2.hasDynamicBlack()) return null;
        int on = g2.getDynamicBlack() ? 1 : 0;
        return g2.hasDynamicBlackLevel() ? new int[] {on, g2.getDynamicBlackLevel()} : new int[] {on};
    }

    @Override public void setBlack(int[] was) throws Exception {
        boolean on = was[0] == 1;
        if (g2.getDynamicBlack() != on) g2.setDynamicBlack(on);
        if (was.length > 1 && DynamicBlack.isLevel(was[1]) && g2.getDynamicBlackLevel() != was[1]) g2.setDynamicBlackLevel(was[1]);
    }

    @Override public void blackReset(boolean everywhere) { ContrastHold.blackReset(g, g2, everywhere); }

    /** Where the stock has the page of the HDR screen, and only while it is there. */
    @Override public void screenAgain() throws Exception {
        if (g2.hasScreen() && HdrScreen.shown(g.getHdrType(), false)) HdrScreen.GMPF.again(g2);
    }
}
