// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.waveform;

import org.lumen.scopes.ScopeService;
import org.lumen.scopes.Scopes;

/** Waveform's run service: Lumen Core binds it while the Waveform row is on (lumen-scopes ScopeService, WaveformScope). */
public final class WaveformService extends ScopeService {
    @Override protected String tag() { return "LumenWaveform"; }

    @Override protected String titleKey() { return "waveform_row"; }

    @Override protected Scopes.Scope scope(String title) { return new Scopes.WaveformScope(title); }
}
