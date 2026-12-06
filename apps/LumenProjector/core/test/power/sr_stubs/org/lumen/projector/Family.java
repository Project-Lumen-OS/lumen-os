// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.projector.power.SleepRule;

/** Host stub for test/power SleepRuleTest: the family's stock facts power/SleepRule reads (the real ones: each family adapter's Family). */
public final class Family {
    public static SleepRule.Stock STOCK;

    private Family() {}

    public static SleepRule.Stock sleepRule() {
        return STOCK;
    }
}
