// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.content.Context;
import android.util.Log;

import org.lumen.audio.BootSound;

import java.util.function.Consumer;

/**
 * The stock's switch of the power-on music on the Z9X, the RS 20, the HB and the Play 6. The sound itself is Lumen's own (lumen-audio
 * BootSound, a row of the shared menu): the stock's switch gives its first value and follows every change of the user, so the stock
 * system obeys the same choice. It is never written at a start.
 */
public final class StockMelody {
    private static final String TAG = "LumenSettings";

    /** The calls of the family (IGmpf 420 / 419) on the thread of its vendor. The answers come on the main thread. */
    public interface Vendor {
        /** null: no answer. */
        void music(Consumer<Boolean> cb);

        /** Writes the switch and reads it back. */
        void setMusic(boolean on, Consumer<Boolean> cb);
    }

    private StockMelody() {}

    public static void follow(Context app, Vendor v) {
        v.music(on -> BootSound.adopt(app, on));
        BootSound.stock(on -> v.setMusic(on, back -> Log.i(TAG, "stock power-on music " + on + " -> " + back)));
    }
}
