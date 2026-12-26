// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;

/**
 * One read of a gmpf projector for its menu: what the vendor answered ({@link SnapshotReader}; null: this read failed, or the
 * family has no such call) and what the app keeps beside it. The state of the menu carries it (MenuState.source), so the rules
 * ({@link GmpfRules}) answer from the values that the user sees. Plain Java.
 */
final class Snapshot implements Cloneable {
    /** The vendor's input sources. */
    static final int MEDIA = 0, HDMI1 = 1, HDMI2 = 2;
    /** From this input rate (1/100 Hz) on the stock refuses the 120 Hz output (PictureViewModel getHDMIFrameRate). */
    static final int ULTRA120_INPUT_CENTI = 6_200;
    /** No game mode: the vendor did not say, or none waits for it. */
    static final int NONE = -1;

    Integer source, hdr, pictureMode, lamp, memc, format3d, gameOption, aspect, soundEffect, soundProcess, putMode, hdmiRange, edid;
    /** getDlpLumensMode: the colour temperature, or the mode that a picture mode holds. */
    Integer lumensMode;
    /** In the order of PqItem: brightness, contrast, saturation, sharpness. */
    final Integer[] pq = new Integer[4];
    Boolean to2d, dts, eye, curtain, obstacle, keystoneOnPower, keystoneOnMove, smartFocus, autoFlip, boost, aiContrast, superRes, ultra120,
            nativeFps, leveling, earc, allm, powerOnAc, autoSwitch;
    /** Whole degrees Celsius. */
    Integer temperature;
    /** The rate of the HDMI signal in 1/100 Hz, null for a signal that cannot be. */
    Integer hdmiRate;
    /** GameState.mode() of the input on screen and whether the game runs; null when the vendor's two answers do not fit. */
    Integer gameMode;
    Boolean gameRuns;
    /** The HDMI app shows a port; null: it did not say. */
    Boolean hdmiShown;
    /** The output path is reported to the vendor (DTS can run), and the last one confirmed: 0 the speaker, -1 none. */
    boolean pathReported;
    int path = -1;
    /** What the {@link #pictureMode} answer is on this model. */
    PictureNow picture = GmpfRules.UNREAD;
    /** The professional picture settings; null while the stock keeps their page closed, where nobody can see them. */
    ProValues pro;

    // ---- rows of one family (its own rows read them)
    /** The base of the user's picture mode in use, the strength of the colours for older eyes, the rainbow reduction. */
    Integer customBase;
    String elderColor;
    Boolean antiRbe;
    /** The option of the style filter, and the screen of Dolby Vision, read only while that plays. */
    String styleFilter;
    Integer dolbySize, dolbyGain;
    /** The screen of the other HDR formats, {gain, size}, read only while one of them plays; null without the calls. */
    int[] hdrScreen;
    /** The options of Lumen for 3D where the projector has the calls behind them. */
    Boolean dbleOff3d, nativeFpsOff3d;
    /** The fans for thin air, and power saving: where the menu of the model has the row. */
    Boolean highAltitude, eco;
    /** The page of the serial port, where the menu of the model has it. */
    MenuState serial;

    // ---- what the app keeps
    /** A game mode just set, shown until the vendor answers it. */
    int pendingGame = NONE;
    /** The sound mode that AI sound uses now. */
    int aiSound = 1;
    /** The name of the preset of the current sound mode, a string resource; null while the equalizer cannot work. */
    String equalizer;
    /** The option Same contrast and DBLE everywhere is on. */
    boolean holdsContrast;
    /** The colour that the sliders of the colour correction change, in the order of GmpfTables.COLORS. */
    int color;
    /** Nothing was read, only what the app keeps is known. */
    boolean failed;

    /** The same read with other professional values. */
    Snapshot with(ProValues read) {
        try {
            Snapshot s = (Snapshot) clone();
            s.pro = read;
            s.pendingGame = NONE;
            return s;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    /** HDMI by the vendor's source or by the HDMI app. */
    boolean onHdmi() { return source != null && (source == HDMI1 || source == HDMI2) || Boolean.TRUE.equals(hdmiShown); }

    /** No HDMI by both. */
    boolean offHdmi() { return source != null && source == MEDIA && Boolean.FALSE.equals(hdmiShown); }

    /** Top speed is chosen (getGameModeOption 2 or 3) and no answer says that no game runs. */
    boolean topSpeedRuns() { return gameOption != null && (gameOption == 2 || gameOption == 3) && !Boolean.FALSE.equals(gameRuns); }

    /**
     * The game mode runs for the input on screen; null: not known. A state that the vendor goes on telling over the apps is none: it can be
     * switched off only on HDMI, so nothing may be closed for it there.
     */
    Boolean gameHere() { return gameRuns == null ? null : (Boolean) (gameRuns && onHdmi()); }

    /** The game mode is on for the picture: the vendor's game picture, else its state on HDMI. */
    boolean gamePicture() { return pictureMode != null && pictureMode == PictureNow.GAME_ID || Boolean.TRUE.equals(gameHere()); }

    /** The game mode that the menu shows: the vendor's on HDMI, or the one just set; {@link #NONE} without one. */
    int shownGameMode() {
        if (!onHdmi() || gameMode == null) return NONE;
        return pendingGame >= 0 ? pendingGame : gameMode;
    }

    boolean slowerThan62Hz() { return hdmiRate != null && hdmiRate < ULTRA120_INPUT_CENTI; }
}
