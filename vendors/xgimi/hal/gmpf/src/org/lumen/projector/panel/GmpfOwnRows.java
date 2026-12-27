// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.geometry.LevelAngles;
import org.lumen.projector.hal.ColorSpace;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.picture.ContrastHold;

import java.util.function.Consumer;

/**
 * The part of the menu that one gmpf family has for itself: its own rows, read after the common ones, and the calls that its stock makes around a common
 * one. All of it runs on the HAL thread, but for {@link #set}, {@link #angles} and {@link #told}.
 */
abstract class GmpfOwnRows extends GmpfRows {
    GmpfOwnRows(GmpfFeatures menu) { super(menu); }

    /** A change that the vendor may answer by turning dynamic black off. */
    interface Change { void send() throws Exception; }

    /** The rows Projection and Rear projection as this stock asks and writes them. */
    abstract PlacementRows placement();

    /** The level angles of the keystone page, null on a model without them. Main thread. */
    LevelAngles angles() { return null; }

    /** Who hears of a change besides {@code cb}, which is answered first. Main thread. */
    Consumer<Result> told(FeatureId f, String v, Consumer<Result> cb) { return cb; }

    /** What the picture mode is, by the answers in {@code in} and what only this family asks for it. */
    abstract PictureNow picture(Snapshot in, GmpfClient g);

    /** Before a light level, which goes out unless this is a refusal or a failure: null, or done with what the stock says about it. */
    Result beforeLight(GmpfClient g, Gmpf2Client g2) throws Exception { return null; }

    /** Before a picture mode of the model: a refusal, done when it is in use already, or null when it goes out. */
    Result beforePictureMode(int mode, GmpfClient g, Gmpf2Client g2) throws Exception { return null; }

    /** Before the game mode On or Auto: a refusal, or null when it may go out. */
    Result beforeGame(GmpfClient g) throws Exception { return null; }

    /**
     * Light level, colour temperature and Boost: the dynamic black on the screen after it is the one that the option Same
     * contrast holds from now on. {@code cause}: the title of the row, the name of a string resource, null where the stock says
     * nothing. Null when done, or done with what the stock says about it.
     */
    Result change(String cause, GmpfClient g, Gmpf2Client g2, Change c) throws Exception {
        c.send();
        ContrastHold.mutex(g, g2);
        return null;
    }

    /** The colour space of the picture: null when done, or a refusal, or done with what the stock says about it. */
    abstract Result colorSpace(ColorSpace cs, GmpfClient g, Gmpf2Client g2) throws Exception;

    /** Before the switch of the dynamic black: a refusal, or null when it goes out. */
    Result beforeDynamicBlack(GmpfClient g) { return null; }

    /** Boost on or off: null when done. */
    abstract Result boost(boolean on, GmpfClient g, Gmpf2Client g2) throws Exception;

    /** Ultra 120 Hz and the original frame rate, which only the Z9X line has. */
    Result ultra120(boolean on, GmpfClient g, Gmpf2Client g2) throws Exception { return Result.failed(null); }

    Result nativeFps(boolean on, GmpfClient g, Gmpf2Client g2) throws Exception { return Result.failed(null); }

    /** The stock's restore of the picture, while the real-time keystone pauses. */
    abstract Result restoreKeystone(GmpfClient g, Gmpf2Client g2) throws Exception;
}
