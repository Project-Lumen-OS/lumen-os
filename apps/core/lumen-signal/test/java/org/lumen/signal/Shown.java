// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/** A picture of the signal as a test writes it down, field by field, and the sheet drawn from it. */
final class Shown extends SignalValues {
    HdmiRxInfo rx;
    boolean vrrMoving;
    /** what Auto colour space stands for */
    String auto;

    /** Every item answered, every rate as written. */
    Signal signal() {
        Map<SignalItem, Long> answered = new EnumMap<>(SignalItem.class);
        for (SignalItem i : SignalItem.values()) answered.put(i, 0L);
        return new Signal(1, this, rate, vrrMoving, videoRate, panelRate, rx, answered);
    }

    SignalSheet sheet(Set<SignalItem> items, SignalText.Words w) { return SignalSheet.build(signal(), auto, items, w); }
}
