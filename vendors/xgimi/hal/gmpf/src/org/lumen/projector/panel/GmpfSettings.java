// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.Hal;
import org.lumen.projector.audio.GmpfPeq;
import org.lumen.projector.cec.EarcLink;
import org.lumen.projector.hal.AspectRatio;
import org.lumen.projector.hal.GameModeOption;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.HdmiRange;
import org.lumen.projector.hal.HdmiSignal;
import org.lumen.projector.hal.MemcLevel;
import org.lumen.projector.hal.OutputTimingInfo;
import org.lumen.projector.hal.PqItem;
import org.lumen.projector.hal.PutMode;
import org.lumen.projector.hal.SoundEffect;
import org.lumen.projector.power.MotionHold;

import java.util.Arrays;

/**
 * What the first interface of the vendor has for the menu of both gmpf families, in the order in which it is asked when a page opens and after every
 * change. The calls are plain getters; one that the family does not have is refused by its client before anything is sent. The settings of the second
 * interface are {@link Gmpf2Settings}, what only one family has is in its own rows ({@link GmpfOwnRows}).
 */
final class GmpfSettings extends GmpfRows {
    private final GmpfOwnRows own;

    GmpfSettings(GmpfFeatures menu, GmpfOwnRows own) {
        super(menu);
        this.own = own;
        reads((in, g, g2) -> in.source = g.getCurrentInputSource());
        reads((in, g, g2) -> in.hdr = g.getHdrType());
        reads((in, g, g2) -> in.pictureMode = g.getPictureModeRaw());
        slider(FeatureId.LAMP, GmpfTables.LIGHT_MIN, GmpfTables.LIGHT_MAX).reads((g, g2) -> g.getLampLevel()).writes(this::light);
        reads((in, g, g2) -> in.lumensMode = g.getLumensModeRaw());
        choice(GmpfTables.MEMC).reads((g, g2) -> g.getMemcLevel()).tries((to, g, g2) -> g.setMemcLevel(MemcLevel.values()[to]));
        picture(FeatureId.PQ_BRIGHTNESS, PqItem.BRIGHTNESS);
        picture(FeatureId.PQ_CONTRAST, PqItem.CONTRAST);
        picture(FeatureId.PQ_SATURATION, PqItem.SATURATION);
        picture(FeatureId.PQ_SHARPNESS, PqItem.SHARPNESS);
        reads((in, g, g2) -> in.format3d = g.getCurrent3DFormat());
        reads((in, g, g2) -> in.to2d = g.is3DTo2DEnabled());
        reads((in, g, g2) -> {
            GameModeOption o = g.getGameModeOption();
            in.gameOption = o == null ? null : o.wire;
        });
        choice(GmpfTables.ASPECT).reads((g, g2) -> g.getAspectRatioRaw()).onHdmi().tries((to, g, g2) -> g.setAspectRatio(ratio(to)));
        reads((in, g, g2) -> {
            SoundEffect e = g.getSoundEffect();
            in.soundEffect = e == null ? null : e.wire;
        });
        reads((in, g, g2) -> in.dts = g.getDtsEffects());
        reads((in, g, g2) -> in.soundProcess = g.getSoundProcessRaw());
        toggle(FeatureId.EYE).reads((g, g2) -> g.getEyeProtection()).sends((on, g, g2) -> g.setEyeProtection(on));
        // on turns the obstacle avoidance on too, and that off turns the fit to the screen off
        toggle(FeatureId.KEYSTONE_CURTAIN).reads((g, g2) -> g.getCurtainFit()).tells((on, g, g2) -> Hal.setCurtainFitCoupled(g, on));
        toggle(FeatureId.KEYSTONE_OBSTACLE).reads((g, g2) -> g.getObstacleAvoid()).tells((on, g, g2) -> Hal.setObstacleAvoidCoupled(g, on));
        toggle(FeatureId.KEYSTONE_ON_POWER).reads((g, g2) -> g.getPowerOnAk()).tells((on, g, g2) -> g.setPowerOnAk(on));
        toggle(FeatureId.POWER_ON_AC).reads((g, g2) -> g.getPowerOnMode()).writes((on, g, g2) -> {
            g.setPowerOnMode(on);
            return kept(g.getPowerOnMode() == on);
        });
        reads((in, g, g2) -> in.temperature = g.getSystemTemperature());
        // two names of one switch in the stock trees, read once
        toggle(FeatureId.KEYSTONE_ON_MOVE).reads((g, g2) -> g.getMoveAk()).first(on -> MotionHold.userSetKeystone()).looks(this::keystoneOnMove);
        toggle(FeatureId.KEYSTONE_REALTIME).first(on -> MotionHold.userSetKeystone()).looks(this::keystoneOnMove);
        reads((in, g, g2) -> {
            PutMode m = g.getPutMode();
            in.putMode = m == null ? null : m.wire;
        });
        reads((in, g, g2) -> in.autoFlip = g.getAutoReverse());
        toggle(FeatureId.SOUND_LEVELING).reads((g, g2) -> g.getVolumeBalance()).first(on -> prefs.edit().putBoolean(SoundProfiles.KEY_VOLUME_LEVELING, on).apply()).sends((on, g, g2) -> {
            boolean yes = g.setVolumeBalance(on);
            GmpfPeq.afterVendorCall(g, "volume leveling " + on);
            return yes;
        });
        toggle(FeatureId.SOUND_EARC).reads((g, g2) -> g.getEarc()).sends((on, g, g2) -> EarcLink.setUser(() -> g.setEarc(on), on));
        choice(GmpfTables.HDMI_RANGE).reads((g, g2) -> g.getHdmiRange()).onHdmi().sends((to, g, g2) -> g.setHdmiRange(HdmiRange.values()[to]));
        choice(GmpfTables.EDID).reads((g, g2) -> g.getEdidVersion()).onHdmi().writes((to, g, g2) -> {
            took(g.setEdidVersion(to));
            return Result.done(null, Note.titled("hdmi_mode_note"));
        });
        toggle(FeatureId.PICTURE_ULTRA120).reads((g, g2) -> {
            OutputTimingInfo t = g.getOutputTimingInfo();
            return t == null ? null : t.isUltra120();
        }).writes(own::ultra120);
        reads((in, g, g2) -> {
            HdmiSignal h = g.getHdmiInfo();
            in.hdmiRate = h != null && h.plausible() ? h.frameRateCenti : null;
        });
        // of the second interface, which connects on its first use: without this answer it is not there, and the menu asks nothing else of it
        toggle(FeatureId.BOOST).reads((g, g2) -> g2.isBoost()).writes(own::boost);
    }

    private void picture(FeatureId f, PqItem item) {
        slider(f, GmpfTables.PQ_MIN, GmpfTables.PQ_MAX).reads((g, g2) -> g.getPq(item)).tries((to, g, g2) -> g.setPq(item, to));
    }

    private Result light(int level, GmpfClient g, Gmpf2Client g2) throws Exception {
        Result first = own.beforeLight(g, g2);
        if (first != null && first.kind != ResultKind.DONE) return first;
        Result said = own.change("panel_lamp", g, g2, () -> g.setLampLevel(level));
        return said != null ? said : first;
    }

    private void keystoneOnMove(boolean on, GmpfClient g, Gmpf2Client g2) throws Exception {
        GmpfCorners.resumeAfterAngles(app, g);
        g.setMoveAk(on);
    }

    private static AspectRatio ratio(int wire) { return Arrays.stream(AspectRatio.values()).filter(a -> a.wire == wire).findFirst().orElseThrow(); }
}
