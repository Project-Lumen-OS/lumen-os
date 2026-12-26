// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.projector.audio.SoundHal;
import org.lumen.projector.display.ThreeDHal;
import org.lumen.projector.eye.EyeHal;
import org.lumen.projector.eye.EyeSequences;
import org.lumen.projector.game.GameHal;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.hal.Clients;
import org.lumen.projector.model.FirmwareRows;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.picture.ColorHal;
import org.lumen.projector.picture.CustomPictureHal;
import org.lumen.projector.picture.NarrowLight;
import org.lumen.projector.picture.PictureHal;
import org.lumen.projector.picture.PicturePageHal;
import org.lumen.projector.picture.ProPictureHal;
import org.lumen.projector.source.HdmiHal;

import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** What every section of the X50 adapter shares: HAL clients, threads, the Android side, the model's features. */
public final class RowsEnv {
    final EyeHal eye;
    public final GeometryHal geometry;
    public final PicturePageHal page;
    public final PictureHal picture;
    public final ProPictureHal pro;
    final CustomPictureHal custom;
    final ColorHal color;
    public final ThreeDHal threeD;
    public final HdmiHal hdmi;
    final GameHal game;
    final SoundHal sound;
    final EyeSequences.Props props;
    final String bootModel;
    public final Executor halThread, main;
    final Mt9681Features.Host host;
    final Set<FeatureId> features;
    /** What the stock menu of this model has: its picture modes, colour rows and own rows. */
    public final ModelMenu menu;
    /** The eye row of this model's menu offers the modes of the vendor (MenuTokens.eyeModes), else it is a switch. */
    final boolean eyeModes;
    /** The light rows of this model's stock (light level, iris, dynamic black), null for a model without them. */
    public final StockLight light;
    /** The stock menu keeps the AI contrast switch while HDR plays (FirmwareRows.aiContrastInHdr). */
    final boolean aiContrastInHdr;
    /** The user's light level at the narrow stops of the iris, null in an app without that part. */
    final NarrowLight narrow;
    /** Reads the whole state again (HAL thread), after every write. */
    final Supplier<MenuState> now;

    /** {@code firmware}: that of the stock which runs, "" unknown. {@code eyeOptions}: what the eye row of the model's menu offers, null for the switch. */
    RowsEnv(Clients vendor, EyeSequences.Props props, String bootModel, String firmware, Executor halThread, Executor main,
            Mt9681Features.Host host, Set<FeatureId> features, Supplier<MenuState> now, List<String> eyeOptions) {
        this.eye = vendor.eye;
        this.geometry = vendor.geometry;
        this.page = vendor.picture;
        this.picture = vendor.picture;
        this.pro = vendor.picture;
        this.custom = vendor.picture;
        this.color = vendor.color;
        this.threeD = vendor.stereo;
        this.hdmi = vendor.hdmi;
        this.game = vendor.game;
        this.sound = vendor.sound;
        this.props = props;
        this.bootModel = bootModel;
        this.halThread = halThread;
        this.main = main;
        this.host = host;
        this.features = features;
        this.menu = ModelMenu.of(bootModel);
        this.light = StockLight.of(bootModel);
        this.aiContrastInHdr = FirmwareRows.aiContrastInHdr(bootModel, firmware);
        this.eyeModes = MenuTokens.eyeModes(eyeOptions);
        this.narrow = host == null ? null : host.narrowLight();
        this.now = now;
    }
}
