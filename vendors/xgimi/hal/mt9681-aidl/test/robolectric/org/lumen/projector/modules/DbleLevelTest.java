// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.os.SystemClock;

import org.junit.Test;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.panel.MenuHost;

import java.util.ArrayList;
import java.util.List;

/** How strong the vendor's dynamic black is, as a module of the Store hears it: it follows a model that was measured on the page of the X50 line. */
public final class DbleLevelTest extends Mt9681Evening {
    private String level(String model, int vendor) {
        on(model);
        FakeVendor.answers("getDynamicBlackLevel", vendor);
        List<String> out = new ArrayList<>();
        MenuHost.halThread().execute(() -> out.add(DbleStrength.of(code(model), CoreLight.dimHal(), SystemClock::uptimeMillis).get()));
        settle();
        assertThat(out).hasSize(1);
        return out.get(0);
    }

    @Test public void onlyTheLevelOfThePageIsKnown() {
        assertThat(level("g0111", 3)).isEqualTo("high");
        assertThat(level("g0111", 1)).isEqualTo("low");
        for (int step = 0; step <= 3; step++) assertWithMessage("another dynamic black with four steps").that(level("g0104", step)).isEmpty();
    }
}
