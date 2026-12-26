// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.aipq.DynamicBlack;
import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiSignal;
import org.lumen.projector.hal.HsyType;
import org.lumen.projector.hal.OutputTimingInfo;
import org.lumen.projector.hal.PqItem;
import org.lumen.projector.hal.PutMode;
import org.lumen.projector.hal.SoundEffect;
import org.lumen.projector.hal.WbItem;
import org.lumen.projector.picture.ContrastHold;

/**
 * Reads everything that the menu of a gmpf projector shows, on the HAL thread, when a page opens and after every change. The
 * calls are plain getters; a call that the family does not have is refused by its client before anything is sent.
 */
final class SnapshotReader {
    private static final String TAG = "LumenPanel";

    private SnapshotReader() {}

    private interface Get<T> { T get() throws Exception; }

    private static <T> T opt(String what, Get<T> g) {
        try {
            return g.get();
        } catch (Throwable t) {
            Log.d(TAG, "read " + what + ": " + t);
            return null;
        }
    }

    /** Never throws. */
    static Snapshot read(GmpfClient g, Gmpf2Client g2) {
        Snapshot s = new Snapshot();
        s.source = opt("source", g::getCurrentInputSource);
        s.hdr = opt("hdr type", g::getHdrType);
        s.pictureMode = opt("picture mode", g::getPictureModeRaw);
        s.lamp = opt("light level", g::getLampLevel);
        s.lumensMode = opt("lumens mode", g::getLumensModeRaw);
        s.memc = opt("memc", g::getMemcLevel);
        PqItem[] items = PqItem.values();
        for (int i = 0; i < items.length && i < s.pq.length; i++) {
            final PqItem it = items[i];
            s.pq[i] = opt("pq " + it, () -> g.getPq(it));
        }
        s.format3d = opt("3d format", g::getCurrent3DFormat);
        s.to2d = opt("3d to 2d", g::is3DTo2DEnabled);
        s.gameOption = opt("game option", () -> {
            GameModeOption o = g.getGameModeOption();
            return o == null ? null : o.wire;
        });
        s.aspect = opt("aspect", g::getAspectRatioRaw);
        s.soundEffect = opt("sound mode", () -> {
            SoundEffect e = g.getSoundEffect();
            return e == null ? null : e.wire;
        });
        s.dts = opt("dts", g::getDtsEffects);
        s.soundProcess = opt("sound process", g::getSoundProcessRaw);
        s.eye = opt("eye protection", g::getEyeProtection);
        s.curtain = opt("fit to screen", g::getCurtainFit);
        s.obstacle = opt("obstacle avoidance", g::getObstacleAvoid);
        s.keystoneOnPower = opt("keystone at power on", g::getPowerOnAk);
        s.powerOnAc = opt("power on mode", g::getPowerOnMode);
        s.temperature = opt("temperature", g::getSystemTemperature);
        s.keystoneOnMove = opt("keystone after a move", g::getMoveAk);
        s.putMode = opt("put mode", () -> {
            PutMode m = g.getPutMode();
            return m == null ? null : m.wire;
        });
        s.autoFlip = opt("auto flip", g::getAutoReverse);
        s.leveling = opt("volume leveling", g::getVolumeBalance);
        s.earc = opt("eARC", g::getEarc);
        s.hdmiRange = opt("hdmi range", g::getHdmiRange);
        s.edid = opt("edid", g::getEdidVersion);
        s.ultra120 = opt("output timing", () -> {
            OutputTimingInfo t = g.getOutputTimingInfo();
            return t == null ? null : t.isUltra120();
        });
        s.hdmiRate = opt("hdmi signal", () -> {
            HdmiSignal h = g.getHdmiInfo();
            return h != null && h.plausible() ? h.frameRateCenti : null;
        });
        s.boost = opt("boost", g2::isBoost);
        if (s.boost != null) second(s, g2);                    // the interface connects lazily: without an answer it is not there
        return s;
    }

    private static void second(Snapshot s, Gmpf2Client g2) {
        s.aiContrast = opt("ai contrast", g2::getAiContrast);
        s.superRes = opt("super resolution", g2::getSuperResolution);
        s.nativeFps = opt("original frame rate", g2::getNativeFrameRate);
        s.allm = opt("allm", g2::getAllmAutoSwitch);
        s.smartFocus = opt("smart autofocus", g2::getSmartAutofocus);
        s.autoSwitch = opt("automatic picture mode", g2::getAutoSwitch);
        if (s.gameOption == null) return;
        GameState game = GameState.of(opt("game mode", g2::getGameModeProp), s.gameOption);
        if (game == null) return;
        s.gameMode = game.mode();
        s.gameRuns = game.running;
    }

    /**
     * The professional picture settings of the input, the picture mode and the signal of {@code s}. {@code level}: the grey level
     * whose 11-point white balance is shown.
     */
    static ProValues professional(Snapshot s, int level, GmpfClient g, Gmpf2Client g2) {
        ProValues p = new ProValues();
        if (s.source != null && s.pictureMode != null && s.pictureMode >= 0 && s.pictureMode <= FamilyColorSpace.MODES) {
            p.colorSpace = opt("colour space", () -> g.getColorSpaceRaw(FamilyColorSpace.source(s.source), s.pictureMode));
        }
        p.localContrast = opt("local contrast", g::getLocalContrast);
        p.noise = opt("noise reduction", g::getNoiseReduction);
        for (WbItem i : WbItem.values()) p.wb(i, gain(i, g));
        p.gamma = opt("gamma", g2::getGamma);
        p.colorOpt = opt("colour optimisation", g2::getColorOptimization);
        p.hdrMapping = opt("tone mapping", g2::getHdrDynamicToneMapping);
        p.dynamicContrast = opt("dynamic contrast", g2::getDynamicContrast);
        p.dynamicBlack = opt("dynamic black", g2::getDynamicBlack);
        if (g2.hasDynamicBlackLevel()) p.blackLevel = opt("dynamic black level", () -> DynamicBlack.token(g2.getDynamicBlackLevel()));
        if (g2.hasBlackTuning()) p.blackTuning = blackTuning(g2);
        p.holds = ContrastHold.offered(g, g2);
        for (HsyType t : HsyType.values()) {
            p.colors(t, colors(t, g2));
            if (p.colors(t) == null) break;                    // the page needs all three
        }
        point(p, level, g2);
        return p;
    }

    static Integer gain(WbItem i, GmpfClient g) { return opt("white balance " + i, () -> g.getWb(i)); }

    static Integer blackTuning(Gmpf2Client g2) { return opt("black tuning", () -> DynamicBlack.tuning(g2.getBlackTuning())); }

    static int[] colors(HsyType t, Gmpf2Client g2) { return opt("colour correction " + t, () -> g2.getHsyColorModel(t)); }

    static void point(ProValues p, int level, Gmpf2Client g2) {
        p.level = level;
        p.point = opt("white balance at " + level, () -> g2.getMultiPointWb(level));
    }
}
