// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;

import java.util.EnumMap;
import java.util.Map;

/**
 * One read of a gmpf projector for its menu: what the vendor answered and what the app keeps beside it. The answer behind a single row is found under the
 * row ({@link #value}), one that several rows are made of has a field. Null: this read failed, or the family has no such call. The state of the menu carries
 * it (MenuState.source), so the rules ({@link GmpfRules}) answer from the values that the user sees. Plain Java.
 */
final class Snapshot implements Cloneable {
    /** The vendor's input sources. */
    static final int MEDIA = 0, HDMI1 = 1, HDMI2 = 2;
    /** From this input rate (1/100 Hz) on the stock refuses the 120 Hz output (PictureViewModel getHDMIFrameRate). */
    static final int ULTRA120_INPUT_CENTI = 6_200;
    /** No game mode: the vendor did not say, or none waits for it. */
    static final int NONE = -1;

    private Map<FeatureId, Object> values = new EnumMap<>(FeatureId.class);

    Integer source, hdr, pictureMode, format3d, gameOption, soundEffect, soundProcess, putMode;
    /** getDlpLumensMode: the colour temperature, or the mode that a picture mode holds. */
    Integer lumensMode;
    Boolean to2d, dts, autoFlip;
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
    /** The professional picture settings were asked for: not while the stock keeps their page closed, where nobody can see them. */
    boolean professional;
    /** The projector has a setting that the option Same contrast and DBLE everywhere can hold. */
    boolean canHoldContrast;
    /** The screen of the HDR formats but Dolby Vision, {gain, size}, read only while one of them plays; null without the calls. */
    int[] hdrScreen;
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

    /** For one value that is read again: nobody sees half a read. */
    Snapshot copy() {
        try {
            Snapshot s = (Snapshot) clone();
            s.values = new EnumMap<>(values);
            s.pendingGame = NONE;
            return s;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    /** Null: this read failed. */
    void put(FeatureId row, Object value) { values.put(row, value); }

    /** The vendor's answer behind a row, null when it did not say. */
    Object value(FeatureId row) {
        return switch (row) {
            case PICTURE_MODE -> pictureMode;
            case PICTURE_COLOR_TEMP -> lumensMode;
            case SOUND_MODE -> soundEffect;
            case SOUND_ENHANCEMENT -> soundProcess;
            case GAME_SPEED -> gameOption;
            case KEYSTONE_REALTIME -> values.get(FeatureId.KEYSTONE_ON_MOVE);      // two names of one switch in the stock trees
            default -> values.get(row);
        };
    }

    /** A switch. */
    Boolean on(FeatureId row) { return (Boolean) value(row); }

    /** A step of a slider, or the vendor's number of an option. */
    Integer number(FeatureId row) { return (Integer) value(row); }

    /** What the sliders of one page are read as together. */
    int[] numbers(FeatureId row) { return (int[]) value(row); }

    /** The rows that have a value of their own. */
    Map<FeatureId, Object> values() { return values; }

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
