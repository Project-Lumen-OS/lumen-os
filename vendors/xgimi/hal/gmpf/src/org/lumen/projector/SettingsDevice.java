// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;

import org.lumen.projector.audio.StockMelody;
import org.lumen.projector.diag.DiagnosticsRow;
import org.lumen.projector.diag.DiagnosticsText;

import java.util.function.Consumer;

/** What the shared settings ask of a gmpf family (Z9X, RS 20, HB): the stock's power-on music, and the text of the diagnostics. */
public final class SettingsDevice {
    private SettingsDevice() {}

    /** The diagnostics of the {@link HalController}. */
    public static DiagnosticsRow diagnostics(Context app) {
        return new DiagnosticsRow(app, cb -> HalController.get(app).readDiagnostics(text -> cb.accept(text + "\n" + DiagnosticsText.appVersion(app))));
    }

    /** IGmpf 420 reads, 419 writes. */
    public static StockMelody.Vendor melody() {
        return new StockMelody.Vendor() {
            @Override public void music(Consumer<Boolean> cb) {
                Hal.query((g, g2) -> {
                    try {
                        return g.getPowerOnMusic();
                    } catch (Throwable t) {
                        return null;
                    }
                }, cb::accept);
            }

            @Override public void setMusic(boolean on, Consumer<Boolean> cb) {
                Hal.query((g, g2) -> {
                    try {
                        g.setPowerOnMusic(on);
                        return g.getPowerOnMusic();
                    } catch (Throwable t) {
                        return null;
                    }
                }, cb::accept);
            }
        };
    }
}
