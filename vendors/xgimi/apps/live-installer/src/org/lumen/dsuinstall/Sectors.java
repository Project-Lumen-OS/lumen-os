// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

/** A piece of super: {@code count} sectors of 512 bytes from sector {@code start} on. */
public record Sectors(long start, long count) {
    /** the first sector behind it */
    public long end() { return start + count; }

    public long offsetBytes() { return start * Lp.SECTOR; }

    public long bytes() { return count * Lp.SECTOR; }

    public boolean overlaps(Sectors o) { return start < o.end() && o.start < end(); }
}
