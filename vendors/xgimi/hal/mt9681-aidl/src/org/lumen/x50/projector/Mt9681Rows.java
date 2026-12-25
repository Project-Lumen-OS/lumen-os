// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.game.PictureResets;

import java.util.Set;

/**
 * One section of the X50 adapter ({@link Mt9681Features}): reads its rows and writes its features with the stock
 * sequences, on the HAL thread unless noted. A section never sends a call for a feature of another section.
 */
abstract class Mt9681Rows {
    final RowsEnv env;
    final Hal hal;
    final HdmiHal hdmi;
    final Mt9681Features.Host host;
    final Set<FeatureId> features;

    Mt9681Rows(RowsEnv env) {
        this.env = env;
        this.hal = env.hal;
        this.hdmi = env.hdmi;
        this.host = env.host;
        this.features = env.features;
    }

    /** Puts its rows into a state that is being read. HAL thread. */
    void readRows(MenuState.Builder b) {}

    /** After a write of any section, with its answer. HAL thread. */
    void reported(FeatureId feature, String value, Result r) {}

    /** Writes {@code feature} and reads back, or null when the feature is not in this section. */
    abstract Result set(FeatureId feature, String value) throws Exception;

    /** Runs {@code action} and reads back, or null when it is not in this section. HAL thread. */
    Result run(FeatureId action) throws Exception { return null; }

    MenuState readNow() { return env.now.get(); }

    Result check(boolean ok) {
        MenuState after = readNow();
        return ok ? Result.done(after) : Result.failed(after);
    }

    /** A reset of this section (HAL thread) with what the vendor leaves wrong after it ({@link PictureResets}). */
    Result reset(PictureResets.Part part, PictureResets.Vendor vendor) throws Exception {
        return check(PictureResets.run(part, env.game, host.game(), vendor));
    }
}
