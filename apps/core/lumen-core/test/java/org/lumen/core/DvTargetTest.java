// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * DvTarget (the Dolby Vision target files' black floor) on the files as the vendor writes them: the user file of a
 * real unit of the family (its HDR_BIN/dolby_user_01.txt, 555 bytes, read from a unit's dump) and the factory cfg form
 * (a dolby_factory_02.cfg); the rewrite is byte-exact but the six value bytes of each Tmin line, the length stays,
 * the gate takes that and nothing else; the PQ maths and the EDID Target Min code; and the EDID floor of EdidDolby and
 * of the shared copy set (HdmiAudioCap.floor).
 */
class DvTargetTest {
    static final String PRIM = "TPrimaries = 0.72240 0.27510 0.12610 0.81400 0.13870 0.03770 0.31270 0.32900\n";

    /** A user file the way the vendor writes it: [Global] and picture modes 0..2, each Tmax / Tmin / Tgamma / prims. */
    static byte[] user(String tmax, String tmin) {
        StringBuilder s = new StringBuilder();
        String block = "Tmax = " + tmax + "\nTmin = " + tmin + "\nTgamma = 2.200\n" + PRIM + "\n";
        s.append("[Global]\n").append(block);
        for (int m = 0; m < 3; m++) s.append("[PictureMode = ").append(m).append("]\n").append(block);
        return s.toString().getBytes(StandardCharsets.US_ASCII);
    }

    static final byte[] UNIT = user("235.3316", "0.1000");

    /** The head of a factory cfg (dolby_factory_02.cfg of a unit): Tmin and vsvdb_Tmin in one file. */
    static final byte[] FACTORY = ("# File : uni_dm4_vsvdb_v2_int1.cfg\n\n[Global]\n# Panel Specific\nTmax = 380.7\n"
            + "Tmin = 0.1000\nTPrimaries = 0.7223 0.2765 0.1227 0.8190 0.1390 0.0370 0.3127 0.3290\nTEOTF = POWER\n"
            + "Tgamma = 2.2\nGlobalDimming = 0\nDarkDetail = 0\nvsvdb_Tmin = 0.1\n\n[PictureMode = 0]\n"
            + "PictureModeName = Dark\nDBrightness = 0.0\n").getBytes(StandardCharsets.US_ASCII);

    static List<Integer> diff(byte[] a, byte[] b) {
        List<Integer> d = new ArrayList<>();
        for (int k = 0; k < a.length; k++) if (a[k] != b[k]) d.add(k);
        return d;
    }

    @Test void theRealFileShape() {
        assertThat(UNIT.length).isEqualTo(555);                       // the size of the unit's own file
        assertThat(DvTarget.tmins(UNIT)).isEqualTo(new double[] {0.1, 0.1, 0.1, 0.1});
    }

    @Test void theCorrectedCopyChangesTheValueBytesOfTheTminLinesOnly() {
        byte[] c = DvTarget.withTmin(UNIT, DvTarget.CORRECTED);
        assertThat(c.length).isEqualTo(UNIT.length);
        assertThat(DvTarget.tmins(c)).isEqualTo(new double[] {0.005, 0.005, 0.005, 0.005});
        String s = new String(UNIT, StandardCharsets.US_ASCII);
        List<Integer> allowedAt = new ArrayList<>();
        for (int at = s.indexOf("Tmin = "); at >= 0; at = s.indexOf("Tmin = ", at + 1)) {
            for (int k = 0; k < 6; k++) allowedAt.add(at + 7 + k);
        }
        for (int k : diff(UNIT, c)) assertThat(allowedAt).contains(k);
        // "0.1000" -> "0.0050": two bytes of each of the four values ('1' -> '0', '0' -> '5')
        assertThat(diff(UNIT, c)).hasSize(8);
        assertThat(new String(c, StandardCharsets.US_ASCII)).isEqualTo(s.replace("Tmin = 0.1000", "Tmin = 0.0050"));
        assertThat(DvTarget.allowed(UNIT, c)).isTrue();
        assertThat(DvTarget.sameTmax(UNIT, c)).isTrue();
        assertThat(DvTarget.all(c, DvTarget.CORRECTED)).isTrue();
        assertThat(DvTarget.all(UNIT, DvTarget.CORRECTED)).isFalse();
    }

    @Test void theStockFloorComesBackByteForByte() {
        byte[] c = DvTarget.withTmin(UNIT, DvTarget.CORRECTED);
        assertThat(DvTarget.withTmins(c, DvTarget.tmins(UNIT))).isEqualTo(UNIT);
        byte[] other = user("277.2169", "0.0050");                   // the vendor wrote another size into the layer
        byte[] back = DvTarget.withTmins(other, DvTarget.tmins(UNIT));
        assertThat(back).isEqualTo(user("277.2169", "0.1000"));
        assertThat(DvTarget.sameTmax(other, UNIT)).isFalse();
        assertThrows(IllegalArgumentException.class, () -> DvTarget.withTmins(UNIT, new double[] {0.1}));
    }

    @Test void theFactoryFormKeepsItsOtherKeys() {
        byte[] c = DvTarget.withTmin(FACTORY, DvTarget.CORRECTED);
        String s = new String(c, StandardCharsets.US_ASCII);
        assertThat(s).contains("\nTmin = 0.0050\n");
        assertThat(s).contains("vsvdb_Tmin = 0.1\n");               // the EDID's own key: not the DM target
        assertThat(s).contains("DarkDetail = 0\n");
        assertThat(diff(FACTORY, c)).hasSize(2);
        assertThat(DvTarget.allowed(FACTORY, c)).isTrue();
    }

    @Test void refusals() {
        byte[] noLine = "[Global]\nTmax = 1.0\n".getBytes(StandardCharsets.US_ASCII);
        assertThrows(IllegalArgumentException.class, () -> DvTarget.withTmin(noLine, 0.005));
        byte[] shape = "[Global]\nTmin=0.001000\n".getBytes(StandardCharsets.US_ASCII);   // another writer's shape
        assertThrows(IllegalArgumentException.class, () -> DvTarget.withTmin(shape, 0.005));
        assertThrows(IllegalArgumentException.class, () -> DvTarget.tmins(shape));
        assertThrows(IllegalArgumentException.class, () -> DvTarget.withTmin(UNIT, 0.0));
        assertThrows(IllegalArgumentException.class, () -> DvTarget.withTmin(UNIT, 0.00004));
        assertThrows(IllegalArgumentException.class, () -> DvTarget.withTmin(UNIT, 1.0));
        assertThat(DvTarget.all(shape, 0.005)).isFalse();
        assertThat(DvTarget.all(noLine, 0.005)).isFalse();
        assertThrows(IllegalArgumentException.class, () -> DvTarget.tmins(bytes("[Global]\nTmin\n")));
        assertThat(DvTarget.tmins(bytes("[Global]\nTm"))).isEmpty();                // cut off in the middle of a line
        assertThat(DvTarget.withTmin(UNIT, DvTarget.MIN)).isNotNull();
        assertThat(DvTarget.withTmin(UNIT, DvTarget.MAX)).isNotNull();
    }

    @Test void theGateTakesTminLinesAndNothingElse() {
        String s = new String(UNIT, StandardCharsets.US_ASCII);
        assertThat(DvTarget.allowed(UNIT, UNIT.clone())).isTrue();
        assertThat(DvTarget.allowed(UNIT, bytes(s.replaceFirst("Tmax = 235.3316", "Tmax = 999.3316")))).isFalse();
        assertThat(DvTarget.allowed(UNIT, bytes(s.replaceFirst("Tmin = 0.1000", "Tmin = 0.0000")))).isFalse();
        assertThat(DvTarget.allowed(UNIT, bytes(s.replaceFirst("Tmin = 0.1000", "Tmin = 1.0000")))).isFalse();
        assertThat(DvTarget.allowed(UNIT, bytes(s.replaceFirst("Tmin = 0.1000", "Tmin = 0.00x0")))).isFalse();
        assertThat(DvTarget.allowed(UNIT, bytes(s.replaceFirst("Tmin = 0.1000", "Tmin = 0.0001")))).isTrue();
        assertThat(DvTarget.allowed(UNIT, bytes(s.replaceFirst("Tmin = 0.1000", "Tmin = 0.9999")))).isTrue();
        assertThat(DvTarget.allowed(UNIT, bytes(s.replaceFirst("Tmin = 0.1000\n", "Tmin = 0.10000")))).isFalse();
        assertThat(DvTarget.allowed(UNIT, bytes(s.replaceFirst("Tgamma = 2.200", "Tmin = 0.0050x")))).isFalse();
        assertThat(DvTarget.allowed(UNIT, bytes(s + "x"))).isFalse();                 // another length
        assertThat(DvTarget.allowed(UNIT, bytes(s.substring(0, s.length() - 1) + "x"))).isFalse();   // no final newline
        assertThat(DvTarget.allowed(null, UNIT)).isFalse();
        assertThat(DvTarget.allowed(UNIT, null)).isFalse();
        assertThat(DvTarget.allowed(new byte[0], new byte[0])).isFalse();
    }

    @Test void pqMaths() {
        assertThat(DvTarget.pq12(0.1)).isEqualTo(255);              // the tMinPq of the stock dolby_0N.bin
        assertThat(DvTarget.pq12(0.005)).isEqualTo(62);
        assertThat(DvTarget.pq12(10000)).isEqualTo(4095);
        assertThat(DvModelTest.nit(240 / 4095.0)).isWithin(0.0005).of(0.0865);   // the stock EDID Target Min
        assertThat(DvModelTest.nit(DvTarget.pq(0.005))).isWithin(1e-9).of(0.005);
        assertThat(DvModelTest.nit(0)).isEqualTo(0.0);
        assertThat(DvTarget.vsvdbMin(0.1)).isEqualTo(12);           // the stock EDID: 20 x 12 = PQ 240
        assertThat(DvTarget.vsvdbMin(DvTarget.CORRECTED)).isEqualTo(3);
        assertThat(DvModelTest.nit(60 / 4095.0)).isAtMost(DvTarget.CORRECTED);
        assertThat(DvModelTest.nit(80 / 4095.0)).isGreaterThan(DvTarget.CORRECTED);
        assertThat(DvTarget.vsvdbMin(0)).isEqualTo(0);
        assertThat(DvTarget.vsvdbMin(10000)).isEqualTo(31);
    }

    /** A Dolby block like the stock inputs': version 2, Target Min PQ code 12 (PQ 240), backlight bits 011. */
    static byte[] stockLikeDv() {
        byte[] e = EdidDolbyTest.dvLike();
        int cta = EdidAudio.parse(e).cta;
        int b = EdidDolby.minByte(e);
        e[b] = (byte) ((12 << 3) | 3);
        EdidAudio.fixChecksum(e, cta);
        return e;
    }

    /** {@code s} with byte {@code at} set to {@code v} and the CTA checksum fixed. */
    static byte[] poke(byte[] s, int at, int v) {
        byte[] c = s.clone();
        c[at] = (byte) v;
        EdidAudio.fixChecksum(c, EdidAudio.parse(s).cta);
        return c;
    }

    @Test void theEdidFloorIsOneByteAndTheChecksum() {
        byte[] s = stockLikeDv();
        assertThat(EdidDolby.targetMin(s)).isEqualTo(12);
        byte[] f = EdidDolby.withTargetMin(s, 3);
        assertThat(diff(s, f)).hasSize(2);
        assertThat(EdidDolby.targetMin(f)).isEqualTo(3);
        assertThat(f[EdidDolby.minByte(f)] & 7).isEqualTo(s[EdidDolby.minByte(s)] & 7);
        assertThat(EdidAudio.checksumsOk(f)).isTrue();
        assertThat(EdidDolby.allowed(s, f)).isTrue();
        assertThat(EdidDolby.compose(s, 0, false, 3)).isEqualTo(f);
        assertThat(EdidDolby.compose(s, 0, false, -1)).isSameInstanceAs(s);
        assertThat(EdidDolby.compose(s, 0, false, 12)).isSameInstanceAs(s);       // not lower: as it is
        assertThat(EdidDolby.compose(s, 0, true, 3)).isEqualTo(EdidDolby.withoutDv(s));   // off wins
        assertThat(EdidDolby.compose(s, 8, false, 3).length).isEqualTo(s.length);
        assertThat(EdidDolby.allowed(s, EdidDolby.compose(s, 8, false, 3))).isTrue();
        assertThrows(IllegalArgumentException.class, () -> EdidDolby.withTargetMin(s, 13));
        assertThrows(IllegalArgumentException.class, () -> EdidDolby.withTargetMin(s, -1));
        assertThrows(IllegalArgumentException.class, () -> EdidDolby.withTargetMin(EdidAudioTest.stockLike(), 3));
        assertThat(EdidDolby.minByte(EdidAudioTest.stockLike())).isEqualTo(-1);
        assertThat(EdidDolby.targetMin(new byte[] {1, 2, 3})).isEqualTo(-1);
    }

    @Test void theEdidGateRefusesAFloorThatGoesUpOrTouchesOtherBits() {
        byte[] s = stockLikeDv();
        int b = EdidDolby.minByte(s);
        byte[] up = poke(s, b, (13 << 3) | (s[b] & 7));
        assertThat(EdidDolby.allowed(s, up)).isFalse();
        byte[] bits = poke(s, b, (3 << 3) | ((s[b] & 7) ^ 1));
        assertThat(EdidDolby.allowed(s, bits)).isFalse();
        assertThat(EdidDolby.allowed(s, poke(s, b, (3 << 3) | (s[b] & 7)))).isTrue();
        int pb0 = EdidDolby.oui(s) + 3;                              // a version 1 block: no floor byte
        byte[] v1 = poke(s, pb0, (1 << 5) | (s[pb0] & 0x1F));
        assertThat(EdidDolby.minByte(v1)).isEqualTo(-1);
        assertThat(EdidDolby.compose(v1, 0, false, 3)).isSameInstanceAs(v1);
    }

    @Test void theSharedCopySetCarriesTheFloor() {
        HdmiAudioCapTest.FakeUnit u = new HdmiAudioCapTest.FakeUnit();
        u.stock.clear();
        u.stock.put("edid14_1.bin", stockLikeDv());
        u.stock.put("edid21_1.bin", EdidAudioTest.stockLike());
        HdmiAudioCap cap = new HdmiAudioCap(u);
        assertThat(cap.floor(3)).isNull();
        assertThat(cap.floor()).isEqualTo(3);
        Map<String, byte[]> bound = u.bound;
        assertThat(bound.keySet()).containsExactly("edid14_1.bin");   // the file without the block keeps the vendor's
        assertThat(EdidDolby.targetMin(bound.get("edid14_1.bin"))).isEqualTo(3);
        assertThat(cap.floor(3)).isNull();                           // the same floor: nothing again
        assertThat(cap.floor(-1)).isNull();
        assertThat(cap.floor()).isEqualTo(-1);
        assertThat(u.bound).isNull();                                // stock: unbound
        assertThat(cap.floor(32)).isEqualTo(HdmiAudioCap.EDID);
        assertThat(cap.floor(-2)).isEqualTo(HdmiAudioCap.EDID);
    }

    static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    /** A file whose last line has no newline: its Tmin is read, but a copy of it never passes the gate. */
    @Test void aFileWithoutItsLastNewline() {
        byte[] cut = bytes("[Global]\nTmax = 235.3316\nTmin = 0.1000");
        assertThat(DvTarget.tmins(cut)).isEqualTo(new double[] {0.1});
        assertThat(DvTarget.allowed(cut, DvTarget.withTmin(cut, 0.005))).isFalse();
        assertThat(DvTarget.allowed(cut, bytes("[Global]\nTmax = 235.3316\nTmin = 0.100\n"))).isFalse();
        assertThat(DvTarget.allowed(bytes("a\nb\n"), bytes("a b\n"))).isFalse();        // two lines made one
    }

    @Test void theScreenSizeIsWhateverTheTmaxLinesSay() {
        assertThat(DvTarget.sameTmax(bytes("Tmax = 1.0\nTmin = 0.1000\n"), bytes("Tmin = 0.0050\nTmax = 1.0\n"))).isTrue();
        assertThat(DvTarget.sameTmax(bytes("Tmax=1.0\n"), bytes("Tmax=2.0\n"))).isFalse();
        assertThat(DvTarget.sameTmax(bytes("Tmax = 1.0\n"), bytes("Tmaxx = 1.0\n"))).isFalse();
        assertThat(DvTarget.sameTmax(bytes("TmaxNote 1\n"), bytes("TmaxNote 2\n"))).isTrue();      // another key
        assertThat(DvTarget.sameTmax(bytes("Tmax = 1.0\nTmax = 2.0\n"), bytes("Tmax = 1.0\n"))).isFalse();
    }

    /** The highest and the lowest floor of the EDID, and a code that is no floor. */
    @Test void theEdidFloorAtItsEnds() {
        byte[] s = stockLikeDv();
        assertThat(EdidDolby.targetMin(EdidDolby.compose(s, 0, false, 0))).isEqualTo(0);
        assertThat(EdidDolby.targetMin(EdidDolby.withTargetMin(s, 0))).isEqualTo(0);
        assertThat(EdidDolby.withTargetMin(s, 12)).isEqualTo(s);
        HdmiAudioCapTest.FakeUnit u = new HdmiAudioCapTest.FakeUnit();
        u.stock.clear();
        u.stock.put("edid14_1.bin", stockLikeDv());
        HdmiAudioCap cap = new HdmiAudioCap(u);
        assertThat(cap.floor(31)).isNull();                          // above the stock floor: nothing to bind
        assertThat(cap.floor()).isEqualTo(31);
        assertThat(u.bound).isNull();
        assertThat(cap.floor(0)).isNull();
        assertThat(EdidDolby.targetMin(u.bound.get("edid14_1.bin"))).isEqualTo(0);
    }
}
