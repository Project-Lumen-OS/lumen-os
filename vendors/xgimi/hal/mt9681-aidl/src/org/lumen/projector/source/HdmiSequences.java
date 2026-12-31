// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.HdmiGmpf;

/**
 * The stock HDMI call sequences of the menu (plain Java, host-tested by Mt9681HdmiRowsTest). Worker thread only
 * (Gmpf refuses the main thread). The rows of the input act only while TV 4 getCurrentInputSource reads an HDMI input (Mt9681HdmiRows):
 * the stock rows live on the input's own signal page, and the vendor applies EDID and range to the input on
 * screen (setEdidVersion takes no port).
 */
public final class HdmiSequences {
    private HdmiSequences() {}

    /**
     * HDMI mode, stock SignalManager.setHdmiVersion through gmuiapi (lumen-hdmi EdidModes): TV 40 with the row's value
     * (Compatible 0, Enhanced 1) unless TV 39 reads it already, then TV 39 again. Returns the TV 39 read after.
     */
    public static int edidSet(HdmiGmpf h, int row) throws Exception {
        if (HdmiGmpf.EDID.needsWrite(h.edidVersion(), row)) h.edidVersionSet(HdmiGmpf.EDID.wire(row));
        return h.edidVersion();
    }

    /** eARC, stock VoiceRepository.setEarcSound: TV 65 setEARCEnable(z), read back TV 66. */
    public static boolean earcSet(HdmiGmpf h, boolean on) throws Exception {
        h.earcSet(on);
        return h.earc();
    }

    /** The picture mode id stock checkImageRatioMutex refuses the aspect ratio in (GmTvManager 34 reads 4). */
    public static final int GAME_PICTURE_MODE = 4;

    /**
     * Stock SettingMutexManager.checkImageRatioMutex, first rule: no aspect ratio in the game picture mode (34 reads 4)
     * or while the game mode is on (148), toast image_ratio_game_mode_tip.
     */
    public static boolean aspectGameRefused(int pictureMode, int[] gameProp) {
        return pictureMode == GAME_PICTURE_MODE || GameState.running(gameProp);
    }

    /**
     * The game mode is on and an HDMI input is on screen (148, then 4). It can be switched only there, so a state that the
     * vendor would keep beyond the input must not close the picture rows: nothing could open them again.
     */
    public static boolean gameHere(HdmiGmpf h) throws Exception {
        return GameState.running(h.gameProp()) && HdmiRules.isHdmi(h.currentInputSource());
    }

    /**
     * HDMI aspect ratio, stock PictureRepository.setImageRatio: nothing sent when 36 already reads the value, else 35(value); then the read.
     */
    public static int aspectSet(HdmiGmpf h, int value) throws Exception {
        if (h.aspect() != value) h.aspectSet(value);
        return h.aspect();
    }
}
