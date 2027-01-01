// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.function.LongConsumer;

/** What the engine needs of the projector around it, time and threads too. Some of it takes seconds, so the main thread never asks, and no lock is held meanwhile. */
interface Host {
    /** Something that goes on until it is closed. After that it is not called any more. */
    interface Work extends AutoCloseable {
        @Override void close();
    }

    /** Our place before the vendor's service that is registered now, not taken yet. Null: no living service of the interface that we know, or the one that has the name is ours. */
    Link link() throws Exception;

    /** The name under which init runs the vendor's Bluetooth service, as this projector has it. Null when that cannot be told for certain: then nothing is taken. */
    String service();

    /** The process of {@code service} as init knows it, 0 when it does not say. */
    int process(String service);

    /** init starts {@code service} anew, and it registers itself. */
    void restart(String service);

    boolean bluetoothOn();

    /** Whether the user has Bluetooth on. Our own restart of it does not change that. One that airplane mode has taken away is off. */
    boolean bluetoothWanted();

    /** Android's Bluetooth off and on, without a trace in its settings. False: it was not on again in time, and was told once more to go on. */
    boolean restartBluetooth() throws InterruptedException;

    /** The init name of the service whose place is taken, in memory that lasts until the next start of the projector; "" for none. */
    String mark();

    /** False: it was not kept, and nothing may be taken. */
    boolean mark(String service);

    /** Android is awake. */
    boolean awake();

    /** The projector does not fall asleep under us until this is closed, or for {@code ms}: then it lets go by itself. Returns at once. */
    Work stayUp(long ms);

    /** Each vsync goes to {@code vsync}, in ns of {@link #now}, on a thread of its own with a looper. */
    Work beat(LongConsumer vsync);

    /** {@code step} again and again with {@code ms} in between, on a thread of its own. */
    Work every(String thread, long ms, Runnable step);

    /** The slow thread of the engine. */
    void run(String thread, Runnable life);

    /** CLOCK_MONOTONIC in ns, as {@link System#nanoTime} has it. */
    long now();

    void sleep(long ms) throws InterruptedException;
}
