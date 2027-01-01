// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Stands in the place of the vendor's Bluetooth service and gives everything on to it. Android's Bluetooth is started anew once, finds this
 * one, and notices nothing: remote, headphones and keyboards go on. Commands and events go through {@link Pipe}, sound and data straight
 * through. {@link AidlLink} is the one for vendors of Android 14.
 */
abstract class Link {
    static final String TAG = "LumenRf3d";

    private final ExecutorService out = Executors.newSingleThreadExecutor(r -> new Thread(r, "rf3d-out"));
    final Pipe pipe = new Pipe(c -> out.execute(() -> toChip(c)), this::toAndroid);

    /** This app takes the place. */
    abstract void stand() throws Exception;

    /** The vendor's own service has its place again. */
    abstract void give();

    /** Android's Bluetooth has come to us. */
    abstract boolean open();

    abstract void toChip(byte[] command);

    abstract void toAndroid(byte[] event);
}
