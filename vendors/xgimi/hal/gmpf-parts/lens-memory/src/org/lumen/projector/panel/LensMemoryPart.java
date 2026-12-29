// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.LensList;
import org.lumen.menu.ProjectorFeatures.LensPositions;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.GmpfPart;
import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;
import org.lumen.projector.geometry.LensMemory;
import org.lumen.projector.geometry.LensMemoryStore;
import org.lumen.projector.geometry.LensRecall;
import org.lumen.projector.geometry.NetworkSteps;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;

/**
 * The stored positions of the lens of the T10: their page, and the way back to one for the network API, over the vendor's own list ({@link GmpfLensMemory}).
 * Every way back is the vendor's, with its autofocus at the end. Lumen has never moved the shift motor of this projector by itself (setTiltShiftMove is a
 * banned call), so it keeps no copies of the positions, and the page has no "restore without autofocus".
 */
public final class LensMemoryPart implements GmpfPart {
    private LensMemory memory;
    /** A way back takes the vendor some seconds, and the thread of the other calls does not wait for it. */
    private SafeHandler steps;

    private synchronized LensMemory memory(Context app) {
        if (memory == null) memory = new LensMemory(new GmpfLensMemory(app), null, new LensMemoryStore(app));
        return memory;
    }

    private synchronized SafeHandler steps() {
        if (steps == null) steps = SafeHandler.newThread("lumen-lens");
        return steps;
    }

    @Override public FeatureId screen() { return FeatureId.ZOOM_MEMORY; }

    @Override public void start(Context app) { }

    /** As the other pages that move the picture, not in 3D and not at the top speed of a game ({@link KeystoneRule}). The menu stays until the vendor has answered that. */
    @Override public void open(Context app, Runnable back) {
        Hal.query(KeystoneRule::refusal, no -> {
            if (no == null) {
                Ui.toast(app, R.string.toast_not_ready);
            } else if (no != 0) {
                Notify.show(app, app.getString(R.string.lumen_m_lens_memory), app.getString(no));
            } else {
                OverlayHost.get(app).dismissAll(true);
                if (!LensMemoryActivity.open(app, new Page(app), back)) Ui.toast(app, R.string.toast_failed);
            }
        });
    }

    private final class Page implements LensMemoryHost {
        private final Context app;

        Page(Context app) { this.app = app; }

        @Override public boolean mayOpen(Context c) {
            int no = Hal.isReady() ? EdgeGrid.taken() : R.string.toast_not_ready;
            if (no != 0) Ui.toast(c, no);
            return no == 0;
        }

        @Override public LensMemory memory() { return LensMemoryPart.this.memory(app); }

        @Override public void run(Runnable step) { steps().post(step); }
    }

    @Override public LensPositions lens(Context app) {
        LensRecall list = new LensRecall(memory(app), NetworkSteps.eyes(app));
        return new LensPositions() {
            @Override public LensList lensList() { return list.lensList(); }

            @Override public String lensBusy() { return list.lensBusy(); }

            @Override public Result lensRecall(int id) {
                Result no;
                try {
                    no = Hal.readNow(KeystoneRule::refused);
                } catch (Exception e) {
                    return Result.notReady();
                }
                return no != null ? no : list.lensRecall(id);
            }
        };
    }
}
