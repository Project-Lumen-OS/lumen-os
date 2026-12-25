// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.content.pm.PackageInfo;

import org.lumen.projector.panel.SettingsRows;

import java.util.function.Consumer;

/**
 * The Z9X and (through the recipe) Z9X HB part of the shared settings rows: IGmpf 420 / 419 through the app's gmpf
 * client, HalController's diagnostics.
 */
public final class SettingsDevice implements SettingsRows.Device {
    private final Context app;

    public SettingsDevice(Context c) { app = c.getApplicationContext(); }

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


    @Override public boolean diagnostics() { return true; }

    @Override public void readDiagnostics(Consumer<String> cb) {
        HalController.get(app).readDiagnostics(text -> cb.accept(text + "\n"
                + app.getString(R.string.diag_app_version, versionName(app))));
    }

    static String versionName(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName + " (" + pi.getLongVersionCode() + ")";
        } catch (Throwable t) {
            return "?";
        }
    }
}
