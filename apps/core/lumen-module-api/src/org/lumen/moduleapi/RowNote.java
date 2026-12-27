// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import java.util.Objects;

/**
 * The line that a module says under one of its rows while it runs (level 5, {@link CorePort#note}). Core hears of it only when it is another
 * one, or when it did not take the last. After the end the row has its own text again, and a step that is still at work says nothing any
 * more. Plain Java, any thread.
 */
public final class RowNote {
    private final CorePort core;
    private final String key;
    private String said;
    private boolean taken, ended;

    /** @param row the id of the module's own row */
    public RowNote(CorePort core, String row) {
        this.core = core;
        this.key = CoreProtocol.noteKey(row);
    }

    /** {@code line} stands under the row from now on; null: the row's own text. */
    public synchronized void say(String line) {
        if (ended || taken && Objects.equals(line, said)) return;
        said = line;
        taken = core.setting(key, line);
    }

    public synchronized void end() {
        ended = true;
        core.setting(key, null);
    }
}
