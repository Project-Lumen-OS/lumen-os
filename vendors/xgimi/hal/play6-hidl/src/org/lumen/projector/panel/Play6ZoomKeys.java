// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.geometry.ShiftIo;

/**
 * The zoom screen of the Play 6 and its keys. The stock's are the volume keys for the size while the arrows always move the picture.
 * Android TV keeps the volume keys from every window, so the image has a patch that hands them over until the uptime in
 * {@link #UNTIL}, a lease that is renewed while the screen is up and runs out by itself if the process dies. An image without the
 * patch ({@link #PATCHED}) keeps the two pages of the other projectors.
 *
 * <p>The held gear asks before the reset, as the stock's side menu: it takes the keystone away too.
 */
final class Play6ZoomKeys implements ZoomKind {
    private static final String TAG = "LumenZoom", PATCHED = "ro.lumen.volkeys", UNTIL = "sys.lumen.volkeys_until";
    private static final long LEASE_MS = 60_000, RENEW_MS = 20_000;

    private final boolean volume = SystemProperties.getBoolean(PATCHED, false);
    private final Runnable renew = () -> remote(true);

    @Override public ShiftIo.Kind shift() { return ShiftIo.Kind.DIGITAL; }

    @Override public Gear gear() { return Gear.ASKS; }

    @Override public boolean volumeSizes() { return volume; }

    @Override public int text(ShiftIo.Says says) { return says == ShiftIo.Says.RESET ? R.string.zs_reset_done : 0; }

    @Override public void remote(boolean taken) {
        if (!volume) return;
        Ui.main().removeCallbacks(renew);
        if (taken) Ui.main().postDelayed(renew, RENEW_MS);
        try {
            SystemProperties.set(UNTIL, taken ? Long.toString(SystemClock.uptimeMillis() + LEASE_MS) : "0");
        } catch (RuntimeException e) {
            Log.w(TAG, "volume keys: " + e);
        }
    }
}
