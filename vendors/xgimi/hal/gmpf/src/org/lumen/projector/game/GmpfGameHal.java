// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.util.Log;

import org.lumen.hdmi.HdmiLink;
import org.lumen.menu.PictureNow;
import org.lumen.projector.hal.AspectRatio;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.GameModeType;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiSignal;
import org.lumen.projector.hal.MemcLevel;
import org.lumen.projector.hal.NoiseReduction;
import org.lumen.projector.hal.OutputTiming;
import org.lumen.projector.hal.OutputTimingInfo;
import org.lumen.projector.utils.KstFrames;

import java.util.Arrays;

/** {@link GameHal} on the two clients of the gmpf projectors, HIDL (Z9X, RS 20) and AIDL (Z9X HB): the clients know the codes. */
public final class GmpfGameHal implements GameHal {
    private static final String TAG = "LumenGame";
    /** getCurrent3DFormat: 2D. */
    private static final int FLAT = 1;

    private final Context app;
    private final GmpfClient g;
    private final Gmpf2Client g2;

    public GmpfGameHal(Context app, GmpfClient g, Gmpf2Client g2) {
        this.app = app;
        this.g = g;
        this.g2 = g2;
    }

    @Override public int currentInputSource() throws Exception { return g.getCurrentInputSource(); }

    @Override public int gameOption() throws Exception {
        GameModeOption o = g.getGameModeOption();
        return o == null ? GameState.UNKNOWN : o.wire;
    }

    @Override public boolean gameOptionSet(int option) throws Exception {
        GameModeOption o = GameModeOption.fromWire(option);
        if (o == null) throw new IllegalArgumentException("game option " + option);
        return g.setGameModeOption(o);
    }

    @Override public int[] gameProp() throws Exception { return g2.getGameModeProp(); }

    @Override public boolean gameStateSet(boolean on) throws Exception { return g2.setGameModeState(on); }

    @Override public boolean gameTypeSet(boolean auto) throws Exception { return g2.setGameModeType(auto ? GameModeType.AUTO : GameModeType.MANUAL); }

    /** As the row of the stock: Dolby Vision, then 3D. */
    @Override public boolean refusesAuto() throws Exception { return g.getHdrType() == GmpfClient.HDR_DOLBY_VISION || stereo(); }

    @Override public GameLink link() {
        int status = HdmiLink.UNKNOWN;
        HdmiSignal s = null;
        try { status = g.getSignalStatus(); } catch (Exception e) { Log.d(TAG, "signal status: " + e); }
        try { s = g.getHdmiInfo(); } catch (Exception e) { Log.d(TAG, "HDMI timing: " + e); }
        boolean known = s != null && s.plausible();
        return new GameLink(HdmiLink.gameReady(status, known, known && s.hdmiMode), known ? s.frameRateCenti : 0, "status " + status + ", " + s);
    }

    @Override public boolean stereo() throws Exception { return g.getCurrent3DFormat() != FLAT || g.is3DTo2DEnabled(); }

    @Override public Boolean ultra120() throws Exception {
        OutputTimingInfo t = g.getOutputTimingInfo();
        return t == null ? null : t.isUltra120();
    }

    @Override public boolean ultra120On() throws Exception { return g.setOutputTiming(OutputTiming.ULTRA_120_ON); }

    /** The client sends it at top speed only. Lumen may take top speed by itself again: the keystone is the full frame. */
    @Override public void cornerReset() throws Exception {
        g.resetKeystoneForTopSpeedGame();
        GamePrefs.keystoneFullFrame(app, "top speed");
    }

    @Override public Boolean fullFrame() throws Exception { return KstFrames.isFullFrame(g.getKeystonePoints()); }

    @Override public boolean allm() throws Exception { return g2.getAllmAutoSwitch(); }

    @Override public boolean allmSet(boolean on) throws Exception { return g2.setAllmAutoSwitch(on); }

    @Override public boolean allmStatus(int port) throws Exception { return g2.getAllmStatus(port); }

    @Override public int[] signal() throws Exception {
        HdmiSignal s = g.getHdmiInfo();
        return s == null || !s.plausible() ? null : new int[] {s.width, s.height, s.frameRateCenti};
    }

    @Override public int hdrType() throws Exception { return g.getHdrType(); }

    @Override public int outputFps() throws Exception { return g2.getOutputFps(); }

    @Override public int vrr(int port) throws Exception { return g2.getVrrState(port); }

    @Override public int vrrSet(boolean on, int port) throws Exception { return g2.setVrrState(on, port); }

    @Override public int gamePicture(int port) throws Exception { return g2.getGamePicture(port); }

    @Override public int gamePictureSet(int style, int port) throws Exception { return g2.setGamePicture(style, port); }

    @Override public boolean darkBoost(int style, int port) throws Exception { return g2.getDarkScenes(style, port); }

    @Override public int darkBoostSet(boolean on, int style, int port) throws Exception { return g2.setDarkScenes(on, style, port); }

    @Override public int aisr() throws Exception { return g2.getSuperResolution() ? 1 : 0; }

    @Override public boolean aisrSet(boolean on) throws Exception { return g2.setSuperResolution(on); }

    @Override public int gameSound() throws Exception { return g2.getGameSound(); }

    @Override public boolean gameSoundSet(int mode) throws Exception { return g2.setGameSound(mode); }

    /** The tone mapping alone: no game menu here has an HDR item. */
    @Override public int hdrMapping() throws Exception { return g2.getHdrDynamicToneMapping() ? 1 : 0; }

    @Override public boolean hdrMappingSet(boolean on) throws Exception { return g2.setHdrDynamicToneMapping(on); }

    @Override public boolean dynamicContrast() throws Exception { return g2.getDynamicContrast(); }

    @Override public boolean dynamicContrastSet(boolean on) throws Exception { return g2.setDynamicContrast(on); }

    @Override public PictureValues picture() { return new GmpfPictureValues(g, g2); }

    @Override public int aspect() throws Exception { return g.getAspectRatioRaw(); }

    @Override public boolean aspectGameSet(int value) throws Exception {
        for (AspectRatio a : AspectRatio.values()) if (a.wire == value) return g.setAspectRatio(a);
        throw new IllegalArgumentException("aspect ratio " + value);
    }

    /** The levels of motion compensation and noise reduction that a removed option of Lumen still holds go back ({@link GamePicture}). */
    String levelsBack() throws Exception {
        if (!GamePicture.busy()) return "nothing held";
        return GamePicture.restore(this, () -> PictureNow.plain(g.getPictureModeRaw()), Arrays.asList(
                new GamePicture.Latency("memc", MemcLevel.OFF.wire, MemcLevel.values().length, g::getMemcLevel, v -> {
                    g.setMemcLevel(MemcLevel.values()[v]);
                    return g.getMemcLevel() == v;
                }),
                new GamePicture.Latency("nr", NoiseReduction.OFF.wire, NoiseReduction.values().length, g::getNoiseReduction, v -> {
                    g.setNoiseReduction(NoiseReduction.values()[v]);
                    return g.getNoiseReduction() == v;
                })));
    }
}
