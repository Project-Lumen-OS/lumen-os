// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.diag;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ValueSource;
import org.lumen.projector.R;
import org.lumen.sensors.DiagPanel;

import java.util.Collections;
import java.util.Set;
import java.util.function.Consumer;

/** The row Diagnostics of the page For developers: the text of the adapter in the sheet of the sensor card. */
public final class DiagnosticsRow implements ValueSource {
    private final Context app;
    private final DiagPanel.Source text;

    public DiagnosticsRow(Context c, DiagPanel.Source text) {
        this.app = c.getApplicationContext();
        this.text = text;
    }

    @Override public Set<FeatureId> features() { return Collections.singleton(FeatureId.SETTINGS_DIAGNOSTICS); }

    /** The row opens a screen and has no value. */
    @Override public void read(MenuState now, MenuState.Builder b) { }

    @Override public void set(FeatureId f, String v, Consumer<Result> cb) { cb.accept(Result.failed(null)); }

    @Override public boolean open(FeatureId f, Runnable back) {
        DiagPanel.show(app, app.getString(R.string.lumen_m_diag), text);
        return true;
    }
}
