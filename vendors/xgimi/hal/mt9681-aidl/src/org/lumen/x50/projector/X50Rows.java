// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;

import java.util.Set;

/**
 * One section of the X50 adapter ({@link X50Features}): reads its rows and writes its features with the stock
 * sequences, on the HAL thread unless noted. A section never sends a call for a feature of another section.
 */
abstract class X50Rows {
    final X50RowsEnv env;
    final Hal hal;
    final HdmiHal hdmi;
    final X50Features.Host host;
    final Set<FeatureId> features;

    X50Rows(X50RowsEnv env) {
        this.env = env;
        this.hal = env.hal;
        this.hdmi = env.hdmi;
        this.host = env.host;
        this.features = env.features;
    }

    /** Writes {@code feature} and reads back, or null when the feature is not in this section. */
    abstract Result set(FeatureId feature, String value) throws Exception;

    MenuState readNow() { return env.now.get(); }

    Result check(boolean ok) {
        MenuState after = readNow();
        return ok ? Result.done(after) : Result.failed(after);
    }
}
