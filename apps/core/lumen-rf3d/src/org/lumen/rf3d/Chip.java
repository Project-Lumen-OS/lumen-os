// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

/**
 * What a Bluetooth chip needs before it takes the commands of the broadcast: a program of ours in its memory. It is gone with the next start of the chip, so the engine looks again and again.
 * Each call can take seconds with a chip that does not answer, so it belongs to the slow thread of the engine. None throws.
 */
public interface Chip {
    enum Program {
        /** The stock firmware that our program was made for. {@link Chip#load} may write. */
        STOCK,
        /** Our program is in the chip. */
        THERE,
        /** A program of ours in another version. */
        OLDER,
        OTHER_FIRMWARE,
        /** Not on the bus, or no answer. */
        NO_CHIP,
        /** It was written, and does not read back. Nothing of it runs. */
        NOT_TAKEN
    }

    /** Only reads. */
    Program look();

    /** As {@link #look}, and writes the program if it is {@link Program#STOCK}. {@link Program#THERE}: the program is in the chip, and wakes with the next command that the chip gets. */
    Program load();

    /** The chip is at work on the broadcast now. False also when it does not say. */
    boolean sends();

    /** What it has sent, for the log. */
    String words();
}
