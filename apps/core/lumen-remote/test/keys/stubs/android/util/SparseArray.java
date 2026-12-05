// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.util;

import java.util.HashMap;

public class SparseArray<E> {
    private final HashMap<Integer, E> m = new HashMap<>();

    public void put(int k, E v) { m.put(k, v); }

    public E get(int k) { return m.get(k); }

    public void remove(int k) { m.remove(k); }
}
