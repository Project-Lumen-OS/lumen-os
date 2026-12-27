// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.projector.Device;
import org.lumen.projector.audio.Play6Peq;
import org.lumen.projector.battery.Battery;
import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.PqItem;
import org.lumen.projector.hal.WbItem;

/**
 * The values the Play 6 menu shows, read on the p6-hal thread (Hal.query) in the order of the old Play 6 panel. Each getter is one for itself: a value is null when its
 * getter failed or was not asked, and the row then shows none.
 *
 * <p>Kept here: 151 is read only while the eye protection tile exists (Device.hasEyeProtection), a value of the picture only in the modes whose stock page has its row
 * (666, {@link Play6MenuGates}), the HDMI values and IGmpf2 33 only while HDMI is the current source, and no IGmpf2 call is even tried while the identity guard is
 * closed (Play6Gmpf2.isIdentityOpen, all or nothing). Nothing here writes.
 */
final class Play6Reader {
    private static final String TAG = "LumenPanel";

    /** What is read: everything for the menu, or what a page of {@link Play6MenuPages} reads when it opens (SOUND, SPEAKER) and after a change (LID). */
    enum What { MENU, SOUND, SPEAKER, LID }

    private Play6Reader() {}

    private interface Get<T> { T get() throws Exception; }

    private static <T> T opt(String what, Get<T> g) {
        try {
            return g.get();
        } catch (Throwable t) {
            Log.d(TAG, "read " + what + ": " + t);
            return null;
        }
    }

    /** p6-hal only. Never throws. */
    static Play6MenuGates.Read read(Play6Gmpf g, Play6Gmpf2 g2, What what) {
        Play6MenuGates.Read r = new Play6MenuGates.Read();
        r.gmpf2 = g2.isIdentityOpen();
        switch (what) {
            case MENU, SPEAKER -> {
                boolean menu = what == What.MENU;
                first(r, g, menu);
                if (menu) picture(r, g, g2);
                if (menu && Play6MenuGates.hdmi(r)) hdmi(r, g);
                if (r.gmpf2) {
                    r.smartAf = opt("g2 63", g2::getSmartAutofocus);
                    r.ambientOk = opt("g2 71", g2::getAmbientLightSupported);
                    if (!menu) r.slideFunc = opt("g2 70", g2::getSlideFunction);
                    if (Play6MenuGates.hdmi(r)) r.gameMode = GameState.mode(GameState.of(opt("g2 33", g2::getGameModeProp)));
                }
            }
            case SOUND -> sound(r, g, true);
            case LID -> {
                if (!r.gmpf2) break;
                r.ambientOk = opt("g2 71", g2::getAmbientLightSupported);
                r.slideFunc = opt("g2 70", g2::getSlideFunction);
            }
        }
        return r;
    }

    private static void first(Play6MenuGates.Read r, Play6Gmpf g, boolean menu) {
        r.source = opt("696", g::getCurrentInputSource);
        r.hdr = opt("620", g::getHdrType);
        r.temperature = opt("438", g::getSystemTemperature);
        r.pictureMode = opt("666", g::getPictureModeRaw);
        r.lamp = opt("177", g::getLampLevel);
        if (menu && Device.hasBattery()) {
            r.eco = opt("327", g::getEcoState);
            Battery.noteEco(r.eco);                     // Lumen Home's provider sees it without another call
        }
        sound(r, g, menu);
        if (Device.hasEyeProtection()) r.eye = opt("151", g::getEyeProtection);
        r.powerOnAk = opt("553", g::getPowerOnAk);
        r.moveAk = opt("586", g::getMoveAk);
        r.putMode = opt("173", g::getPutModeRaw);
        r.autoReverse = opt("579", g::getAutoReverse);
    }

    private static void sound(Play6MenuGates.Read r, Play6Gmpf g, boolean all) {
        r.soundEffect = opt("62", g::getSoundEffectRaw);
        if (!all) return;
        r.eqOk = Play6Peq.usable(g);
        r.earc = opt("632", g::getEarc);
    }

    private static void picture(Play6MenuGates.Read r, Play6Gmpf g, Play6Gmpf2 g2) {
        if (Play6MenuGates.memcMode(r.pictureMode)) {
            r.memc = opt("668", g::getMemcLevel);
            r.localContrast = opt("651", g::getLocalContrast);
        }
        if (Play6MenuGates.hdrMode(r.pictureMode)) r.hdrAuto = opt("649", g::getHdrAuto);
        if (!Play6MenuGates.custom(r.pictureMode)) return;
        r.noise = opt("670", g::getNoiseReduction);
        r.colorTemp = opt("684", g::getColorTemperature);
        r.style = opt("175", g::getLumensModeRaw);
        if (r.style != null && r.style == Play6Gmpf.STYLE_CUSTOM) r.rgb = opt("179", g::getRgbLevels);
        if (r.colorTemp != null && r.colorTemp == Play6MenuGates.CT_CUSTOM) {
            for (WbItem i : WbItem.values()) r.wb[i.ordinal()] = opt("white balance " + i, () -> g.getWb(i));
        }
        if (r.gmpf2) {
            r.gamma = opt("g2 228", g2::getGamma);
            r.dynContrast = opt("g2 230", g2::getDynamicContrast);
        }
        for (PqItem i : PqItem.values()) r.pq[i.ordinal()] = opt("picture " + i, () -> g.getPq(i));
    }

    private static void hdmi(Play6MenuGates.Read r, Play6Gmpf g) {
        r.aspect = opt("664", g::getAspectRatioRaw);
        r.hdmiInfo = opt("662", g::getHdmiInfo);
        r.hdmiRange = opt("634", g::getHdmiRange);
        r.edid = opt("661", g::getEdidVersion);
    }
}
