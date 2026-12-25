// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.projector.game.GameHal;

import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** What every section of the X50 adapter shares: HAL clients, threads, the Android side, the model's features. */
final class X50RowsEnv {
    final Hal hal;
    final HdmiHal hdmi;
    /** The calls of the game mode (null where the app has no such client: its rows are not written then). */
    final GameHal game;
    /** The stock 3D calls (picture.3d). */
    final ThreeDHal threeD;
    /** The RS30's own picture rows (null where the app has no such client: those rows read nothing, refuse writes). */
    final PictureHal picture;
    /** The X50 family's stock picture rows (null where the app has no such client: those rows read nothing, refuse writes). */
    final ProPictureHal pro;
    /** The X50 family's colour and screen pages (null where the app has no such client: those rows read nothing, refuse writes). */
    final ColorHal color;
    /** The stock sound page calls (strong effect, volume balance), null where the app has no such client. */
    final SoundHal sound;
    final Sequences.Props props;
    final String bootModel;
    final Executor halThread, main;
    final Mt9681Features.Host host;
    final Set<FeatureId> features;
    /** This model's stock menu: picture modes, colour rows, its own stock rows. */
    final ModelMenu menu;
    /** The eye row of this model's menu profile has the vendor modes (X50MenuTokens.eyeModes), else it is a switch. */
    final boolean eyeModes;
    /** This model's stock light rows (light level, iris, dynamic black), null for a model without a row. */
    final StockLight light;
    /** The stock menu keeps the AI contrast switch while HDR content plays (X50FirmwareRows.aiContrastInHdr). */
    final boolean aiContrastInHdr;
    /** The user's light level at the narrow stops of the iris, null in an app without that part. */
    final NarrowLight narrow;
    /** The adapter's readNow (HAL thread): the read-back of every write. */
    final Supplier<MenuState> now;

    X50RowsEnv(Hal hal, HdmiHal hdmi, GameHal game, PictureHal picture, ProPictureHal pro, ColorHal color, ThreeDHal threeD, SoundHal sound,
               Sequences.Props props, String bootModel, Executor halThread, Executor main, Mt9681Features.Host host,
               Set<FeatureId> features, Supplier<MenuState> now) {
        this(hal, hdmi, game, picture, pro, color, threeD, sound, props, bootModel, "", halThread, main, host, features, now, null);
    }

    /**
     * {@code firmware}: the running stock firmware ("" unknown), {@code eyeOptions}: the eye options of this model's menu
     * profile (null: the switch).
     */
    X50RowsEnv(Hal hal, HdmiHal hdmi, GameHal game, PictureHal picture, ProPictureHal pro, ColorHal color, ThreeDHal threeD, SoundHal sound,
               Sequences.Props props, String bootModel, String firmware, Executor halThread, Executor main,
               Mt9681Features.Host host, Set<FeatureId> features, Supplier<MenuState> now, List<String> eyeOptions) {
        this.hal = hal;
        this.hdmi = hdmi;
        this.game = game;
        this.threeD = threeD;
        this.picture = picture;
        this.pro = pro;
        this.color = color;
        this.sound = sound;
        this.props = props;
        this.bootModel = bootModel;
        this.halThread = halThread;
        this.main = main;
        this.host = host;
        this.features = features;
        this.menu = ModelMenu.of(bootModel);
        this.light = StockLight.of(bootModel);
        this.aiContrastInHdr = X50FirmwareRows.aiContrastInHdr(bootModel, firmware);
        this.eyeModes = X50MenuTokens.eyeModes(eyeOptions);
        this.narrow = host == null ? null : host.narrowLight();
        this.now = now;
    }
}
