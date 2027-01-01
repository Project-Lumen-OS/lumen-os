// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

/** CoreProtocol: the capability part of an operation name and a module's row provider authority. */
public final class CoreProtocolTest {
    @Test
    public void capabilityOfAnOperation() {
        assertThat(CoreProtocol.capabilityOf("light.set")).isEqualTo("light");
        assertThat(CoreProtocol.capabilityOf("frames.next")).isEqualTo("frames");
        assertThat(CoreProtocol.capabilityOf("info")).isNull();
        assertThat(CoreProtocol.capabilityOf(".set")).isNull();
        assertThat(CoreProtocol.capabilityOf("light.")).isNull();
        assertThat(CoreProtocol.capabilityOf(null)).isNull();
    }

    @Test
    public void keysOfARowInTheStoreOfItsModule() {
        assertThat(CoreProtocol.rowKey("preset")).isEqualTo("row.preset");
        assertThat(CoreProtocol.noteKey("preset")).isEqualTo("note.preset");
    }

    @Test
    public void wireConstantsStay() {
        // a change here breaks every installed module: the Core API level goes up instead
        assertThat(CoreProtocol.AUTHORITY).isEqualTo("org.lumen.core");
        assertThat(CoreProtocol.API).isEqualTo(20);                   // 3: hdmi_audio, 4: module rows, 5: control, 6: stereo, 7: kmod, 8: cec, edid, 9: feed, overlay, hud, 10: hdmi_dv, 11: dv_black, 12: colorspace and the signal event, 13: hud.line, 14: the rates of signal.info, 15: several parameters in one kmod.param, 16: the corners, 17: fan, 18: the light of the MT9681 dims and comes back, and light.state says why it is paused, 19: want and hgig of signal.info, colorspace.label and in_game, 20: glasses (9: reserved for a later capability)
        assertThat(CoreProtocol.API_MIN).isEqualTo(1);                // a level 1 module (ClipGuard 1.0) still works
        assertThat(CoreProtocol.OP_CAPS).isEqualTo("caps");
        assertThat(CoreProtocol.CAP_SESSION + "." + "open").isEqualTo("session.open");
        assertThat(CoreProtocol.KEY_TOKEN).isEqualTo("token");
        assertThat(CoreProtocol.ACTION_RUN).isEqualTo("org.lumen.module.action.RUN");
        assertThat(CoreProtocol.capabilityOf("light.dim")).isEqualTo(CoreProtocol.CAP_LIGHT);
        assertThat(CoreProtocol.PERMISSION).isEqualTo("org.lumen.permission.CORE");
        assertThat(CoreProtocol.ROWS_ASSET).isEqualTo("lumen_module/rows.tsv");
        // level 9: the overlay modules (waveform, vectorscope, picture brightness) and the HUD fields name these
        assertThat(CoreProtocol.CAP_FRAMES + "." + CoreProtocol.FRAMES_FEED).isEqualTo("frames.feed");
        assertThat(CoreProtocol.CAP_OVERLAY + "." + CoreProtocol.OVERLAY_SHOW).isEqualTo("overlay.show");
        assertThat(CoreProtocol.CAP_OVERLAY + "." + CoreProtocol.OVERLAY_HIDE).isEqualTo("overlay.hide");
        assertThat(CoreProtocol.CAP_HUD + "." + CoreProtocol.HUD_PUT).isEqualTo("hud.put");
        assertThat(CoreProtocol.EV_HUD).isEqualTo("hud");
        // level 13: the module Picture HUD names these
        assertThat(CoreProtocol.CAP_HUD + "." + CoreProtocol.HUD_LINE).isEqualTo("hud.line");
        assertThat(CoreProtocol.KEY_LIGHT).isEqualTo("light");
        assertThat(CoreProtocol.KEY_LIGHT_FULL).isEqualTo("light_full");
        assertThat(CoreProtocol.KEY_HIDDEN_BY + "=" + CoreProtocol.HIDDEN_MENU + "|" + CoreProtocol.HIDDEN_SCREEN)
                .isEqualTo("hidden_by=menu|screen");
        assertThat(java.util.Arrays.asList(CoreProtocol.KEY_PLACE, CoreProtocol.PLACE_TR, CoreProtocol.PLACE_TL,
                CoreProtocol.PLACE_BR, CoreProtocol.PLACE_BL, CoreProtocol.PLACE_BOTTOM, CoreProtocol.KEY_POINT, CoreProtocol.KEY_OSD))
                .containsExactly("place", "tr", "tl", "br", "bl", "bottom", "point", "osd").inOrder();
        assertThat(java.util.Arrays.asList(CoreProtocol.KEY_WANT, CoreProtocol.KEY_HIST, CoreProtocol.KEY_APL, CoreProtocol.KEY_P995,
                CoreProtocol.KEY_LUMA, CoreProtocol.KEY_CB, CoreProtocol.KEY_CR, CoreProtocol.KEY_IMG, CoreProtocol.KEY_FIELDS))
                .containsExactly("want", "hist", "apl", "p995", "luma", "cb", "cr", "img", "fields").inOrder();
        assertThat(new int[] {CoreProtocol.FEED_MS, CoreProtocol.FEED_W, CoreProtocol.FEED_H, CoreProtocol.MAX_BYTES})
                .isEqualTo(new int[] {250, 160, 90, 65536});
        // level 14: the rates of signal.info, each its own key and unit
        assertThat(java.util.Arrays.asList(CoreProtocol.KEY_RATE_CENTI, CoreProtocol.KEY_RATE_MILLI, CoreProtocol.KEY_VIDEO_MILLI,
                CoreProtocol.KEY_PANEL_HZ, CoreProtocol.KEY_ANDROID_CENTI))
                .containsExactly("rate_centi", "rate_milli", "video_milli", "panel_hz", "android_centi").inOrder();
        // level 6: the 3D modules name these
        assertThat(CoreProtocol.CAP_STEREO + "." + CoreProtocol.STEREO_SET).isEqualTo("stereo.set");
        assertThat(CoreProtocol.STEREO_RECEIVER).isEqualTo("receiver");
        assertThat(CoreProtocol.STEREO_OFF).isEqualTo("off");
        assertThat(CoreProtocol.EV_STEREO).isEqualTo("stereo");
        assertThat(CoreProtocol.KEY_STRUCTURE).isEqualTo("structure");
        assertThat(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_SET).isEqualTo("rows.set");
        // level 7: a module's kernel modules (the root loader's request names these too)
        assertThat(CoreProtocol.CAP_KMOD + "." + CoreProtocol.KMOD_LOAD).isEqualTo("kmod.load");
        assertThat(CoreProtocol.KMOD_ASSET).isEqualTo("lumen_kmod/kmod.rows");
        assertThat(CoreProtocol.KMOD_NO_PROFILE).isEqualTo("no_profile");
        assertThat(CoreProtocol.KEY_PROFILE).isEqualTo("profile");
        // level 8: the CEC tools and EDID info modules name these (EDID read only: no write verb exists)
        assertThat(CoreProtocol.CAP_CEC + "." + CoreProtocol.CEC_SEND).isEqualTo("cec.send");
        assertThat(CoreProtocol.CAP_CEC + "." + CoreProtocol.CEC_HISTORY).isEqualTo("cec.history");
        assertThat(CoreProtocol.KEY_FRAME).isEqualTo("frame");
        assertThat(CoreProtocol.CEC_UNSUPPORTED).isEqualTo("unsupported");
        assertThat(CoreProtocol.CAP_EDID + "." + CoreProtocol.EDID_READ).isEqualTo("edid.read");
        assertThat(CoreProtocol.KEY_DATA).isEqualTo("data");
        // level 10: the Dolby Vision per input module names these
        assertThat(CoreProtocol.CAP_HDMI_DV + "." + CoreProtocol.HDMI_DV_SET).isEqualTo("hdmi_dv.set");
        assertThat(CoreProtocol.CAP_HDMI_DV + "." + CoreProtocol.HDMI_DV_INFO).isEqualTo("hdmi_dv.info");
        assertThat(CoreProtocol.CAP_HDMI_DV + "." + CoreProtocol.HDMI_DV_BACK).isEqualTo("hdmi_dv.back");
        assertThat(CoreProtocol.KEY_OFF).isEqualTo("off");
        assertThat(CoreProtocol.HDMI_DV_NO_DV).isEqualTo("no_dv");
        // level 11: the Dolby Vision black level row of the same module names these
        assertThat(CoreProtocol.CAP_DV_BLACK + "." + CoreProtocol.DV_BLACK_SET).isEqualTo("dv_black.set");
        assertThat(CoreProtocol.CAP_DV_BLACK + "." + CoreProtocol.DV_BLACK_INFO).isEqualTo("dv_black.info");
        assertThat(CoreProtocol.CAP_DV_BLACK + "." + CoreProtocol.DV_BLACK_BACK).isEqualTo("dv_black.back");
        assertThat(CoreProtocol.DV_BLACK_CORRECTED + " " + CoreProtocol.DV_BLACK_STOCK).isEqualTo("corrected stock");
        assertThat(CoreProtocol.DV_BLACK_NO_FILES + " " + CoreProtocol.DV_BLACK_HAL).isEqualTo("no_files hal");
        assertThat(CoreProtocol.KEY_TMIN + " " + CoreProtocol.KEY_FILES).isEqualTo("tmin files");
        // level 12: the Auto colour space module names these
        assertThat(CoreProtocol.CAP_COLOR_SPACE + "." + CoreProtocol.COLORSPACE_INFO).isEqualTo("colorspace.info");
        assertThat(CoreProtocol.CAP_COLOR_SPACE + "." + CoreProtocol.COLORSPACE_SET).isEqualTo("colorspace.set");
        assertThat(CoreProtocol.COLORSPACE_NOT_A_VALUE + " " + CoreProtocol.COLORSPACE_VENDOR).isEqualTo("value vendor");
        assertThat(CoreProtocol.KEY_PRESENT + " " + CoreProtocol.KEY_HDR_TYPE + " " + CoreProtocol.KEY_LABEL + " "
                + CoreProtocol.KEY_GAME + " " + CoreProtocol.KEY_MODE).isEqualTo("present hdr_type label game mode");
        assertThat(CoreProtocol.EV_SIGNAL).isEqualTo("signal");
        // level 19: the same module
        assertThat(CoreProtocol.CAP_COLOR_SPACE + "." + CoreProtocol.COLORSPACE_LABEL + " " + CoreProtocol.KEY_IN_GAME).isEqualTo("colorspace.label in_game");
        // level 17: the module Cooling fan names these
        assertThat(CoreProtocol.CAP_FAN + "." + CoreProtocol.FAN_INFO).isEqualTo("fan.info");
        assertThat(CoreProtocol.CAP_FAN + "." + CoreProtocol.FAN_SET).isEqualTo("fan.set");
        assertThat(java.util.Arrays.asList(CoreProtocol.FAN_AUTO, CoreProtocol.FAN_NOT_A_VALUE, CoreProtocol.FAN_PERFORMANCE, CoreProtocol.FAN_CHANGED, CoreProtocol.FAN_NOT_NOW,
                CoreProtocol.FAN_VENDOR)).containsExactly("auto", "value", "performance", "changed", "not_now", "vendor").inOrder();
        // level 18: the module Dynamic laser names these
        assertThat(CoreProtocol.KEY_PAUSED + " " + CoreProtocol.KEY_REASON).isEqualTo("paused reason");
        assertThat(java.util.Arrays.asList(CoreProtocol.LIGHT_OFF, CoreProtocol.LIGHT_HDR, CoreProtocol.LIGHT_3D, CoreProtocol.LIGHT_GAME, CoreProtocol.LIGHT_BOOST,
                CoreProtocol.LIGHT_IRIS, CoreProtocol.LIGHT_DBLE, CoreProtocol.LIGHT_UNREAD)).containsExactly("off", "hdr", "3d", "game", "boost", "iris", "dble", "unread").inOrder();
        // level 20: the module Bluetooth 3D glasses names these
        assertThat(java.util.Arrays.asList(CoreProtocol.GLASSES_INFO, CoreProtocol.GLASSES_SET, CoreProtocol.GLASSES_BACK)).containsExactly("info", "set", "back").inOrder();
        assertThat(CoreProtocol.CAP_GLASSES + " " + CoreProtocol.EV_GLASSES).isEqualTo("glasses glasses");
        assertThat(java.util.Arrays.asList(CoreProtocol.GLASSES_OFF, CoreProtocol.GLASSES_STARTING, CoreProtocol.GLASSES_READY, CoreProtocol.GLASSES_ON,
                CoreProtocol.GLASSES_OTHER_FIRMWARE, CoreProtocol.GLASSES_FAILED)).containsExactly("off", "starting", "ready", "on", "other_firmware", "failed").inOrder();
        assertThat(java.util.Arrays.asList(CoreProtocol.GLASSES_NO_CHIP, CoreProtocol.GLASSES_BLUETOOTH, CoreProtocol.GLASSES_RESTART, CoreProtocol.GLASSES_CHIP, CoreProtocol.GLASSES_SERVICE,
                CoreProtocol.GLASSES_NOT_A_VALUE, CoreProtocol.GLASSES_NOT_NOW)).containsExactly("no_chip", "bluetooth", "restart", "chip", "service", "value", "not_now").inOrder();
        assertThat(CoreProtocol.KEY_STATE + " " + CoreProtocol.KEY_SWAP_EYES + " " + CoreProtocol.KEY_GUARD_US + " " + CoreProtocol.KEY_TRIM_US).isEqualTo("state swap_eyes guard_us trim_us");
        // level 19: the module Lumen HDR names it
        assertThat(CoreProtocol.KEY_HGIG).isEqualTo("hgig");
    }
}
