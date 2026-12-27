// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.R;
import org.lumen.projector.audio.JmgoPeq;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.audio.PeqProfile;
import org.lumen.projector.host.MenuParts;
import org.lumen.projector.ui.Page;

/** What a JMGO projector puts into the shared menu: the projector under it, and the page of its equalizer. */
public final class JmgoMenu implements MenuParts {
    @Override public ProjectorFeatures features(Context app) { return new JmgoFeatures(app); }

    @Override public MenuController.Pages pages(Context app, ProjectorFeatures f) { return new Pages(app); }

    private static final class Pages implements MenuController.Pages {
        private final Context app;
        private PeqPage equalizer;

        Pages(Context app) { this.app = app; }

        @Override public Page page(FeatureId id, MenuController menu) {
            PeqEngine engine = PeqEngine.get();
            if (id != FeatureId.SOUND_EQ || engine == null) return null;
            if (equalizer == null) equalizer = new PeqPage(app, engine, () -> read(menu));
            return equalizer.page();
        }

        /** One curve for every sound: the vendor has no sound mode that Lumen changes. */
        private void read(MenuController menu) {
            JmgoPeq.ask(works -> {
                equalizer.show(PeqProfile.ANY_MODE, works, app.getString(R.string.eq_speaker_only));
                menu.refreshPage(equalizer.page());
            });
        }
    }
}
