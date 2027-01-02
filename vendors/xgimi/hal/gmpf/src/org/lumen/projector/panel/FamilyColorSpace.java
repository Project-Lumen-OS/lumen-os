// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.RemoteException;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

import org.lumen.core.ColorSpaceCap;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.Family;
import org.lumen.projector.Hal;
import org.lumen.projector.hal.ColorSpace;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.picture.ContrastHold;

/**
 * Lumen Core's colour space control (capability "colorspace", Core API 12) on the gmpf families (Z9X, RS 20, Z9X HB): beside the
 * menu's row picture.gamut, because the Auto colour space module looks at every signal, also in the picture modes where the stock
 * keeps the professional page closed, and has kept its values by these names of the picture modes. The same calls as the row
 * (GMPF 111 read / 112 write), on Core's thread through Hal.readNow, with the family's own stock refusals ({@code
 * Family.proColorSpaceRefusal}: the Office and Boost rules of the Z9X, Boost and the AI picture modes of the HB). A refusal comes
 * back as its reason. The label of the source is the receiver's report (the family's signal rows have hdmi_format), see
 * ColorSpaceFacts; Core offers the capability only then. Handed to Core by GmpfModules before LumenCore.start.
 */
public final class FamilyColorSpace implements ColorSpaceCap.Path {
    static final String TAG = "LumenColorSpace";
    /** The picture modes the vendor stores a colour space for (0..40). */
    static final int MODES = 40;

    /** A step of the start (GmpfModules), before LumenCore.start. Without it Core looks for the row of the menu, and where that is off too it offers no color space. */
    public static void install() {
        if (!Family.colorSpace()) {
            Log.i(TAG, "no color space for Lumen Core: the stock of this model has no such setting");
            return;
        }
        org.lumen.core.android.LumenCore.colorSpace(new FamilyColorSpace());
    }

    @Override public List<String> options() {
        return new ArrayList<>(GmpfTables.GAMUT.wires.keySet());
    }

    /** The colour space of the input on screen and the picture mode (GMPF 111 with 696 and 666). */
    @Override public String[] state() throws Exception {
        return Hal.readNow((g, g2) -> {
            int src = g.getCurrentInputSource();
            int pm = g.getPictureModeRaw();
            String mode = "pm" + pm;
            if (pm < 0 || pm > MODES) return new String[] {null, mode};
            return new String[] {GmpfTables.GAMUT.token(g.getColorSpaceRaw(source(src), pm)), mode};
        });
    }

    /** The stock lens mutex, shared by both write paths and the Auto colour space capability. HAL thread. */
    public static boolean boostRefused(Gmpf2Client g2) throws RemoteException {
        boolean step = Family.boostStep();
        return BoostRules.refusesColorSpace(step ? g2.isBoost() : null, step);
    }

    /** Lens switchability only; the write checks the family's separate picture-mode refusal. */
    @Override public Boolean switchable() throws Exception {
        return Hal.readNow((g, g2) -> !boostRefused(g2));
    }

    @Override public String write(String token) throws Exception {
        ColorSpace cs = GmpfTables.colorSpace(token);
        if (cs == null) return CoreProtocol.COLORSPACE_NOT_A_VALUE;
        return Hal.readNow((g, g2) -> {
            String why = Family.proColorSpaceRefusal(g, g2, g.getPictureModeRaw());
            if (why != null) {
                Log.i(TAG, "112 refused: " + why);
                return why;
            }
            g.setColorSpace(cs);
            ContrastHold.mutex(g, g2);
            return null;
        });
    }

    /** Per-input picture tables: HDMI 1 / 2 as is, every other input 0 (stock PictureManager). */
    static int source(int src) {
        return src == GmpfClient.SOURCE_HDMI1 || src == GmpfClient.SOURCE_HDMI2 ? src : 0;
    }
}
