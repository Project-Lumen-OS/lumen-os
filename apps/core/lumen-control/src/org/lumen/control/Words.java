// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The words of a choice as a menu profile has them, in their order, and the number that the vendor has for each. */
public final class Words {
    private final Map<String, Integer> numbers = new LinkedHashMap<>();

    private Words() {}

    /** Word, number, word, number. */
    public static Words of(Object... pairs) {
        Words w = new Words();
        for (int i = 0; i < pairs.length; i += 2) w.numbers.put((String) pairs[i], (Integer) pairs[i + 1]);
        return w;
    }

    /** Words that the vendor counts from 0. */
    public static Words counted(String... words) {
        Words w = new Words();
        for (String word : words) w.numbers.put(word, w.numbers.size());
        return w;
    }

    /** The number of {@code word}, null for one that is not in the list. */
    public Integer number(String word) { return numbers.get(word); }

    /** The word of {@code number}, null for a number without one and for none. */
    public String word(Integer number) {
        for (Map.Entry<String, Integer> e : numbers.entrySet()) if (e.getValue().equals(number)) return e.getKey();
        return null;
    }

    public List<String> all() { return List.copyOf(numbers.keySet()); }
}
