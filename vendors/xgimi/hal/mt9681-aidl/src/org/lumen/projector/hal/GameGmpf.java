// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.hdmi.HdmiLink;
import org.lumen.menu.FeatureId;
import org.lumen.projector.game.GameHal;
import org.lumen.projector.game.GameLink;
import org.lumen.projector.game.GameState;
import org.lumen.projector.game.Mt9681GameSteps;
import org.lumen.projector.game.Mt9681PictureValues;
import org.lumen.projector.game.PictureValues;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PictureHolds;

import java.util.Arrays;

/** The game mode and the game menu. The menu writes values of other pages too, so this is a client of the picture with those of the input, the colours and the corners. */
public final class GameGmpf extends PictureGmpf implements GameHal {
    private final GeometryHal geometry;
    /** The input on screen, which the game mode asks and whose window the menu moves. */
    public final HdmiGmpf hdmi;
    private final ColorGmpf color;
    private final StereoGmpf stereo;

    GameGmpf(GeometryHal geometry, HdmiGmpf hdmi, ColorGmpf color, StereoGmpf stereo) {
        this.geometry = geometry;
        this.hdmi = hdmi;
        this.color = color;
        this.stereo = stereo;
    }

    @Override public int aspect() throws RemoteException { return hdmi.aspect(); }

    @Override public int[] displayArea() throws RemoteException { return hdmi.displayArea(); }

    @Override public boolean restoreWin(int ratio) throws RemoteException { return hdmi.restoreWin(ratio); }

    /** 122, and 106 only without its picture: asked while one is stable, 106 holds the vendor for some 100 ms. */
    @Override public GameLink link() throws RemoteException {
        int[] s = signal();
        int status = s != null ? HdmiLink.STABLE : hdmi.signalStatus();
        return new GameLink(HdmiLink.gameReady(status, false, false), s == null ? 0 : s[2], "status " + status + ", " + Arrays.toString(s));
    }

    /** 24. */
    @Override public boolean stereo() throws RemoteException { return call(GmpfCall.GET_CURRENT_3D_FORMAT, null, Parcel::readByte) != StereoGmpf.FORMAT_OFF; }

    @Override public boolean allm() throws RemoteException {
        return call(GmpfCall.GET_ALLM_ENABLE_STATE, null, Parcel::readBoolean);
    }

    @Override public boolean allmSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_ALLM_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public boolean gameOptionSet(int option) throws RemoteException {
        if (!GameState.isSpeed(option)) {
            throw new IllegalArgumentException("setGameModeOption " + option + " is not a stock value (0..3)");
        }
        return call(GmpfCall.SET_GAME_MODE_OPTION, p -> p.writeInt(option), Parcel::readBoolean);
    }

    @Override public boolean gameStateSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_GAME_MODE_STATE, p -> p.writeInt(on ? 0 : 1), Parcel::readBoolean);
    }

    @Override public boolean gameTypeSet(boolean auto) throws RemoteException {
        return call(GmpfCall.SET_GAME_MODE_TYPE, p -> p.writeInt(auto ? 1 : 0), Parcel::readBoolean);
    }

    /** The keystone of top speed, stock AK.unAKMode = setIChipReset. */
    @Override public void cornerReset() throws Exception { GeometrySequences.cornerReset(geometry); }
    /** GmTvManager 35 setAspectRatio(value) for the game menu's aspect item: auto 2, 16:9 1, 21:9 5, 32:9 6 only. */
    @Override public boolean aspectGameSet(int value) throws RemoteException {
        if (value != 1 && value != 2 && value != 5 && value != 6) throw new IllegalArgumentException("game aspect " + value);
        return hdmi.aspectSend(value, "aspectGameSet");
    }

    /** GmTvManager 41 setDisplayArea(left, top, width, height): the screen shift's move, inside the 4K panel. */
    @Override public boolean displayAreaSet(int left, int top, int width, int height) throws RemoteException {
        if (left < 0 || left > 3840 || top < 0 || top > 2160 || width < 1 || width > 3840 || height < 1 || height > 2160) {
            throw new IllegalArgumentException("setDisplayArea " + left + "," + top + "," + width + "," + height);
        }
        extraGuard(FeatureId.PICTURE_ASPECT, "displayAreaSet");
        return call(GmpfCall.SET_DISPLAY_AREA, p -> {
            p.writeInt(left);
            p.writeInt(top);
            p.writeInt(width);
            p.writeInt(height);
        }, Parcel::readBoolean);
    }

    /** DisplayManager 57 disp_height (stock MTK.getTimingInfo().displayHeight, the vOffset of the screen shift). */
    @Override public int panelHeight() throws RemoteException {
        int[] t = outputTiming();
        if (t[0] == 0) throw new IllegalStateException("getOutputTimingInfo returned false");
        return t[3];
    }

    /** Styles 0 standard, 1 FPS, 2 RPG, 3 RTS, 4 sports; sounds 190 off, 191 surround, 192 story, 193 clarity, 194 balanced. */
    private static final int GAME_PICTURE_MAX = 4, GAME_SOUND_OFF = 190, GAME_SOUND_BALANCED = 194;

    private static void picture(String what, int m) {
        if (m < 0 || m > GAME_PICTURE_MAX) {
            throw new IllegalArgumentException(what + " game picture " + m + " is not a stock value (0..4)");
        }
    }

    @Override public int vrr(int source) throws RemoteException {
        hdmiGuard("getVRREnableState", source);
        return call(GmpfCall.GET_VRR_ENABLE_STATE, p -> p.writeInt(source), Parcel::readInt);
    }

    @Override public int vrrSet(boolean on, int source) throws RemoteException {
        hdmiGuard("setVRRModeEnable", source);
        return call(GmpfCall.SET_VRR_MODE_ENABLE, p -> { p.writeInt(on ? 1 : 0); p.writeInt(source); }, Parcel::readInt);
    }

    @Override public PictureValues picture() { return new Mt9681PictureValues(this, color, stereo, PictureHolds.rows()); }

    @Override public int gamePicture(int source) throws RemoteException {
        hdmiGuard("getGamePictureMode", source);
        return call(GmpfCall.GET_GAME_PICTURE_MODE, p -> p.writeInt(source), Parcel::readInt);
    }

    @Override public int gamePictureSet(int mode, int source) throws RemoteException {
        picture("setGamePictureMode", mode);
        hdmiGuard("setGamePictureMode", source);
        return call(GmpfCall.SET_GAME_PICTURE_MODE, p -> { p.writeInt(mode); p.writeInt(source); }, Parcel::readInt);
    }

    @Override public boolean darkBoost(int picture, int source) throws RemoteException {
        picture("getDarkBoostState", picture);
        hdmiGuard("getDarkBoostState", source);
        return call(GmpfCall.GET_DARK_BOOST_STATE, p -> { p.writeInt(picture); p.writeInt(source); }, Parcel::readBoolean);
    }

    @Override public int darkBoostSet(boolean on, int picture, int source) throws RemoteException {
        picture("setDarkBoostOnoff", picture);
        hdmiGuard("setDarkBoostOnoff", source);
        return call(GmpfCall.SET_DARK_BOOST_ONOFF, p -> { p.writeBoolean(on); p.writeInt(picture); p.writeInt(source); },
                Parcel::readInt);
    }

    /** GmTvManager 131 getAllmStatus(source 1..3): the ALLM flag the source sends now. */
    @Override public boolean allmStatus(int source) throws RemoteException {
        hdmiGuard("getAllmStatus", source);
        return call(GmpfCall.GET_ALLM_STATUS, p -> p.writeInt(source), Parcel::readBoolean);
    }

    /** GmTvManager 173 getAmdFreeSyncState(). */
    @Override public boolean freeSync() throws RemoteException {
        return call(GmpfCall.GET_AMD_FREE_SYNC_STATE, null, Parcel::readBoolean);
    }

    /** GmTvManager 172 setAmdFreeSyncState(on): the game menu's FreeSync item only (stock OtherViewModel.setAmdFreeSync). */
    @Override public boolean freeSyncSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_AMD_FREE_SYNC_STATE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    /** GmTvManager 192 getHGiGMode(). */
    @Override public boolean hgig() throws RemoteException {
        return call(GmpfCall.GET_HGIG_MODE, null, Parcel::readBoolean);
    }

    /** GmTvManager 191 setHGiGMode(on): the game menu's HDR item only (stock OtherViewModel.setHdrMode). */
    @Override public boolean hgigSet(boolean on) throws RemoteException {
        return call(GmpfCall.SET_HGIG_MODE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public int gameSound() throws RemoteException {
        return call(GmpfCall.GET_GAMING_SOUND_EFFECT_MODE, null, Parcel::readInt);
    }

    @Override public boolean gameSoundSet(int mode) throws RemoteException {
        if (mode < GAME_SOUND_OFF || mode > GAME_SOUND_BALANCED) {
            throw new IllegalArgumentException("setGamingSoundEffectMode " + mode + " is not a value Lumen sends (190..194)");
        }
        return call(GmpfCall.SET_GAMING_SOUND_EFFECT_MODE, p -> p.writeInt(mode), Parcel::readBoolean);
    }

    /** {width, height, 1/100 Hz} of the HDMI picture from 122, null without a real one. */
    @Override public int[] signal() throws RemoteException { return Mt9681GameSteps.signal(hdmi.videoInfo()); }

    /**
     * Stock OtherViewModel.getDisplayColorSpace: 103 of the HDMI port with the picture mode that 34 reads, one of the user too; -1 without
     * 103 when that is no picture mode.
     */
    @Override public int colorSpace(int port) throws RemoteException {
        int mode = pictureMode();
        return mode < PictureHal.PICTURE_MODE_MIN || mode > PictureHal.PICTURE_MODE_MAX ? -1 : gamut(port, mode);
    }

    @Override public int outputFps() throws RemoteException {
        return call(GmpfCall.GET_DISP_OUTPUT_FPS, null, Parcel::readInt);
    }
}
