// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;
import org.lumen.projector.panel.PanelRules.In;

/** What the stock of the Z9X refuses, and which reason it names first. */
public final class PanelRulesTest {
    /** 2D, SDR, Standard, no game, HDMI, nothing else on. */
    private static In base() {
        return new In().fmt(1).to2d(false).hdr(0).pic(1).game(false).opt(0).lumens(16)
                .nativeFps(false).u120(false).video(true).hdmi(true).fps(6000);
    }

    /** Office, then 3D. */
    @Test void theColourTemperature() {
        assertWithMessage("ct: free").that(PanelRules.colorTemp(base())).isEqualTo(RefusalReason.NONE);
        assertWithMessage("ct: Office 25").that(PanelRules.colorTemp(base().pic(25))).isEqualTo(RefusalReason.OFFICE);
        assertWithMessage("ct: Office before 3D").that(PanelRules.colorTemp(base().pic(25).fmt(2))).isEqualTo(RefusalReason.OFFICE);
        assertWithMessage("ct: 3D SBS").that(PanelRules.colorTemp(base().fmt(2))).isEqualTo(RefusalReason.THREE_D);
        assertWithMessage("ct: 3D as 2D").that(PanelRules.colorTemp(base().to2d(true))).isEqualTo(RefusalReason.THREE_D);
        assertWithMessage("ct: 175 Office 12 alone does not refuse").that(PanelRules.colorTemp(base().lumens(12))).isEqualTo(RefusalReason.NONE);
        assertWithMessage("ct: 192 unknown").that(PanelRules.colorTemp(base().fmt(null))).isEqualTo(RefusalReason.NONE);
    }

    /** A game at top speed, then 3D. */
    @Test void theKeystoneRows() {
        assertWithMessage("kst: free").that(PanelRules.keystone(base())).isEqualTo(RefusalReason.NONE);
        assertWithMessage("kst: top speed + game").that(PanelRules.keystone(base().opt(3).game(true))).isEqualTo(RefusalReason.TOP_SPEED);
        assertWithMessage("kst: top speed HFR + game").that(PanelRules.keystone(base().opt(2).game(true))).isEqualTo(RefusalReason.TOP_SPEED);
        assertWithMessage("kst: top speed, game off").that(PanelRules.keystone(base().opt(3).game(false))).isEqualTo(RefusalReason.NONE);
        assertWithMessage("kst: top speed, game picture 4").that(PanelRules.keystone(base().opt(3).game(false).pic(4))).isEqualTo(RefusalReason.TOP_SPEED);
        assertWithMessage("kst: basic speed + game").that(PanelRules.keystone(base().opt(1).game(true))).isEqualTo(RefusalReason.NONE);
        assertWithMessage("kst: top speed off HDMI").that(PanelRules.keystone(base().opt(3).game(true).hdmi(false))).isEqualTo(RefusalReason.NONE);
        assertWithMessage("kst: 3D").that(PanelRules.keystone(base().fmt(3))).isEqualTo(RefusalReason.THREE_D);
        assertWithMessage("kst: top speed before 3D").that(PanelRules.keystone(base().fmt(3).opt(3).game(true))).isEqualTo(RefusalReason.TOP_SPEED);
        assertWithMessage("kst: 647 unknown").that(PanelRules.keystone(base().opt(null).game(true))).isEqualTo(RefusalReason.NONE);
        assertWithMessage("rt kst: 3D").that(PanelRules.realtimeKeystone(base().fmt(2))).isEqualTo(RefusalReason.THREE_D);
        assertWithMessage("rt kst: top speed is no rule").that(PanelRules.realtimeKeystone(base().opt(3).game(true))).isEqualTo(RefusalReason.NONE);
    }

    /** Office, then the Boost, for which the vendor is asked only outside of Office. */
    @Test void theColourSpace() throws Exception {
        assertThat(PanelRules.colorSpace(25, () -> { throw new AssertionError("asked"); })).isEqualTo(RefusalReason.OFFICE);
        for (Integer picture : new Integer[] {1, null}) {
            assertThat(PanelRules.colorSpace(picture, () -> true)).isEqualTo(RefusalReason.BOOST);
            assertThat(PanelRules.colorSpace(picture, () -> false)).isEqualTo(RefusalReason.NONE);
            assertThat(PanelRules.colorSpace(picture, () -> null)).isEqualTo(RefusalReason.NONE);
        }
    }

    /** In the order of the stock. */
    @Test void switching3dOn() {
        assertWithMessage("3d: free").that(PanelRules.threeDOn(base())).isEqualTo(RefusalReason.NONE);
        assertWithMessage("3d: Ultra 120 first")
                .that(PanelRules.threeDOn(base().u120(true).nativeFps(true).game(true)))
                .isEqualTo(RefusalReason.ULTRA_120);
        assertWithMessage("3d: original frame rate").that(PanelRules.threeDOn(base().nativeFps(true).game(true))).isEqualTo(RefusalReason.NATIVE_FPS);
        assertWithMessage("3d: game 55").that(PanelRules.threeDOn(base().game(true).opt(3))).isEqualTo(RefusalReason.GAME);
        assertWithMessage("3d: game picture 4").that(PanelRules.threeDOn(base().pic(4))).isEqualTo(RefusalReason.GAME);
        assertWithMessage("3d: top speed, 55 unknown").that(PanelRules.threeDOn(base().game(null).opt(3))).isEqualTo(RefusalReason.TOP_SPEED);
        assertWithMessage("3d: Performance lumens 15").that(PanelRules.threeDOn(base().lumens(15))).isEqualTo(RefusalReason.PERFORMANCE);
        assertWithMessage("3d: no video").that(PanelRules.threeDOn(base().video(false).hdr(1))).isEqualTo(RefusalReason.NO_VIDEO);
        assertWithMessage("3d: video unknown is no refusal").that(PanelRules.threeDOn(base().video(null))).isEqualTo(RefusalReason.NONE);
        assertWithMessage("3d: HDR10").that(PanelRules.threeDOn(base().hdr(1))).isEqualTo(RefusalReason.HDR);
        assertWithMessage("3d: HDR unknown").that(PanelRules.threeDOn(base().hdr(null))).isEqualTo(RefusalReason.NONE);
        assertWithMessage("3d: HDMI 120 Hz").that(PanelRules.threeDOn(base().fps(12000))).isEqualTo(RefusalReason.HIGH_FRAME_RATE);
        assertWithMessage("3d: HDMI 119 Hz").that(PanelRules.threeDOn(base().fps(11900))).isEqualTo(RefusalReason.HIGH_FRAME_RATE);
        assertWithMessage("3d: HDMI 119.88 Hz").that(PanelRules.threeDOn(base().fps(11988))).isEqualTo(RefusalReason.HIGH_FRAME_RATE);
        assertWithMessage("3d: HDMI 60 Hz").that(PanelRules.threeDOn(base().fps(6000))).isEqualTo(RefusalReason.NONE);
        assertWithMessage("3d: 662 off HDMI ignored").that(PanelRules.threeDOn(base().hdmi(false).fps(12000))).isEqualTo(RefusalReason.NONE);
    }

    /** A game at a speed with a high frame rate. */
    @Test void theHdmiMode() {
        assertWithMessage("edid: free").that(PanelRules.hdmiMode(base())).isEqualTo(RefusalReason.NONE);
        assertWithMessage("edid: game + basic HFR").that(PanelRules.hdmiMode(base().game(true).opt(1))).isEqualTo(RefusalReason.CLOSE_HFR);
        assertWithMessage("edid: game + top speed HFR").that(PanelRules.hdmiMode(base().game(true).opt(2))).isEqualTo(RefusalReason.CLOSE_HFR);
        assertWithMessage("edid: game + top speed").that(PanelRules.hdmiMode(base().game(true).opt(3))).isEqualTo(RefusalReason.NONE);
        assertWithMessage("edid: game off + HFR option").that(PanelRules.hdmiMode(base().game(false).opt(1))).isEqualTo(RefusalReason.NONE);
    }

    /** A game, then 3D. */
    @Test void theAspectRatio() {
        assertWithMessage("aspect: free").that(PanelRules.aspect(base(), false)).isEqualTo(RefusalReason.NONE);
        assertWithMessage("aspect: game").that(PanelRules.aspect(base().fmt(2), true)).isEqualTo(RefusalReason.GAME);
        assertWithMessage("aspect: 3D").that(PanelRules.aspect(base().fmt(2), false)).isEqualTo(RefusalReason.THREE_D);
    }

    @Test void theProfessionalRows() {
        assertWithMessage("db: Office 25").that(PanelRules.dynamicBlack(base().pic(25))).isEqualTo(RefusalReason.OFFICE);
        assertWithMessage("db: Office 6").that(PanelRules.dynamicBlack(base().pic(6))).isEqualTo(RefusalReason.OFFICE);
        assertWithMessage("db: Standard").that(PanelRules.dynamicBlack(base())).isEqualTo(RefusalReason.NONE);
        assertWithMessage("native on: Ultra 120").that(PanelRules.nativeFpsOn(base().u120(true).fmt(2))).isEqualTo(RefusalReason.ULTRA_120);
        assertWithMessage("native on: 3D").that(PanelRules.nativeFpsOn(base().fmt(2))).isEqualTo(RefusalReason.THREE_D);
        assertWithMessage("native on: free").that(PanelRules.nativeFpsOn(base())).isEqualTo(RefusalReason.NONE);
        assertWithMessage("u120 on: original frame rate").that(PanelRules.ultra120On(base().nativeFps(true).fmt(2))).isEqualTo(RefusalReason.NATIVE_FPS);
        assertWithMessage("u120 on: 3D").that(PanelRules.ultra120On(base().fmt(2))).isEqualTo(RefusalReason.THREE_D);
        assertWithMessage("u120 on: free").that(PanelRules.ultra120On(base())).isEqualTo(RefusalReason.NONE);
    }

    /** A game, Dolby Vision, then 3D. */
    @Test void thePictureMode() {
        assertWithMessage("pm: free").that(PanelRules.pictureMode(base(), false)).isEqualTo(RefusalReason.NONE);
        assertWithMessage("pm: game before 3D").that(PanelRules.pictureMode(base().fmt(2), true)).isEqualTo(RefusalReason.GAME);
        assertWithMessage("pm: DV before 3D").that(PanelRules.pictureMode(base().hdr(2).fmt(2), false)).isEqualTo(RefusalReason.DOLBY_VISION);
        assertWithMessage("pm: 3D").that(PanelRules.pictureMode(base().fmt(2), false)).isEqualTo(RefusalReason.THREE_D);
    }

    /** The picture mode, then 3D. */
    @Test void theLight() {
        assertWithMessage("lamp: free").that(PanelRules.brightness(base())).isEqualTo(PanelRules.LAMP_FREE);
        assertWithMessage("lamp: Custom before 3D").that(PanelRules.brightness(base().lumens(6).fmt(2))).isEqualTo(0);
        assertWithMessage("lamp: Office").that(PanelRules.brightness(base().lumens(12))).isEqualTo(1);
        assertWithMessage("lamp: Performance").that(PanelRules.brightness(base().lumens(15))).isEqualTo(2);
        assertWithMessage("lamp: 3D").that(PanelRules.brightness(base().fmt(2))).isEqualTo(PanelRules.LAMP_3D);
        assertWithMessage("lamp: 175 unknown, 3D").that(PanelRules.brightness(base().lumens(null).fmt(2))).isEqualTo(PanelRules.LAMP_3D);
    }

    /** Dolby Vision, 3D, then no HDMI. */
    @Test void theGamePage() {
        assertWithMessage("game page: free").that(PanelRules.gamePage(base())).isEqualTo(RefusalReason.NONE);
        assertWithMessage("game page: DV first").that(PanelRules.gamePage(base().hdr(2).fmt(2).hdmi(false))).isEqualTo(RefusalReason.DOLBY_VISION);
        assertWithMessage("game page: 3D before HDMI").that(PanelRules.gamePage(base().fmt(2).hdmi(false))).isEqualTo(RefusalReason.THREE_D);
        assertWithMessage("game page: not HDMI").that(PanelRules.gamePage(base().hdmi(false))).isEqualTo(RefusalReason.NOT_HDMI);
    }

    @Test void theNumbersOfTheHdmiModeAndTheAspectRatio() {
        assertWithMessage("edid wire compat").that(PanelRules.edidWire(0)).isEqualTo(0);
        assertWithMessage("edid wire enhanced").that(PanelRules.edidWire(1)).isEqualTo(1);
        assertWithMessage("edid read 1 = Enhanced").that(PanelRules.edidIndex(1)).isEqualTo(1);
        assertWithMessage("edid read 0 = Compatible").that(PanelRules.edidIndex(0)).isEqualTo(0);
        assertWithMessage("edid read 2 = Compatible").that(PanelRules.edidIndex(2)).isEqualTo(0);
        assertWithMessage("edid read 3 = Compatible").that(PanelRules.edidIndex(3)).isEqualTo(0);
        assertWithMessage("aspect order").that(java.util.Arrays.toString(PanelRules.ASPECT_WIRES)).isEqualTo("[2, 0, 1, 4]");
    }
}
