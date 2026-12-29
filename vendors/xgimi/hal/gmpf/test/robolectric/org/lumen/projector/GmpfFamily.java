// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import java.io.IOException;

import org.lumen.menu.Model;

/** A family of gmpf projectors as a test plays its vendor: how its app starts, and its calls by the names of its stock. */
interface GmpfFamily {
    /** What the vendor is asked, by the name of its family's call. */
    enum Get {
        SOURCE, HDR, PICTURE_MODE, LAMP, LUMENS_MODE, BOOST, DARK, OPTION, GAME, FORMAT_3D, TO_2D, ASPECT, RANGE, EDID, MEMC, BRIGHTNESS,
        CONTRAST, SATURATION, SHARPNESS, SOUND, PROCESS, DTS, PUT_MODE, TEMPERATURE, NATIVE_FPS, NEW_USER_MODE, HDMI, TIMING, GAMUT, GAMMA, WB_POINT, COLORS,
        STYLE, RESET, SIGNAL
    }

    /** Nothing of the vendor of an earlier test is left. */
    void clean();

    /** What the app reads of {@code model} at its start. */
    void tables(Model model) throws IOException;

    /** The app of {@code s} starts and is connected. */
    void boot(GmpfSession s);

    /** The vendor reports a focus event. */
    void report(int type, String value);

    /** The vendor process dies. The next one answers once {@link Vendor#up} is true again. */
    void die();

    /** The call that reads {@code g}, null for one that the family does not have. */
    String call(Get g);

    /** 1920 x 1080 with {@code centiHz}, as the family's struct of getHdmiInfo has it. */
    int[] hdmi(int centiHz);

    /** The writes and the reads that answer them from then on: write, read, write, read. */
    String[] pairs();

    /** The vendor keeps everything else that a row of the menu writes: the professional settings, 3D, the light that goes off. */
    void keepsAll();

    /** The number at {@code i} of the arguments of "GmTv 165(5, 1, 20)". */
    static int argument(String call, int i) { return Integer.parseInt(call.substring(call.indexOf('(') + 1, call.length() - 1).split(", ")[i]); }
}
