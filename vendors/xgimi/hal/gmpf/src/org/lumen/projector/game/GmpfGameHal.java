// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;

import org.lumen.projector.hal.AspectRatio;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.GameModeType;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiSignal;
import org.lumen.projector.utils.KstFrames;

/** {@link GameHal} on the two clients of the gmpf projectors, HIDL (Z9X, RS 20) and AIDL (Z9X HB): the clients know the codes. */
public final class GmpfGameHal implements GameHal {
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

    /** The client sends it at top speed only. The game profile hears of the full frame: it may use top speed by itself again. */
    @Override public void cornerReset() throws Exception {
        g.resetKeystoneForTopSpeedGame();
        GameProfile.noteKeystoneFullFrame(app, "top speed");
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

    @Override public int aspect() throws Exception { return g.getAspectRatioRaw(); }

    @Override public boolean aspectGameSet(int value) throws Exception {
        for (AspectRatio a : AspectRatio.values()) if (a.wire == value) return g.setAspectRatio(a);
        throw new IllegalArgumentException("aspect ratio " + value);
    }
}
