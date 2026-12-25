// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import org.lumen.hal.ArgSpec;

/**
 * One call of the list of a HIDL projector: the code of its stock HAL, the stock name, and what its arguments may be. The transport takes nothing
 * else, and only the generated HalCodes makes them (devices/&lt;model&gt;/hal/codes.tsv). So no app can send a call that is not in the table of its model.
 */
final class HidlCode {
    final int code;
    final String method;
    /** In the grammar of {@link ArgSpec}, a word for each argument, or null: the typed method of the client decides alone. */
    private final String values;

    HidlCode(int code, String method, String values) {
        this.code = code;
        this.method = method;
        this.values = values;
    }

    /** Throws, before anything is sent, when an argument is not one that the table allows. */
    void check(HidlRequest q) {
        if (values != null && !ArgSpec.matches(values, q.words())) {
            throw new IllegalArgumentException(method + " " + q + " is outside its allowed arguments " + values);
        }
    }

    @Override public String toString() { return code + " " + method; }
}
