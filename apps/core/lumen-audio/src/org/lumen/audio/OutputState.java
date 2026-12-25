// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import java.util.Collections;
import java.util.List;

/**
 * The sound output at one moment, as {@link SoundOutput#state} gives it to every menu: plain data. Kinds are the
 * {@link OutputDevice} names, formats the values of digital_output_format ({@link OutputRules}).
 */
public final class OutputState {
    /** What the user chose. It stays stored while that output is away. */
    public final String chosen;
    /** Where media plays now, null when the framework did not say. */
    public final String routed;
    /** The row a menu marks: the choice while it plays or is on its way, else Auto. Always one of {@link #rows}. */
    public final String shown;
    /** The outputs to offer: Auto, Speaker, the others. One row for each kind. */
    public final List<OutputDevice> rows;
    /** The audio format of the soundbar and the optical jack, null on a projector that does not send it. */
    public final String format;
    /** The format matters now: only then a menu shows it. */
    public final boolean formatShown;

    public OutputState(String chosen, String routed, String shown, List<OutputDevice> rows, String format, boolean formatShown) {
        this.chosen = chosen;
        this.routed = routed;
        this.shown = shown;
        this.rows = Collections.unmodifiableList(rows);
        this.format = format;
        this.formatShown = formatShown;
    }

    /** The row of {@code kind}, null when it is not offered. */
    public OutputDevice row(String kind) {
        for (OutputDevice d : rows) if (d.kind.equals(kind)) return d;
        return null;
    }

    @Override public String toString() {
        return "chosen " + chosen + ", plays on " + routed + ", shown " + shown + ", rows " + rows
                + (format == null ? "" : ", format " + format + (formatShown ? "" : " (hidden)"));
    }
}
