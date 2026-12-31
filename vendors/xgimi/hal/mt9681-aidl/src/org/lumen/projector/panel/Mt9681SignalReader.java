// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.util.Log;
import org.lumen.control.Words;
import org.lumen.hal.GmpfFirmware;
import org.lumen.hal.GmpfModel;
import org.lumen.hal.HashRule;
import org.lumen.hdmi.InputWindow;
import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.GmpfParcels;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.picture.Mt9681PictureNow;
import org.lumen.projector.picture.PictureSequences;
import org.lumen.projector.source.HdmiInfo;
import org.lumen.projector.source.HdmiRules;
import org.lumen.signal.Rate;
import org.lumen.signal.SignalFormat;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalReader;
import org.lumen.signal.SignalValues;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The signal's reader (apps/core/lumen-signal SignalState) for the MT9681 family (X50 Ultra, Ultra Max, RS30 Ultra Max, Titan)
 * over this app's one Gmpf on the lumen-hal thread, the same getters the game menu and the HDMI rows already call:
 * GmTvManager 122 getVideoInfo, 38 getHdmiInfo (HDMI or DVI), 78 getHdrType, 64 getHdmiRange, 39 getEdidVersion, 146 VRR, DisplayManager 179 output
 * rate (also with 122: it tells 23.976 from 24 Hz) and 148 game mode, and the panel's own reads: GmTvManager 131 ALLM,
 * 173 FreeSync, 163 IMAX Enhanced and
 * Filmmaker Mode, 153 the port, 75 Dolby Vision mode, 192 HGiG, 175 tone mapping, TemperatureManager 7 (red laser)
 * and 6, and the menu's own picture mode (Mt9681PictureNow: GmTvManager 34 with the game and the Dolby Vision mode) and MEMC
 * reads (32, FD boost for Original, only on models whose menu has MEMC). Which of these a model shows is its signal.tsv and
 * signal.model.tsv.
 */
public final class Mt9681SignalReader implements SignalReader {
    private static final String TAG = "LumenSignal";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** getHdmiHwConfig fields: hwPortId, cecEnable, arcEnable, physicalAddr. */
    private static final int HW_CEC = 1, HW_ARC = 2, HW_ADDRESS = 3, HW_FIELDS = 4;
    /**
     * getVideoInfo: {ok, width, height, frame rate 1/100 Hz, bHdmiOrDvi, video type}. bHdmiOrDvi is not read: it says 0
     * under an HDMI source, so HDMI or DVI comes from 38 getHdmiInfo (HdmiInfo).
     */
    private static final int OK = 0, WIDTH = 1, HEIGHT = 2, RATE = 3, FIELDS = 5;
    /** whole Hz a panel timing can be (DisplayManager 57 verticalFreq): the 24p timings 119 and 120 up to a 240 Hz mode */
    private static final int PANEL_HZ_MIN = 24, PANEL_HZ_MAX = 240;

    /** One item: its calls, and what of the answer is told. It leaves {@code v} as it is where there is nothing to tell. {@code port}: the HDMI input on the window, below 1 for none. */
    private interface Read { void into(SignalValues v, Clients g, int port) throws Exception; }

    private final Map<SignalItem, Read> reads = new EnumMap<>(SignalItem.class);

    /** {@code userIds}: the vendor ids of the user's picture modes (lumen-menu CustomPictures.ids), any thread. */
    public Mt9681SignalReader(Supplier<Set<Integer>> userIds) {
        reads.put(SignalItem.HDMI_INFO, Mt9681SignalReader::timing);
        reads.put(SignalItem.CHIP_RATE, (v, g, port) -> { if (!v.chipRate.known()) chip(g, v); });          // the timing of the same task has read it
        reads.put(SignalItem.VIDEO, Mt9681SignalReader::video);
        reads.put(SignalItem.PANEL, Mt9681SignalReader::panel);
        reads.put(SignalItem.HDR, (v, g, port) -> v.hdrType = g.picture.hdrType());
        reads.put(SignalItem.RANGE, (v, g, port) -> v.range = SignalFormat.rangeToken(g.hdmi.hdmiRange()));
        reads.put(SignalItem.EDID, (v, g, port) -> v.edid = SignalFormat.edidToken(g.hdmi.edidVersion()));
        reads.put(SignalItem.ASPECT, (v, g, port) -> v.aspectSetting = SignalFormat.aspectSettingToken(g.hdmi.aspect()));
        reads.put(SignalItem.VRR, Mt9681SignalReader::vrr);
        reads.put(SignalItem.ALLM, (v, g, port) -> { if (port >= 1) v.allm = g.game.allmStatus(port); });
        reads.put(SignalItem.FREESYNC, (v, g, port) -> v.freesync = g.game.freeSync());
        reads.put(SignalItem.IMAX, (v, g, port) -> v.imax = g.picture.contentFlag(GmpfParcels.IMAX_KEY) == 1);
        reads.put(SignalItem.FILMMAKER, (v, g, port) -> v.filmmaker = g.picture.contentFlag(GmpfParcels.FILMMAKER_KEY) == 1);
        reads.put(SignalItem.PORT_HW, Mt9681SignalReader::portHardware);
        reads.put(SignalItem.DV_MODE, (v, g, port) -> v.dvMode = g.color.dolbyVisionPicMode());
        reads.put(SignalItem.HGIG, (v, g, port) -> v.hgig = g.game.hgig());
        reads.put(SignalItem.TONE_MAP, (v, g, port) -> v.toneMap = g.picture.hdrMapping() == 1);
        reads.put(SignalItem.TEMP_LIGHT, (v, g, port) -> v.tempLight = SignalFormat.temp(g.unit.laserTemperature()));
        reads.put(SignalItem.TEMP_SYSTEM, (v, g, port) -> v.tempSystem = SignalFormat.temp(g.unit.systemTemperature()));
        // the menu's own reads and tokens: picture mode, MEMC with Original (FD boost)
        reads.put(SignalItem.PICTURE_MODE, (v, g, port) ->
                v.pictureMode = Mt9681PictureNow.read(g.picture, g.hdmi, g.color, ModelMenu.of(Unit.model()), userIds.get()).token);
        reads.put(SignalItem.MEMC, (v, g, port) -> v.memc = PictureSequences.MEMC.word(PictureSequences.memcRead(g.picture)));
        reads.put(SignalItem.GAME, (v, g, port) -> {
            GameState game = GameState.of(g.picture.gameProp());
            if (game != null) v.game = game.running;
        });
        reads.put(SignalItem.COLOR_SPACE, Mt9681SignalReader::colorSpace);
    }

    /**
     * The colour space line (GmTvManager 204) only where the running firmware has the call (org.lumen.hal.GmpfFirmware;
     * HdmiGmpf.hdmiColorSpace checks the guarded hash again).
     */
    @Override public Set<SignalItem> items() {
        Set<SignalItem> all = EnumSet.copyOf(reads.keySet());
        if (!GmpfFirmware.HDMI_COLOR_SPACE.offered(GmpfModel.ruleOf(Unit.model()), SystemProperties.get(HashRule.FIRMWARE_PROP, ""))) all.remove(SignalItem.COLOR_SPACE);
        return all;
    }

    /** The menu's words for the stock OSD colour space codes (stock shows "--" for any other). */
    private static final Words COLOR_SPACES = Words.of("bt2020", 1, "p3", 2, "bt709", 3, "native", 4, "adobe", 7);

    /** The timing is 122 with 179 and 38 beside it, motion smoothing 161 (FD boost) and 32. */
    @Override public int calls(SignalItem i) { return i == SignalItem.HDMI_INFO ? 3 : i == SignalItem.MEMC ? 2 : 1; }

    @Override public int hdmiPort() { return InputWindow.get().port(); }

    @Override public void read(List<SignalItem> items, int port, Consumer<SignalValues> cb) {
        HalThread.post("signal panel", g -> {
            SignalValues v = null;
            try {
                v = readOnHal(g, items, port);
            } finally {
                final SignalValues r = v;
                MAIN.post(() -> cb.accept(r));
            }
        });
    }

    private SignalValues readOnHal(Clients g, List<SignalItem> items, int port) {
        SignalValues v = new SignalValues();
        for (SignalItem i : items) {
            Read r = reads.get(i);
            if (r == null) continue;
            try {
                r.into(v, g, port);
            } catch (Throwable t) {
                v.failed(i);
                Log.d(TAG, i + ": " + t);
            }
        }
        return v;
    }

    /**
     * MI_EXTIN timing in 0.1 Hz steps, rounded (libporting PlatformScaler getVideoInfo): 23.976 and 29.97 Hz read 2400 and 3000. The chip read of the same moment tells
     * them from 24 and 30.
     */
    private static void timing(SignalValues v, Clients g, int port) throws Exception {
        int[] s = g.hdmi.videoInfo();
        if (!answered(s) || !SignalFormat.plausible(s[WIDTH], s[HEIGHT], s[RATE])) return;
        v.width = s[WIDTH];
        v.height = s[HEIGHT];
        chip(g, v);
        v.rate = Rate.centi(s[RATE], Rate.TENTH_HZ).narrowed(v.chipRate);
        v.also(SignalItem.CHIP_RATE);
        v.dvi = dvi(g);
    }

    private static boolean answered(int[] videoInfo) { return videoInfo != null && videoInfo.length >= FIELDS && videoInfo[OK] == 1; }

    /**
     * Over the apps the frame rate field of 122 holds mHz (24000, 23976), over HDMI 1/100 Hz ({@link #timing}): never read as mHz with an input on screen. The size is that
     * of the decoder's buffer. Whether they are a film's at all is LocalVideo's decision (playback evidence, verified rates); a failed read stays 0.
     */
    private static void video(SignalValues v, Clients g, int port) throws Exception {
        if (port >= 1) return;
        int[] s = g.hdmi.videoInfo();
        if (!answered(s)) return;
        v.videoWidth = s[WIDTH];
        v.videoHeight = s[HEIGHT];
        v.videoRate = Rate.milli(s[RATE]);
    }

    private static void panel(SignalValues v, Clients g, int port) throws Exception {
        if (port >= 1) return;
        int hz = g.hdmi.panelTimingHz();
        if (hz >= PANEL_HZ_MIN && hz <= PANEL_HZ_MAX) v.panelRate = Rate.wholeHz(hz);
    }

    private static void vrr(SignalValues v, Clients g, int port) throws Exception {
        if (port < 1) return;
        int r = g.game.vrr(port);
        if (r == 0 || r == 1) v.vrr = r == 1;
    }

    private static void portHardware(SignalValues v, Clients g, int port) throws Exception {
        int[] f = port >= 1 ? g.hdmi.hdmiHwConfig(port) : null;
        if (f == null || f.length < HW_FIELDS) return;
        v.cec = f[HW_CEC] != 0;
        v.arc = f[HW_ARC] != 0;
        v.physicalAddress = f[HW_ADDRESS];
    }

    private static void colorSpace(SignalValues v, Clients g, int port) throws Exception {
        if (!HdmiRules.isHdmi(port)) return;
        int code = g.hdmi.hdmiColorSpace(port);
        v.colorSpace = COLOR_SPACES.word(code);
        v.colorSpaceCode = code;
    }

    /** GmTvManager 38, null when it does not tell: the timing beside it stays. */
    private static Boolean dvi(Clients g) {
        try {
            return HdmiInfo.dvi(g.hdmi.hdmiInfo());
        } catch (Throwable t) {
            Log.d(TAG, "hdmiInfo: " + t);
            return null;
        }
    }

    /**
     * DisplayManager 179 getDispOutputFps, unknown when unread: on this family the receiver's input rate in mHz cut to
     * whole Hz (libxgimi DispDispatchV3 logs "VideoFrameRate: 24 Hz, InputSourceFreq: 23 Hz, FinalFps: 23 Hz" for a 23.976
     * Hz source, its VRR freq 23977).
     */
    private static void chip(Clients g, SignalValues v) {
        try {
            int f = g.game.outputFps();
            if (f > 0 && f <= 240) v.chipRate = Rate.wholeHz(f);
        } catch (Throwable t) {
            Log.d(TAG, "outputFps: " + t);
        }
    }
}
