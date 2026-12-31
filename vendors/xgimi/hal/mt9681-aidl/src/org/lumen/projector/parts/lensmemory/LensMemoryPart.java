// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.lensmemory;

import android.content.Context;
import android.os.SystemProperties;

import org.lumen.hal.HashRule;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.Mt9681Part;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.geometry.LensMemory;
import org.lumen.projector.geometry.LensMemoryStore;
import org.lumen.projector.geometry.LensRecall;
import org.lumen.projector.geometry.Mt9681Card;
import org.lumen.projector.geometry.NetworkSteps;
import org.lumen.projector.hal.PictureGmpf;
import org.lumen.projector.model.ModelRows;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.LensMemoryActivity;
import org.lumen.projector.panel.LensMemoryHost;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.picture.IrisLooks;

import java.util.EnumSet;
import java.util.Set;

/** The stored lens positions: their page and the recall of the network API, over one list with Lumen's own copies. */
public final class LensMemoryPart implements Mt9681Part {
    private LensMemory memory;

    private synchronized LensMemory memory(Context app) {
        if (memory == null) {
            LensMemoryGmpf h = new LensMemoryGmpf();
            memory = new LensMemory(h, new Mt9681Lens(h, new PictureGmpf()), new LensMemoryStore(app)).arrives(IrisLooks::placed);
        }
        return memory;
    }

    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.ZOOM_MEMORY); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        return LensMemoryActivity.open(app, new LensMemoryHost() {
            /** The menu of the model names the row, and its firmware has the calls (GmpfFirmware.LENS_MEMORY). */
            @Override public boolean mayOpen(Context c) {
                return Unit.known() && MenuController.profile(c).has(FeatureId.ZOOM_MEMORY)
                        && ModelRows.of(Unit.model(), SystemProperties.get(HashRule.FIRMWARE_PROP, "")).contains(FeatureId.ZOOM_MEMORY)
                        && EyeCover.allows(c, "lens memory") && !Mt9681Card.refused(c);
            }

            @Override public LensMemory memory() { return LensMemoryPart.this.memory(app); }

            @Override public void run(Runnable step) { Mt9681Card.post(step); }
        }, back);
    }

    @Override public ProjectorFeatures.LensPositions lens(Context app) { return new LensRecall(memory(app), NetworkSteps.eyes(app)); }
}
