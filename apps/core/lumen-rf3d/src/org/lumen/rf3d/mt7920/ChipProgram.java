// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d.mt7920;

import java.util.ArrayList;
import java.util.List;

/**
 * Our program for the chip, as words for its memory (assets/lumen_rf3d). How they are made and what the groups mean is in tools/mt7920/README.md. Plain Java.
 *
 * @param proof  F: what this firmware has at the places that the program calls and reads. It is never written
 * @param stock  O: what the firmware that it was made for has at the places that we change
 * @param words  W: the program
 * @param starts S: what switches it on, in this order
 * @param once   H: the hook of the firmware points here until the next command
 * @param stays  H: and here from then on
 */
record ChipProgram(List<Word> proof, List<Word> stock, List<Word> words, List<Word> starts, int once, int stays) {
    record Word(int address, int value) {
        Word {
            if ((address & 3) != 0) throw new IllegalArgumentException(Integer.toHexString(address) + " is no word");
        }
    }

    ChipProgram {
        if (proof.isEmpty() || stock.isEmpty() || words.isEmpty() || starts.size() <= stock.size() || once == stays) throw new IllegalArgumentException("not a whole program");
        for (Word w : stock) if (starts.stream().noneMatch(s -> s.address == w.address)) throw new IllegalArgumentException(Integer.toHexString(w.address) + " is not ours to change");
        for (Word f : proof) if (starts.stream().anyMatch(s -> s.address == f.address)) throw new IllegalArgumentException(Integer.toHexString(f.address) + " proves nothing, for we change it");
    }

    static ChipProgram of(List<String> lines) {
        List<Word> f = new ArrayList<>(), o = new ArrayList<>(), w = new ArrayList<>(), s = new ArrayList<>(), h = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] c = line.trim().split("\\s+");
            if (c.length != 3) throw new IllegalArgumentException(line);
            (switch (c[0]) {
                case "F" -> f;
                case "O" -> o;
                case "W" -> w;
                case "S" -> s;
                case "H" -> h;
                default -> throw new IllegalArgumentException(line);
            }).add(new Word(Integer.decode(c[1]), (int) (long) Long.decode(c[2])));
        }
        if (h.size() != 1) throw new IllegalArgumentException("one hook, and not " + h.size());
        return new ChipProgram(List.copyOf(f), List.copyOf(o), List.copyOf(w), List.copyOf(s), h.get(0).address, h.get(0).value);
    }

    /** What we put at a place of the firmware. */
    int start(int address) { return starts.stream().filter(s -> s.address == address).findFirst().orElseThrow().value; }
}
