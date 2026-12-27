// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal.gmpf;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * One projector's codes of the shared calls: each operation maps to the transaction key of that HAL (a generated HalCodes constant, or an allow-list
 * Call), or is absent: the call is not on that projector and sends nothing. Nobody writes this table: the operation and the call have the name of the
 * same method of the stock.
 */
public final class GmpfCodes<K> {
    private final EnumMap<GmpfOp, K> keys = new EnumMap<>(GmpfOp.class);

    private GmpfCodes() {}

    /** {@code calls}: the generated list of the projector, {@code method}: the stock name of one. {@code not}: what the list has for calls of its own alone. */
    public static <K> GmpfCodes<K> of(Collection<K> calls, Function<K, String> method, GmpfOp... not) {
        Map<String, K> named = calls.stream().collect(Collectors.toMap(method, k -> k));
        List<GmpfOp> without = Arrays.asList(not);
        GmpfCodes<K> codes = new GmpfCodes<>();
        for (GmpfOp op : GmpfOp.values()) {
            K key = named.get(op.method());
            if (key != null && !without.contains(op)) codes.keys.put(op, key);
        }
        return codes;
    }

    /** The key of op, null when this projector has no such call. */
    public K key(GmpfOp op) { return keys.get(op); }

    public boolean has(GmpfOp op) { return keys.containsKey(op); }
}
