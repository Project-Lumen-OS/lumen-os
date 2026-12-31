// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.EnumSet;
import java.util.Set;

/** A picture of the signal as a test writes it down, field by field, and the sheet drawn from it. */
final class Shown extends SignalValues {
    HdmiRxInfo rx;
    boolean vrrMoving;
    /** what Auto colour space stands for */
    String auto;

    /** Every item answered, every rate as written. */
    Signal signal() {
        return new Signal(1, this, rate, vrrMoving, FilmSize.of(videoWidth, videoHeight), videoRate, panelRate, rx, EnumSet.allOf(SignalItem.class));
    }

    SignalSheet sheet(Set<SignalItem> items, SignalText.Words w) { return new SignalSheet(signal(), auto, items, w); }
}
