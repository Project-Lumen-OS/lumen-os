// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.shark;

/**
 * JMGO's vendor HAL (shark) as Lumen calls it: only the rows of {@link SharkCall}, each on its own wire. The Android
 * transport is {@code SharkHidl}; tests use a recording fake. A call that does not reach the HAL or gets no answer
 * throws {@link SharkException}.
 */
public interface Shark {
    /** putInt of a {@link SharkWire#PUT_INT} row; the HAL's answer (stock: success when {@code >= 0}). */
    int put(SharkCall call, int value) throws SharkException;

    /** getInt of a {@link SharkWire#GET_INT} row. */
    int get(SharkCall call) throws SharkException;

    /** putString of a {@link SharkWire#PUT_STRING} row; the HAL's answer (stock: success when {@code >= 0}). */
    int putText(SharkCall call, String value) throws SharkException;

    /** getString of a {@link SharkWire#GET_STRING} row. */
    String getText(SharkCall call) throws SharkException;

    /** putIntArray of a {@link SharkWire#PUT_INT_ARRAY} row; the HAL's answer (stock: success when {@code >= 0}). */
    int putArray(SharkCall call, int... values) throws SharkException;

    /** getIntArray of a {@link SharkWire#GET_INT_ARRAY} row: what {@code key} says for {@code what}, both empty for most. */
    int[] getArray(SharkCall call, String key, int... what) throws SharkException;

    /** readSysfs of a {@link SharkWire#READ_SYSFS} row, "" when the node is not there. */
    String readNode(SharkCall call) throws SharkException;

    /** The wire check every transport makes before it sends: a row goes only on its own wire. */
    static void require(SharkCall call, SharkWire wire) {
        if (call.wire != wire) {
            throw new IllegalArgumentException(call + " is a " + call.wire.method + " call, not " + wire.method);
        }
    }
}
