// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;

/** What the installer reads and writes in misc: the A/B block of the boot loader, the wipe request, the message of the boot HAL. */
@ExtendWith(FreshFolder.class)
final class MiscTest {
    /** HB stock bytes decode and re-encode byte for byte */
    @Test
    void theStockBlockReadsAndWritesBackByteForByte() throws Exception {
        Misc.Bcab b = Misc.decode(Scenario.HB_BCAB);
        assertWithMessage("suffix").that(b.suffix).isEqualTo("a");
        assertWithMessage("slot a").that(b.slots[0].toString()).isEqualTo("priority 15, tries 2, successful 1");
        assertWithMessage("slot b").that(b.slots[1].toString()).isEqualTo("priority 14, tries 3, successful 0");
        assertWithMessage("re-encode differs").that(Arrays.equals(Misc.encode(b), Scenario.HB_BCAB)).isTrue();
    }

    /** setActive(b) on the HB block = libboot_control (a drops to 14, b 15/6, successful bits kept) */
    @Test
    void theSwitchIsThatOfTheBootControl() throws Exception {
        Misc.Bcab n = Misc.afterSetActive(Misc.decode(Scenario.HB_BCAB), 1, 0);
        assertWithMessage("after").that(n.describe()).isEqualTo("a: priority 14, tries 2, successful 1; b: priority 15, tries 6, successful 0");
        assertWithMessage("accepted").that(Misc.checkSwitched(Misc.decode(Scenario.HB_BCAB), n, 1, 0)).isNull();
        assertWithMessage("unchanged block must not pass").that(Misc.checkSwitched(Misc.decode(Scenario.HB_BCAB), Misc.decode(Scenario.HB_BCAB), 1, 0)).isNotNull();
    }

    private interface Edit { void on(Misc.Bcab block); }

    /** what the installer says about the switch when the boot HAL has left this, on the block after a right switch */
    private static String verdict(Edit left) { return verdict(left, 1, 0); }

    private static String verdict(Edit left, int target, int stock) {
        Misc.Bcab before = Misc.decode(Scenario.HB_BCAB);
        if (stock == 1) { before.slots[1].successful = 1; before.slots[0].successful = 0; before.raw = Misc.encode(before); }
        Misc.Bcab after = Misc.afterSetActive(before, target, stock);
        left.on(after);
        return Misc.checkSwitched(before, after, target, stock);
    }

    /** the new slot comes first and can be tried, and the stock is still there to fall back to: each half of it, for either slot */
    @Test
    void aSwitchThatTheBootLoaderWouldNotStartIsNoSwitch() {
        assertThat(verdict(b -> { })).isNull();
        assertThat(verdict(b -> { }, 0, 1)).isNull();
        assertThat(verdict(b -> { b.slots[0].priority = 1; b.slots[1].priority = 2; b.slots[1].tries = 1; })).isNull();   // another HAL, other numbers
        assertThat(verdict(b -> b.nbSlot = 3)).isEqualTo("slot count changed");
        assertThat(verdict(b -> b.slots[0].priority = 15)).isEqualTo("slot b is not the highest priority");
        assertThat(verdict(b -> b.slots[1].priority = 15, 0, 1)).isEqualTo("slot a is not the highest priority");
        assertThat(verdict(b -> b.slots[1].tries = 0)).isEqualTo("slot b has no tries left");
        assertThat(verdict(b -> b.slots[0].tries = 0, 0, 1)).isEqualTo("slot a has no tries left");
        assertThat(verdict(b -> b.slots[1].successful = 1)).isEqualTo("slot b is marked successful before its first boot");
        assertThat(verdict(b -> b.slots[1].verityCorrupted = 1)).isEqualTo("slot b is marked verity-corrupted: MBOOT would not try it");
        assertThat(verdict(b -> b.slots[0].priority = 0)).isEqualTo("the stock slot a became unbootable");
        assertThat(verdict(b -> b.slots[1].priority = 0, 0, 1)).isEqualTo("the stock slot b became unbootable");
        assertThat(verdict(b -> b.slots[0].tries = 0)).startsWith("the stock slot a is no fallback for MBOOT");
        assertThat(verdict(b -> b.slots[0].verityCorrupted = 1)).startsWith("the stock slot a is no fallback for MBOOT");
        assertThat(verdict(b -> b.slots[1].tries = 0, 0, 1)).startsWith("the stock slot b is no fallback for MBOOT");
        assertThat(verdict(b -> b.slots[0].successful = 0)).isEqualTo("the stock slot's successful bit changed");
        assertThat(verdict(b -> b.slots[0].tries = 1)).isEqualTo("the stock slot's tries changed");
        // the call that did nothing
        Misc.Bcab same = Misc.decode(Scenario.HB_BCAB);
        assertThat(Misc.checkSwitched(same, same, 1, 0)).isEqualTo("slot b is not the highest priority");
    }

    /** the mark of a damaged slot goes with the switch to it, unless it is the one that runs */
    @Test
    void theSwitchClearsTheMarkOfADamagedSlot() {
        Misc.Bcab b = Misc.decode(Scenario.HB_BCAB);
        b.slots[0].verityCorrupted = b.slots[1].verityCorrupted = 1;
        assertThat(Misc.afterSetActive(b, 1, 0).describe()).isEqualTo("a: priority 14, tries 2, successful 1, verity_corrupted; b: priority 15, tries 6, successful 0");
        assertThat(Misc.afterSetActive(b, 1, 1).slots[1].verityCorrupted).isEqualTo(1);
        for (int slot : new int[] {-1, 2}) assertThrows(IllegalArgumentException.class, () -> Misc.afterSetActive(b, slot, 0));
        assertThat(Misc.decode(Misc.afterSetActive(b, 1, 0).raw).describe()).isEqualTo(Misc.afterSetActive(b, 1, 0).describe());
    }

    /** the X50 of a full dump of 2026-11-08 */
    @Test
    void theBlockOfTheX50IsTheSame() { assertThat(Scenario.X50_BCAB).isEqualTo(Scenario.HB_BCAB); }

    private static byte[] sealed(byte[] b) {
        Bin.put32le(b, 28, Bin.crc32(b, 0, 28));
        return b;
    }

    /** the bits that belong to others are neither read as something of ours nor lost */
    @Test
    void theBitsOfOthersStay() {
        byte[] raw = Scenario.HB_BCAB.clone();
        raw[8] = (byte) 0xfe;
        raw[9] = (byte) (0xc0 | 5 << 3 | 2);
        raw[10] = (byte) 0xff;
        raw[13] = (byte) 0xfe;
        raw[15] = (byte) 0xff;
        Misc.Bcab b = Misc.decode(sealed(raw));
        assertThat(new int[] {b.version, b.nbSlot, b.recoveryTries}).isEqualTo(new int[] {0xfe, 2, 5});
        assertThat(b.describe()).isEqualTo("a: priority 15, tries 2, successful 1; b: priority 14, tries 3, successful 0, verity_corrupted");
        assertThat(Misc.encode(b)).isEqualTo(raw);
        b.slots[0].verityCorrupted = 1;
        b.slots[1].verityCorrupted = 0;
        assertThat(new int[] {Misc.encode(b)[13] & 0xff, Misc.encode(b)[15] & 0xff}).isEqualTo(new int[] {0xff, 0xfe});
    }

    @Test
    void whatIsNoBlock() {
        for (int slots : new int[] {1, 4}) {
            byte[] raw = Scenario.HB_BCAB.clone();
            raw[9] = (byte) slots;
            assertThat(Misc.decode(sealed(raw)).slots).hasLength(slots);
        }
        for (int slots : new int[] {0, 5}) {
            byte[] raw = Scenario.HB_BCAB.clone();
            raw[9] = (byte) slots;
            assertThat(assertThrows(IllegalArgumentException.class, () -> Misc.decode(sealed(raw)))).hasMessageThat().isEqualTo("BCAB nb_slot " + slots);
        }
        assertThat(assertThrows(IllegalArgumentException.class, () -> Misc.decode(Arrays.copyOf(Scenario.HB_BCAB, 31)))).hasMessageThat().contains("31 bytes");
        byte[] magic = Scenario.HB_BCAB.clone(), sum = Scenario.HB_BCAB.clone();
        magic[4] ^= 1;
        sum[12] ^= 1;
        assertThat(assertThrows(IllegalArgumentException.class, () -> Misc.decode(sealed(magic)))).hasMessageThat().contains("bad BCAB magic");
        assertThat(assertThrows(IllegalArgumentException.class, () -> Misc.decode(sum))).hasMessageThat().contains("bad BCAB crc");
    }

    @Test
    void aSlotHasFourBitsAndThree() {
        for (int[] ok : new int[][] {{0, 0}, {15, 7}}) {
            Misc.Bcab b = Misc.decode(Scenario.HB_BCAB);
            b.slots[1].priority = ok[0]; b.slots[1].tries = ok[1];
            assertThat(Misc.decode(Misc.encode(b)).slots[1]).isEqualTo(b.slots[1]);
        }
        for (int[] odd : new int[][] {{-1, 0}, {16, 0}, {0, -1}, {0, 8}}) {
            Misc.Bcab b = Misc.decode(Scenario.HB_BCAB);
            b.slots[1].priority = odd[0]; b.slots[1].tries = odd[1];
            assertThat(assertThrows(IllegalArgumentException.class, () -> Misc.encode(b))).hasMessageThat().isEqualTo("slot 1 out of range");
        }
    }

    /** the install compares the stock slot before and after with this */
    @Test
    void twoSlotsAreEqualInAllFour() {
        Misc.Slot s = Misc.decode(Scenario.HB_BCAB).slots[0];
        assertThat(s.copy()).isEqualTo(s);
        assertThat(s.copy().hashCode()).isEqualTo(s.hashCode());
        assertThat(s.equals("priority 15, tries 2, successful 1")).isFalse();
        for (int i = 0; i < 4; i++) {
            Misc.Slot o = s.copy();
            if (i == 0) o.priority--; else if (i == 1) o.tries--; else if (i == 2) o.successful = 0; else o.verityCorrupted = 1;
            assertThat(o).isNotEqualTo(s);
        }
    }

    /** The bytes that the factory reset of Android writes for the recovery. With this reason a released installer had the same ones. */
    @Test
    void theWipeRequestIsThatOfAFactoryReset() throws Exception {
        assertWithMessage("sha256").that(Bin.hex(Bin.sha256(Misc.bcbWipe("lumen-install")))).isEqualTo("aa5a031e5dcedc6346b920fd73cc9ccf623ec0a795f31c246f77fd6c26ef16fc");
        byte[] b = Misc.bcbWipe("lumen-dsu-install");
        assertWithMessage("size").that(b.length).isEqualTo(2048);
        assertWithMessage("not a wipe request").that(Misc.isWipeRequest(b)).isTrue();
        assertWithMessage("zeros are a wipe request").that(Misc.isWipeRequest(new byte[2048])).isFalse();
        assertThat(Misc.isWipeRequest(Misc.bcbWipe("r".repeat(737)))).isTrue();
        assertThrows(IllegalArgumentException.class, () -> Misc.bcbWipe("r".repeat(738)));
    }

    /** Misc.Vab.status is libboot_control's GetMiscVirtualAbMergeStatus on either running slot */
    @Test
    void theMergeStatusIsThatOfTheBootControl() throws Exception {
        for (int cur = 0; cur < 2; cur++)
            for (int src = 0; src < 2; src++)
                for (int m = 0; m <= 4; m++) {
                    byte[] r = Scenario.STOCK_VAB.clone();
                    r[5] = (byte) m;
                    r[6] = (byte) src;
                    Misc.Vab v = Misc.decodeVab(r);
                    assertWithMessage("status " + m + " from " + src + " on " + cur).that(v.status(cur)).isEqualTo(m == Misc.MERGE_SNAPSHOTTED && src == cur ? Misc.MERGE_NONE : m);
                    assertWithMessage("in use " + m + " from " + src + " on " + cur).that(Misc.mergeInUse(v.status(cur))).isEqualTo(m == 3 || m == 2 && src != cur);
                }
    }

    /** the words of the report, for what the boot HAL does not know too */
    @Test
    void theNamesOfTheMergeStatus() {
        assertThat(Misc.mergeName(0) + ", " + Misc.mergeName(4) + ", " + Misc.mergeName(5) + ", " + Misc.mergeName(-1)).isEqualTo("none (0), cancelled (4), unknown (5), unknown (-1)");
        for (int[] s : new int[][] {{0, 'a'}, {1, 'b'}, {2, '2'}}) {
            byte[] r = Scenario.STOCK_VAB.clone();
            r[5] = Misc.MERGE_MERGING;
            r[6] = (byte) s[0];
            assertThat(Misc.decodeVab(r).describe(0)).isEqualTo("merging (3), source slot " + (char) s[1]);
        }
        byte[] own = Scenario.STOCK_VAB.clone();
        own[5] = Misc.MERGE_SNAPSHOTTED;
        assertThat(Misc.decodeVab(own).describe(0)).isEqualTo("none (0), snapshotted (2) from the running source slot a");
        own[5] = 5;
        assertThat(assertThrows(IllegalArgumentException.class, () -> Misc.decodeVab(own))).hasMessageThat().contains("merge status 5 is no MergeStatus");
    }
}
