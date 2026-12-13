// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.hdmi.EdidModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.GamePictureOption;
import org.lumen.projector.game.GamePicture;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;

import static org.lumen.menu.utils.MenuValues.indexOf;
import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.x50.projector.X50MenuTokens.*;

/**
 * HDMI rows (range, EDID, aspect ratio, game mode, ALLM, game speed): read and written only on an HDMI input. The Lumen
 * option Allow original frame rate in game mode on the Game page (X50GameFrame) is read and written on any input.
 */
final class X50HdmiRows extends X50Rows {
    X50HdmiRows(X50RowsEnv env) { super(env); }

    void readRows(MenuState.Builder b) {
        if (frameGameRow()) b.on(FeatureId.GAME_NATIVE_FPS, PictureHolds.frameGame().on());
        boolean onHdmi = false;
        try {
            onHdmi = AudioRules.isHdmi(hdmi.currentInputSource());
        } catch (Exception e) {
            onHdmi = false;
        }
        if (onHdmi) {
            read(b, x -> {
                int r = hdmi.hdmiRange();
                if (r >= 0 && r < RANGE_TOKENS.length) x.put(FeatureId.HDMI_RANGE, RANGE_TOKENS[r]);
            });
            read(b, x -> x.put(FeatureId.HDMI_EDID, HdmiHal.EDID.row(hdmi.edidVersion()) == EdidModes.ENHANCED ? EDID_20 : EDID_14));
            if (features.contains(FeatureId.PICTURE_ASPECT)) {
                read(b, x -> x.put(FeatureId.PICTURE_ASPECT, aspectToken(HdmiSequences.aspectRead(hdmi))));
            }
            read(b, x -> {
                int opt = hdmi.gameOption();                              // HdmiSequences.gameModeRead: 77, then 148
                int[] prop = hdmi.gameProp();
                int g = AudioRules.gameModeOf(prop, opt);
                if (g >= AudioRules.GAME_OFF && g <= AudioRules.GAME_AUTO) {
                    gameRunning = GamePicture.running(prop);
                    x.put(FeatureId.GAME_MODE, GAME_TOKENS[g]);
                    // stock: the ALLM choice exists only in Auto (the vendor reads 130 as false otherwise)
                    if (AudioRules.allmShown(g)) x.put(FeatureId.GAME_ALLM, hdmi.allm() ? ALLM_SIGNAL : ALLM_DEVICE);
                    // stock: the game speed (level) radios exist only while the game mode reads On (PictureFactory)
                    if (AudioRules.speedShown(g)) {
                        int o = HdmiSequences.gameSpeedRead(hdmi);
                        if (o >= 0) x.put(FeatureId.GAME_SPEED, HdmiSequences.topSpeed(o) ? SPEED_TOP : SPEED_BASIC);
                    }
                }
            });
        }
    }

    /** The value of GAME_MODE in GAME_TOKENS that turns it off. */
    private static final int GAME_OFF_INDEX = AudioRules.GAME_OFF;

    /** The last {@link #readRows} pass read a running game mode (148 state 0) on an HDMI input. */
    private boolean gameRunning;

    /**
     * After every other row (the user mode's token included): what the vendor really runs while the game mode is on
     * (core GamePicture.shown). Without a pick its game picture, whatever the picture getter answers; after a pick of
     * another mode the vendor's game processing has left (this family keeps its low latency only in the game picture), so
     * the game mode row reads off and On brings it back. Reads 78 only while a pick exists (GameSequences.pickLeads).
     */
    void readGameTruth(MenuState.Builder b) {
        if (!gameRunning) return;
        read(b, x -> {
            switch (GamePicture.shown(true, pickLeads(), true)) {
                case GAME_PICTURE: x.put(FeatureId.PICTURE_MODE, GamePicture.GAME_TOKEN); break;
                case LOW_LATENCY_LEFT: x.put(FeatureId.GAME_MODE, GAME_TOKENS[GAME_OFF_INDEX]); break;
                default: break;
            }
        });
    }

    private boolean pickLeads() {
        boolean option = GamePictureOption.on();
        if (!GamePicture.leads(option) || env.pro == null) return false;
        try {
            return GamePicture.leads(option, env.pro.hdrType());
        } catch (Throwable t) {
            return false;
        }
    }

    /** The game mode turned on (or Auto) by the user: the vendor's start loads its game picture, the pick goes. */
    private void dropPick() {
        if (!GamePicture.busy() || env.pro == null) return;
        try {
            GamePicture.drop(env.pro.hdrType());
        } catch (Throwable t) {
            // no HDR type: the pick stays, the next pick or game picture choice replaces it
        }
    }

    @Override Result set(FeatureId feature, String value) throws Exception {
        switch (feature) {
            case HDMI_RANGE: {
                int r = indexOf(RANGE_TOKENS, value);
                if (r < 0) throw new IllegalArgumentException("range " + value);
                HdmiSequences.needHdmi(hdmi);
                hdmi.hdmiRangeSet(r);
                return check(hdmi.hdmiRange() == r);
            }
            case HDMI_EDID: {
                int row = EDID_20.equals(value) ? EdidModes.ENHANCED : EDID_14.equals(value) ? EdidModes.COMPATIBLE : -1;
                if (row < 0) throw new IllegalArgumentException("edid " + value);
                return check(HdmiSequences.edidSet(hdmi, row) == HdmiHal.EDID.wire(row));
            }
            case PICTURE_ASPECT: {
                int v = aspectValue(value);
                if (v < 0) throw new IllegalArgumentException("aspect " + value);
                if (HdmiSequences.aspectGameRefused(hal.pictureMode(), hdmi.gameProp())) return Result.refused(R_GAME, readNow());
                return check(HdmiSequences.aspectSet(hdmi, v) == v);
            }
            case GAME_MODE: {
                int g = indexOf(GAME_TOKENS, value);
                if (g < 0) throw new IllegalArgumentException("game mode " + value);
                if (frameGameRow()) X50GameFrame.look(hdmi, env.pro, env.picture, features);   // the user's value first
                boolean done = HdmiSequences.gameModeSet(hdmi, g) == g;
                if (done && g != GAME_OFF_INDEX) dropPick();
                return check(done);
            }
            case GAME_NATIVE_FPS: {                                       // Lumen option, off = stock (GameOriginalFrame)
                if (!frameGameRow()) return Result.refused(R_UNAVAILABLE, readNow());
                boolean done = PictureHolds.frameGame().option(onOff(value));
                if (done) X50GameFrame.look(hdmi, env.pro, env.picture, features);   // game mode on now: kept or given back
                return check(done);
            }
            case GAME_ALLM: {
                boolean signal = ALLM_SIGNAL.equals(value);
                if (!signal && !ALLM_DEVICE.equals(value)) throw new IllegalArgumentException("allm " + value);
                HdmiSequences.needHdmi(hdmi);
                if (!AudioRules.allmShown(HdmiSequences.gameModeRead(hdmi))) return Result.refused(R_UNAVAILABLE, readNow());
                return check(HdmiSequences.allmSet(hdmi, signal) == signal);
            }
            case GAME_SPEED: {
                HdmiSequences.needHdmi(hdmi);
                if (!AudioRules.speedShown(HdmiSequences.gameModeRead(hdmi))) return Result.refused(R_UNAVAILABLE, readNow());
                int o;
                if (SPEED_BASIC.equals(value)) o = HdmiSequences.gameSpeedBasic(hdmi);
                else if (SPEED_TOP.equals(value)) o = HdmiSequences.gameSpeedTop(hdmi, () -> Sequences.cornerReset(hal));
                else throw new IllegalArgumentException("game speed " + value);
                return check(o >= 0 && HdmiSequences.topSpeed(o) == SPEED_TOP.equals(value));
            }
            default:
                return null;
        }
    }

    /** The option Allow original frame rate in game mode: this unit's row (X50Features), the motion row's calls. */
    private boolean frameGameRow() { return features.contains(FeatureId.GAME_NATIVE_FPS) && env.picture != null; }

    /** The picture.aspect token of a 36 value, null for a value the stock row does not offer. */
    static String aspectToken(int v) {
        for (int i = 0; i < ASPECT_VALUES.length; i++) if (ASPECT_VALUES[i] == v) return ASPECT_TOKENS[i];
        return null;
    }

    /** The 35 value of a picture.aspect token, -1 when unknown. */
    static int aspectValue(String token) {
        int i = indexOf(ASPECT_TOKENS, token);
        return i < 0 ? -1 : ASPECT_VALUES[i];
    }
}
