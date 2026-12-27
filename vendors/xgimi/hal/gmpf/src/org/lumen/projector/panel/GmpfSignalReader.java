// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.menu.PictureNow;
import org.lumen.projector.Hal;
import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.Gmpf2Base;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiSignal;
import org.lumen.projector.hal.OutputTimingInfo;
import org.lumen.signal.Rate;
import org.lumen.signal.SignalFormat;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalReader;
import org.lumen.signal.SignalValues;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntFunction;

/**
 * The signal's reader (apps/core/lumen-signal SignalState) over this app's own gmpf clients: Z9X HIDL IGmpf 662 / 620 / 157 /
 * 634 / 661 / 438 / 439 (LED sensor), IGmpf2 310 / 300 / 271 / 279 / 55 / 269, and on the HB the same client methods
 * over its AIDL codes (TV 38 / 78 / 64 / 39 / 131 / 146 / 173 / 163 / 153 / 192 / 175, DM 148, TEMPERATURE 6),
 * and the menu's own picture mode and MEMC reads (Z9X IGmpf 666 / 668, HB TV 34 / 32), named by the family as its menu
 * names them.
 * A call a model's code table lacks throws before anything is sent, so its row stays hidden. Never IGmpf 194, 275 or
 * IGmpf2 252. Which of these a model shows is its signal.tsv.
 */
public final class GmpfSignalReader implements SignalReader {
    private static final String TAG = "LumenSignal";
    /** Z9X 439 sensor 5: the LED board. */
    private static final int LED_SENSOR = 5;
    /** getHdmiHwConfig fields: hwPortId, cecEnable, arcEnable, physicalAddr. */
    private static final int HW_CEC = 1, HW_ARC = 2, HW_ADDRESS = 3;

    /** What the menu of the family says the picture mode is, on the HAL thread. */
    public interface Picture {
        PictureNow now(GmpfClient g) throws Exception;
    }

    /** One item: its call, and what the answer means. */
    private interface Read { void into(SignalValues v, GmpfClient g, Gmpf2Client g2, int port) throws Exception; }

    private final Map<SignalItem, Read> reads = new EnumMap<>(SignalItem.class);

    /** {@code memc}: the name of a motion compensation level in the menu. */
    public GmpfSignalReader(Picture picture, IntFunction<String> memc) {
        reads.put(SignalItem.HDMI_INFO, (v, g, g2, port) -> hdmi(v, g.getHdmiInfo()));
        reads.put(SignalItem.HDR, (v, g, g2, port) -> v.hdrType = g.getHdrType());
        reads.put(SignalItem.CHIP, (v, g, g2, port) -> chip(v, g.getOutputTimingInfo()));
        reads.put(SignalItem.RANGE, (v, g, g2, port) -> v.range = SignalFormat.rangeToken(g.getHdmiRange()));
        reads.put(SignalItem.EDID, (v, g, g2, port) -> v.edid = SignalFormat.edidToken(g.getEdidVersion()));
        reads.put(SignalItem.ASPECT, (v, g, g2, port) -> v.aspectSetting = SignalFormat.aspectSettingToken(g.getAspectRatioRaw()));
        reads.put(SignalItem.ALLM, (v, g, g2, port) -> { if (isHdmi(port)) v.allm = g2.getAllmStatus(port); });
        reads.put(SignalItem.VRR, (v, g, g2, port) -> { if (isHdmi(port)) v.vrr = g2.vrrOn(port); });
        reads.put(SignalItem.PORT_HW, (v, g, g2, port) -> { if (isHdmi(port)) port(v, g.getHdmiHwConfig(port)); });
        reads.put(SignalItem.FREESYNC, (v, g, g2, port) -> v.freesync = g2.getFreeSync());
        reads.put(SignalItem.IMAX, (v, g, g2, port) -> v.imax = g2.getExtDecInfo(Gmpf2Base.EXT_IMAX) == 1);
        reads.put(SignalItem.FILMMAKER, (v, g, g2, port) -> v.filmmaker = g2.getExtDecInfo(Gmpf2Base.EXT_FILMMAKER) == 1);
        reads.put(SignalItem.DV_MODE, (v, g, g2, port) -> v.dvMode = g.dvMode());
        reads.put(SignalItem.HGIG, (v, g, g2, port) -> v.hgig = g2.getHgig());
        reads.put(SignalItem.TONE_MAP, (v, g, g2, port) -> v.toneMap = g2.getHdrDynamicToneMapping());
        reads.put(SignalItem.TEMP_LIGHT, (v, g, g2, port) -> v.tempLight = SignalFormat.temp(g.getSensorTemperature(LED_SENSOR)));
        reads.put(SignalItem.TEMP_SYSTEM, (v, g, g2, port) -> v.tempSystem = SignalFormat.temp(g.getSystemTemperature()));
        reads.put(SignalItem.PICTURE_MODE, (v, g, g2, port) -> v.pictureMode = picture.now(g).token);
        reads.put(SignalItem.MEMC, (v, g, g2, port) -> v.memc = memc.apply(g.getMemcLevel()));
        reads.put(SignalItem.GAME, (v, g, g2, port) -> {
            GameState game = GameState.of(g2.getGameModeProp());
            if (game != null) v.game = game.running;
        });
    }

    @Override public Set<SignalItem> items() { return reads.keySet(); }

    @Override public int hdmiPort() { return InputWindow.get().port(); }

    @Override public void read(List<SignalItem> items, int port, Consumer<SignalValues> cb) {
        Hal.query((g, g2) -> readOnHal(g, g2, items, port), cb::accept);
    }

    private SignalValues readOnHal(GmpfClient g, Gmpf2Client g2, List<SignalItem> items, int port) {
        SignalValues v = new SignalValues();
        for (SignalItem i : items) {
            Read r = reads.get(i);
            if (r == null) continue;
            try {
                r.into(v, g, g2, port);
            } catch (Throwable t) {
                v.failed(i);
                Log.d(TAG, i + ": " + t);
            }
        }
        return v;
    }

    private static void hdmi(SignalValues v, HdmiSignal s) {
        if (s == null || !s.plausible()) return;
        v.width = s.width;
        v.height = s.height;
        // MI_EXTIN timing in 0.1 Hz steps (libporting getHdmiInfo; a PS5 at 59.94 Hz reads 5990)
        v.rate = Rate.centi(s.frameRateCenti, Rate.TENTH_HZ);
        v.interlaced = s.interlace;
        v.dvi = !s.hdmiMode;
    }

    private static void chip(SignalValues v, OutputTimingInfo o) {
        if (o == null || o.vfreq <= 0) return;
        v.chipWidth = o.currWidth;
        v.chipHeight = o.currHeight;
        v.chipRate = Rate.wholeHz(o.vfreq);                   // a 24p film on the chip reads 23
    }

    private static void port(SignalValues v, int[] hardware) {
        v.cec = hardware[HW_CEC] != 0;
        v.arc = hardware[HW_ARC] != 0;
        v.physicalAddress = hardware[HW_ADDRESS];
    }

    private static boolean isHdmi(int port) { return port == 1 || port == 2; }
}
