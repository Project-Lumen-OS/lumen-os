// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.lumen.areas.Bin;
import org.lumen.areas.Blk;

/**
 * The two blocks of misc the installer deals with.
 *
 * <p>bootloader_control (BCAB) at misc+0x800: the A/B slot block of AOSP libboot_control, read by MBOOT's android_ab
 * code (hardware/interfaces/boot/1.1/default/boot_control/include/private/boot_control_definition.h). 32 bytes,
 * CRC32 over the first 28. The installer only READS it: the slot switch goes through the vendor boot HAL, and the
 * read-back is compared with {@link #afterSetActive}, what libboot_control's SetActiveBootSlot leaves.
 *
 * <p>bootloader_message (BCB) at misc+0: the recovery command block (bootable/recovery/bootloader_message). The
 * installer writes exactly these 2048 bytes: command "boot-recovery" and the recovery arguments at 64, the request
 * Android's factory reset leaves for the recovery. The BCAB at 0x800 is outside it.
 *
 * <p>misc_virtual_ab_message at misc+32 KiB (SYSTEM_SPACE_OFFSET_IN_MISC, bootloader_message.h): where libboot_control
 * keeps the boot HAL's Virtual A/B merge status ({@link Vab}). Read only.
 */
public final class Misc {
    private Misc() {}

    public static final int BCAB_OFFSET = 2048, BCAB_SIZE = 32, BCB_SIZE = 2048;
    public static final long BCAB_MAGIC = 0x42414342L;
    /**
     * The boot HAL's MergeStatus (android.hardware.boot): what fastbootd's snapshot-update-status reports and what
     * libsnapshot sets when an update is applied (snapshotted) or merging, back to none after it.
     */
    public static final int MERGE_NONE = 0, MERGE_UNKNOWN = 1, MERGE_SNAPSHOTTED = 2, MERGE_MERGING = 3, MERGE_CANCELLED = 4;
    static final String[] MERGE_NAMES = {"none", "unknown", "snapshotted", "merging", "cancelled"};
    /** where the recovery's own arguments stand behind the command, and how many bytes there are */
    private static final int ARGS_OFFSET = 64, ARGS_SIZE = 768;

    /**
     * What the recovery would do at the next start: "an update" or "an order for the recovery", null for nothing. The boot loader of the Play 6 goes there for the word
     * update_package in the arguments too, whatever stands in the command, and it leaves other bytes in the place of a command that it has read (devices/g0058/README.md, "A restart").
     */
    static String order(byte[] bcb) {
        String command = Bin.cstr(bcb, 0, 32), args = new String(bcb, ARGS_OFFSET, ARGS_SIZE, StandardCharsets.ISO_8859_1);
        if (args.contains("update_package")) return "an update";
        return command.startsWith("boot-recovery") ? "an order for the recovery" : null;
    }

    /** misc_virtual_ab_message: 64 bytes at misc+32 KiB, version 2, magic 0x56740AB0 (bootloader_message.h) */
    public static final int VAB_OFFSET = 32 * 1024, VAB_SIZE = 64, VAB_VERSION = 2;
    public static final long VAB_MAGIC = 0x56740AB0L;

    /** a merge status by name, as fastbootd words it */
    public static String mergeName(int m) { return (m >= 0 && m < MERGE_NAMES.length ? MERGE_NAMES[m] : "unknown") + " (" + m + ")"; }

    /** an update applied or merging by the boot HAL's word: SNAPSHOTTED or MERGING */
    public static boolean mergeInUse(int m) { return m == MERGE_SNAPSHOTTED || m == MERGE_MERGING; }

    public static final class Slot {
        public int priority, tries, successful, verityCorrupted;

        Slot copy() {
            Slot s = new Slot();
            s.priority = priority; s.tries = tries; s.successful = successful; s.verityCorrupted = verityCorrupted;
            return s;
        }

        @Override public boolean equals(Object o) {
            if (!(o instanceof Slot)) return false;
            Slot s = (Slot) o;
            return priority == s.priority && tries == s.tries && successful == s.successful && verityCorrupted == s.verityCorrupted;
        }

        @Override public int hashCode() { return priority * 1000 + tries * 100 + successful * 10 + verityCorrupted; }

        @Override public String toString() {
            return "priority " + priority + ", tries " + tries + ", successful " + successful + (verityCorrupted != 0 ? ", verity_corrupted" : "");
        }
    }

    /**
     * The boot HAL's Virtual A/B message. XGIMI's boot HAL is AOSP libboot_control (android14-release
     * hardware/interfaces/boot/1.1/default/boot_control/libboot_control.cpp): its Init writes a fresh message (version
     * 2, magic, status none) whenever version or magic differ, SetSnapshotMergeStatus stores merge_status and the
     * running slot as source_slot, and GetSnapshotMergeStatus reports SNAPSHOTTED written from the running slot as
     * NONE (the slot reverted, the snapshot is dropped at boot). The bootloader_control bitfield at 0x800 has a
     * merge_status too, which libboot_control never writes. HB G0130 and X50 G0111 stock: {@code 02 b0 0a 74 56 00 00}.
     */
    public static final class Vab {
        public int version, mergeStatus, sourceSlot;
        public long magic;

        /** what the HAL reports on slot current (libboot_control GetMiscVirtualAbMergeStatus) */
        public int status(int current) { return mergeStatus == MERGE_SNAPSHOTTED && sourceSlot == current ? MERGE_NONE : mergeStatus; }

        public String describe(int current) {
            String src = "source slot " + (sourceSlot < 2 ? String.valueOf((char) ('a' + sourceSlot)) : String.valueOf(sourceSlot));
            if (status(current) != mergeStatus) return mergeName(MERGE_NONE) + ", " + mergeName(mergeStatus) + " from the running " + src;
            return mergeName(mergeStatus) + ", " + src;
        }
    }

    /**
     * The Virtual A/B message at misc+32 KiB. IllegalArgumentException when it is not the HAL's (version, magic) or
     * its merge status is none of MergeStatus: whether an update is in use cannot be told then.
     */
    public static Vab decodeVab(byte[] raw) {
        if (raw.length < VAB_SIZE) throw new IllegalArgumentException("short Virtual A/B message: " + raw.length + " bytes");
        byte[] r = Bin.slice(raw, 0, VAB_SIZE);
        Vab v = new Vab();
        v.version = r[0] & 0xff;
        v.magic = Bin.u32le(r, 1);
        v.mergeStatus = r[5] & 0xff;
        v.sourceSlot = r[6] & 0xff;
        if (v.version != VAB_VERSION || v.magic != VAB_MAGIC)
            throw new IllegalArgumentException(String.format("no Virtual A/B message of the boot HAL at misc+%d (version %d, magic 0x%08x; the HAL writes %d, 0x%08x)",
                    VAB_OFFSET, v.version, v.magic, VAB_VERSION, VAB_MAGIC));
        if (v.mergeStatus >= MERGE_NAMES.length) throw new IllegalArgumentException("Virtual A/B merge status " + v.mergeStatus + " is no MergeStatus");
        return v;
    }

    public static final class Bcab {
        public String suffix;
        public int version, nbSlot, recoveryTries;
        public Slot[] slots;
        public byte[] raw;

        public String describe() {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < slots.length; i++) {
                if (i > 0) b.append("; ");
                b.append((char) ('a' + i)).append(": ").append(slots[i]);
            }
            return b.toString();
        }
    }

    public static Bcab decode(byte[] raw) {
        if (raw.length < BCAB_SIZE) throw new IllegalArgumentException("short bootloader_control: " + raw.length + " bytes");
        byte[] r = Bin.slice(raw, 0, BCAB_SIZE);
        if (Bin.u32le(r, 4) != BCAB_MAGIC) throw new IllegalArgumentException(String.format("bad BCAB magic 0x%08x", Bin.u32le(r, 4)));
        long stored = Bin.u32le(r, 28), calc = Bin.crc32(r, 0, 28);
        if (stored != calc) throw new IllegalArgumentException(String.format("bad BCAB crc: stored 0x%08x, computed 0x%08x", stored, calc));
        Bcab b = new Bcab();
        b.raw = r;
        b.suffix = Bin.cstr(r, 0, 4);
        b.version = r[8] & 0xff;
        int bits = (r[9] & 0xff) | (r[10] & 0xff) << 8;
        b.nbSlot = bits & 7; b.recoveryTries = (bits >> 3) & 7;
        if (b.nbSlot < 1 || b.nbSlot > 4) throw new IllegalArgumentException("BCAB nb_slot " + b.nbSlot);
        b.slots = new Slot[b.nbSlot];
        for (int i = 0; i < b.nbSlot; i++) {
            int b0 = r[12 + 2 * i] & 0xff, b1 = r[13 + 2 * i] & 0xff;
            Slot s = new Slot();
            s.priority = b0 & 15; s.tries = (b0 >> 4) & 7; s.successful = (b0 >> 7) & 1; s.verityCorrupted = b1 & 1;
            b.slots[i] = s;
        }
        return b;
    }

    /** the A/B block as it is now */
    static Bcab bootRecord(Device d) throws IOException {
        try (Blk misc = d.open(d.byName("misc"), false)) {
            return decode(misc.read(BCAB_OFFSET, BCAB_SIZE));
        } catch (IllegalArgumentException e) {
            throw new IOException("A/B block: " + e.getMessage());
        }
    }

    public static byte[] encode(Bcab st) {
        byte[] out = st.raw.clone();
        for (int i = 0; i < st.slots.length; i++) {
            Slot s = st.slots[i];
            if (s.priority < 0 || s.priority > 15 || s.tries < 0 || s.tries > 7) throw new IllegalArgumentException("slot " + i + " out of range");
            out[12 + 2 * i] = (byte) ((s.priority & 15) | (s.tries & 7) << 4 | (s.successful & 1) << 7);
            out[13 + 2 * i] = (byte) ((out[13 + 2 * i] & 0xfe) | (s.verityCorrupted & 1));
        }
        Bin.put32le(out, 28, Bin.crc32(out, 0, 28));
        return out;
    }

    /**
     * What AOSP BootControl::SetActiveBootSlot (libboot_control.cpp) leaves: the target gets priority 15 and 6 tries,
     * every other slot at 15 drops to 14, successful bits stay, verity_corrupted of the target is cleared when it is
     * not the current slot. A prediction for the read-back; the installer never writes this block itself.
     */
    public static Bcab afterSetActive(Bcab st, int slot, int current) {
        if (slot < 0 || slot >= st.nbSlot) throw new IllegalArgumentException("invalid slot " + slot);
        Bcab n = new Bcab();
        n.suffix = st.suffix; n.version = st.version; n.nbSlot = st.nbSlot; n.recoveryTries = st.recoveryTries;
        n.raw = st.raw;
        n.slots = new Slot[st.slots.length];
        for (int i = 0; i < st.slots.length; i++) n.slots[i] = st.slots[i].copy();
        for (int i = 0; i < n.slots.length; i++) if (i != slot && n.slots[i].priority >= 15) n.slots[i].priority = 14;
        n.slots[slot].priority = 15;
        n.slots[slot].tries = 6;
        if (slot != current) n.slots[slot].verityCorrupted = 0;
        n.raw = encode(n);
        return n;
    }

    /**
     * The read-back after the HAL call is accepted when the target will be tried first and can fall back:
     * target priority above every other slot, tries > 0, not marked successful (a fresh slot), and the running
     * (stock) slot keeps its successful bit and stays bootable (priority > 0), so MBOOT returns to it when the
     * target fails its tries. A vendor HAL that differs from AOSP in the exact numbers still passes; one that left
     * the block unchanged, or made the stock slot unbootable, does not.
     */
    public static String checkSwitched(Bcab before, Bcab after, int target, int current) {
        if (after.nbSlot != before.nbSlot) return "slot count changed";
        Slot t = after.slots[target], c = after.slots[current], c0 = before.slots[current];
        for (int i = 0; i < after.slots.length; i++)
            if (i != target && after.slots[i].priority >= t.priority) return "slot " + (char) ('a' + target) + " is not the highest priority";
        if (t.tries <= 0) return "slot " + (char) ('a' + target) + " has no tries left";
        if (t.successful != 0) return "slot " + (char) ('a' + target) + " is marked successful before its first boot";
        // MBOOT (U-Boot android_ab) never picks a slot with verity_corrupted set or with tries_remaining 0
        if (t.verityCorrupted != 0) return "slot " + (char) ('a' + target) + " is marked verity-corrupted: MBOOT would not try it";
        if (c.priority <= 0) return "the stock slot " + (char) ('a' + current) + " became unbootable";
        if (c.tries <= 0 || c.verityCorrupted != 0) return "the stock slot " + (char) ('a' + current) + " is no fallback for MBOOT (" + c + ")";
        if (c.successful != c0.successful) return "the stock slot's successful bit changed";
        if (c.tries != c0.tries) return "the stock slot's tries changed";
        return null;
    }

    /** The 2048-byte BCB: command "boot-recovery", recovery arguments at 64, zeros elsewhere. */
    public static byte[] bcbWipe(String reason) {
        byte[] b = new byte[BCB_SIZE];
        byte[] cmd = "boot-recovery".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(cmd, 0, b, 0, cmd.length);
        byte[] args = ("recovery\n--wipe_data\n--reason=" + reason + "\n").getBytes(StandardCharsets.US_ASCII);
        if (args.length > 768) throw new IllegalArgumentException("recovery args too long");
        System.arraycopy(args, 0, b, 64, args.length);
        return b;
    }

    /** "boot-recovery" + "--wipe_data" in a BCB read back from misc. */
    public static boolean isWipeRequest(byte[] bcb) {
        return "boot-recovery".equals(Bin.cstr(bcb, 0, 32)) && Bin.cstr(bcb, 64, 768).startsWith("recovery\n--wipe_data\n");
    }
}
