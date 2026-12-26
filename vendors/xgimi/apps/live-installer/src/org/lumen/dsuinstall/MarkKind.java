// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

/** How {@link SlotSet} reads the stock build a static partition belongs to ({@link SlotMark}). */
public enum MarkKind {
    /** a property of the AVB footer (com.android.build.boot.fingerprint of boot, ...): the value as it is */
    AVB_PROP,
    /** an ASCII key inside the raw partition (MBoot's "androidboot.bootloader="): the characters after it */
    TEXT,
    /** a file of the ext4 filesystem in the partition: its sha256 (hex) */
    EXT4_SHA256
}
