// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

/**
 * Where a static per-slot partition says which stock build it is: partition base name, how to read it, and the key
 * (AVB property, ASCII prefix or ext4 file path). The expected value per stock version is in {@link Revisions}.
 */
public final class SlotMark {
    public final String part, key;
    public final MarkKind kind;

    public SlotMark(String part, MarkKind kind, String key) { this.part = part; this.kind = kind; this.key = key; }

    @Override public String toString() { return part + ":" + kind + ":" + key; }
}
