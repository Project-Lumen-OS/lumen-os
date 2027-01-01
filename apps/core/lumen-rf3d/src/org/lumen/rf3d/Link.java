// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

/**
 * Stands in the place of the vendor's Bluetooth service and gives everything on to it. Android's Bluetooth is started anew once, finds this
 * one, and notices nothing: remote, headphones and keyboards go on. Commands and events go through {@link Pipe}, sound and data straight
 * through. {@link AidlLink} is the one for vendors of Android 14.
 */
abstract class Link {
    static final String TAG = "LumenRf3d";

    final Pipe pipe;
    private volatile Runnable changed = () -> {};

    /** {@code out}: the thread on which the chip gets its commands. */
    Link(Pipe.Out out) { pipe = new Pipe(out, this::toChip, this::toAndroid); }

    /** {@code changed}: Android's Bluetooth has come or gone, or the vendor's service has died. Nobody may wait there. */
    final void hears(Runnable changed) { this.changed = changed; }

    final void changed() { changed.run(); }

    /** This app takes the place. */
    abstract void stand() throws Exception;

    /** The name is ours now. */
    abstract boolean holds();

    /** The vendor's own service has its place again. False: it is not alive any more, so init has to start it anew. */
    abstract boolean give() throws Exception;

    /** The vendor's service still lives. */
    abstract boolean alive();

    /** Android's Bluetooth has come to us. */
    abstract boolean open();

    /** The process that the vendor's service calls back from, 0 until it has. */
    abstract int caller();

    /** Nobody asks us any more: the thread ends. */
    abstract void end();

    abstract void toChip(byte[] command);

    abstract void toAndroid(byte[] event);
}
