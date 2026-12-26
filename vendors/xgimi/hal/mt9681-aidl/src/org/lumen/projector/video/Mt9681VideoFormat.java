// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.video;

import android.content.Context;

import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.Unit;
import org.lumen.projector.source.Mt9681SwitchBlank;

/**
 * The MT9681 family's part of the stock video format behaviour (part video-format): the facts come from the unit's
 * own stock feature.xml (capacity_hdr_screen, support_dolby_vision, display_picture_mode_version: the X50, TITAN and
 * RS30 trees have 63, true, 3; MIRA and AURA have no Dolby Vision), the rules run on this app's HAL thread, the TV events
 * come from lumen-hdmi TvEvents. Calls: TV 78 getHdrType, DisplayManager 138 / 139 setDolbyDefaultMode /
 * getDolbyDefaultMode, GmAudioManager 3 getAudioOutput and 40 getSoundProcessType (allowed_lumenprojector.tsv).
 */
public final class Mt9681VideoFormat {
    private Mt9681VideoFormat() {}

    /** AiScenes.install (process start): reads the feature file on the HAL thread, then installs. */
    public static void install(Context ctx) {
        Context app = ctx.getApplicationContext();
        HalThread.post("video format", g -> {
            VideoFormatRules.Model m = VideoFormatRules.Model.parse(Mt9681SwitchBlank.featureXml(Unit.model()));
            VideoFormat.install(app, m, r -> HalThread.post("video format", x -> r.run()), hal(g));
        });
    }

    public static VideoFormat.Hal hal(Clients g) {
        return new VideoFormat.Hal() {
            @Override public int hdrType() throws Exception { return g.picture.hdrType(); }

            @Override public int dolbyDefaultMode() throws Exception { return g.picture.dolbyDefaultMode(); }

            @Override public void setDolbyDefaultMode(int mode) throws Exception { g.picture.dolbyDefaultModeSet(mode); }

            @Override public int audioOutput() throws Exception { return g.sound.audioOutputRead(); }

            @Override public int soundProcessType() throws Exception { return g.sound.soundProcess(); }
        };
    }
}
