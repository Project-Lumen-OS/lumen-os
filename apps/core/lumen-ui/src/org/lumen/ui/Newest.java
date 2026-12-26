// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import java.util.function.Consumer;

/**
 * Only the newest answer counts: for a screen or a state that asks somebody whose answer comes later (the vendor, a file, a search) and may
 * have asked again or gone away by then.
 *
 * <pre>
 * private final Newest ports = new Newest();
 *
 * void shown() { read(ports.only(this::show)); }
 * void hidden() { ports.drop(); }
 * </pre>
 *
 * Questions and answers belong to one thread, the main thread as a rule: whoever reads on another one brings the answer back first. It is no
 * cancel, the work of an old question goes on and its answer is not heard.
 */
public final class Newest {
    private int question;

    /** A new question: {@code answer} hears its answer, and those to the questions before are not heard any more. */
    public <T> Consumer<T> only(Consumer<T> answer) {
        final int mine = ++question;
        return v -> { if (mine == question) answer.accept(v); };
    }

    /** No answer to a question of before is heard any more. */
    public void drop() { question++; }
}
