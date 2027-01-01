// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d.mt7920;

import java.io.IOException;

/** The memory of the chip, one word of 32 bits at a time. Addresses are multiples of 4. Any call can take a second, so none belongs on the main thread. */
interface Port extends AutoCloseable {
    /** Throws when the chip does not answer. */
    int read(int address) throws IOException;

    /** Says nothing about whether it was taken: only {@link #read} tells that. */
    void write(int address, int word);

    @Override void close();

    /** Where the chip is found. It gets another number on the bus with each start, so it is looked up anew for each job and never kept. */
    interface Bus {
        /** Null: it is not there. */
        Port open();
    }
}
