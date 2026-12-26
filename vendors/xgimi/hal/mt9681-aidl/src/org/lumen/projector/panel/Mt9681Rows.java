// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.PictureResets;
import org.lumen.projector.picture.PicturePageHal;
import org.lumen.projector.source.HdmiHal;

import java.util.Set;

/**
 * One section of the menu ({@link Mt9681Features}): reads its rows and writes its features with the stock
 * sequences, on the HAL thread unless noted. A section never sends a call for a feature of another section.
 */
public abstract class Mt9681Rows {
    public final RowsEnv env;
    public final PicturePageHal page;
    public final HdmiHal hdmi;
    public final Mt9681Features.Host host;
    public final Set<FeatureId> features;

    public Mt9681Rows(RowsEnv env) {
        this.env = env;
        this.page = env.page;
        this.hdmi = env.hdmi;
        this.host = env.host;
        this.features = env.features;
    }

    /** Puts its rows into a state that is being read. HAL thread. */
    public void readRows(MenuState.Builder b) {}

    /** After a write of any section, with its answer. HAL thread. */
    public void reported(FeatureId feature, String value, Result r) {}

    /** Writes {@code feature} and reads back, or null when the feature is not in this section. */
    public abstract Result set(FeatureId feature, String value) throws Exception;

    /** Runs {@code action} and reads back, or null when it is not in this section. HAL thread. */
    public Result run(FeatureId action) throws Exception { return null; }

    /**
     * The word of a value that the vendor gave: "" for one that is none of the options, so its list stays open with nothing marked and the row says
     * Other. A value that was not read has no word at all: its reading throws, and the row says that.
     */
    public static String word(String token) { return token == null ? "" : token; }

    public MenuState readNow() { return env.now.get(); }

    public Result check(boolean ok) {
        MenuState after = readNow();
        return ok ? Result.done(after) : Result.failed(after);
    }

    /** A reset of this section (HAL thread) with what the vendor leaves wrong after it ({@link PictureResets}). */
    Result reset(PictureResets.Part part, PictureResets.Vendor vendor) throws Exception {
        return check(PictureResets.run(part, env.game, host.game(), vendor));
    }
}
