// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import java.util.function.BinaryOperator;
import java.util.function.Supplier;

import org.lumen.moduleapi.RowNote;

/**
 * The line under the row of a module that people pair with: the pairing code and the projector's address, always both as they are now. The
 * code comes from the pairing alone ({@link #code}), and the address is looked up by whoever writes, so nobody hands over a value that he
 * read some time ago. One write at a time, and each of them with what counts at that moment: when both change at once, the last line has
 * both. Plain Java, any thread.
 */
public final class PairingLine {
    private final Supplier<String> address;
    private final BinaryOperator<String> words;
    private final RowNote row;
    /** Null before the pairing has said it. */
    private String code;

    /**
     * @param address the projector's address now, "" without a network
     * @param words   the line of a code and an address
     */
    public PairingLine(Supplier<String> address, BinaryOperator<String> words, RowNote row) {
        this.address = address;
        this.words = words;
        this.row = row;
    }

    /** The pairing has this code from now on: the only way that the code changes. */
    public synchronized void code(String now) {
        code = now;
        look();
    }

    /** The network may have changed, or Core has missed the last line. */
    public synchronized void look() {
        if (code == null) return;
        String ip = address.get();
        row.say(words.apply(code, ip.isEmpty() ? "-" : ip));
    }

    /** The row has its own text again, and nothing is written after that. */
    public synchronized void end() { row.end(); }
}
