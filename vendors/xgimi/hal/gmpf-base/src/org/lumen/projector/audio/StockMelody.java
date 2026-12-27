// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.content.Context;
import android.util.Log;

import org.lumen.audio.BootSound;
import org.lumen.projector.Hal;

/**
 * The stock's switch of the power-on music on the Z9X, the RS 20, the HB and the Play 6. The sound itself is Lumen's own (lumen-audio
 * BootSound, a row of the shared menu): the stock's switch gives its first value and follows every change of the user, so the stock
 * system obeys the same choice. It is never written at a start.
 */
public final class StockMelody {
    private static final String TAG = "LumenSettings";

    private StockMelody() {}

    /** IGmpf 420 reads the switch, 419 writes it. A vendor that does not answer says null. */
    public static void follow(Context app) {
        Hal.query((g, g2) -> g.getPowerOnMusic(), on -> BootSound.adopt(app, on));
        BootSound.stock(on -> Hal.query((g, g2) -> {
            g.setPowerOnMusic(on);
            return g.getPowerOnMusic();
        }, back -> Log.i(TAG, "stock power-on music " + on + " -> " + back)));
    }
}
