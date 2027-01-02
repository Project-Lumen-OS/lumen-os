// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.privacy;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

/** The serial never leaves a projector in clear (UnitId over scrypt), the no-contact rule and the carried choice. */
class PrivacyTest {
    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x & 0xff));
        return s.toString();
    }

    // ---- scrypt: the RFC 7914 section 12 vectors (the 1 GiB one is left out); Python's hashlib.scrypt gives the same
    @Test
    void scryptRfcEmpty() {
        assertThat(hex(Scrypt.derive("", "", 16, 1, 1, 64))).isEqualTo(
                "77d6576238657b203b19ca42c18a0497f16b4844e3074ae8dfdffa3fede21442"
                        + "fcd0069ded0948f8326a753a0fc81f17e8d3e0fb2e0d3628cf35e20c38d18906");
    }

    @Test
    void scryptRfcPassword() {
        assertThat(hex(Scrypt.derive("password", "NaCl", 1024, 8, 16, 64))).isEqualTo(
                "fdbabe1c9d3472007856e7190d01e9fe7c6ad7cbc8237830e77376634b373162"
                        + "2eaf30d92e22a3886ff109279d9830dac727afb94a83ee6d8360cbdfa2cc0640");
    }

    @Test
    void scryptRfcPleaseLetMeIn() {
        assertThat(hex(Scrypt.derive("pleaseletmein", "SodiumChloride", 16384, 8, 1, 64))).isEqualTo(
                "7023bdcb3afd7348461c06cd81fd38ebfda8fbba904f8e3ea9b543f6545da1f2"
                        + "d5432955613f0fcf62d49705242a9af9e61e85dc0d651e40dfcf017b45575887");
    }

    @Test
    void scryptShortOutputIsAPrefix() {
        byte[] full = Scrypt.derive("password", "NaCl", 16, 2, 2, 80);
        assertThat(hex(Scrypt.derive("password", "NaCl", 16, 2, 2, 7))).isEqualTo(hex(Arrays.copyOf(full, 7)));
        assertThat(full.length).isEqualTo(80);
    }

    /** The smallest N, and as short as an output can be. The values are of Python's hashlib.scrypt. */
    @Test
    void scryptSmallest() {
        assertThat(hex(Scrypt.derive("password", "NaCl", 2, 1, 1, 32))).isEqualTo("a2f63b8c062d326091944189baeb665b072c901775e8e81b1376ebc572a17849");
        assertThat(hex(Scrypt.derive("password", "NaCl", 2, 1, 1, 1))).isEqualTo("a2");
    }

    @Test
    void scryptRefusesBadParameters() {
        assertThrows(IllegalArgumentException.class, () -> Scrypt.derive("a", "b", 3, 1, 1, 8));
        assertThrows(IllegalArgumentException.class, () -> Scrypt.derive("a", "b", 1, 1, 1, 8));
        assertThrows(IllegalArgumentException.class, () -> Scrypt.derive("a", "b", 16, 0, 1, 8));
        assertThrows(IllegalArgumentException.class, () -> Scrypt.derive("a", "b", 16, 1, 0, 8));
        assertThrows(IllegalArgumentException.class, () -> Scrypt.derive("a", "b", 16, 1, 1, 0));
    }

    @Test
    void hmacOfLongKeyHashesTheKey() {
        // RFC 4231 test case 6: a 131-byte key of 0xaa
        byte[] key = new byte[131];
        Arrays.fill(key, (byte) 0xaa);
        assertThat(hex(Scrypt.hmac(key, "Test Using Larger Than Block-Size Key - Hash Key First".getBytes(StandardCharsets.US_ASCII))))
                .isEqualTo("60e431591ee0b67f0d8a26aacbf5b77f8e0bc6213728c5140546040f0ee37f54");
        // a key of exactly one block is taken as it is (Python's hmac)
        assertThat(hex(Scrypt.hmac(Arrays.copyOf(key, 64), "key of one block".getBytes(StandardCharsets.US_ASCII))))
                .isEqualTo("96f847f77dba8fe9494735848e87fd5a40884844ab1c330382d9995b8b40a938");
    }

    // ---- the unit: pinned to the hashlib.scrypt of the server, whose tests have the same rows
    @Test
    void unitOfATestSerial() {
        assertThat(UnitId.of("TESTSN000001")).isEqualTo("7175");
        assertThat(UnitId.of("  testsn000001 ")).isEqualTo("7175");
        assertThat(UnitId.of("TESTSN000002")).isEqualTo("74d7");
    }

    @Test
    void unitParameters() {
        assertThat(UnitId.BITS).isEqualTo(16);
        assertThat(UnitId.N).isEqualTo(32768);
        assertThat(UnitId.R).isEqualTo(8);
        assertThat(UnitId.P).isEqualTo(1);
        assertThat(UnitId.SALT).isEqualTo("LUMEN-UNIT-V1");
    }

    @Test
    void noUnitWithoutARealSerial() {
        assertThat(UnitId.of(null)).isEmpty();
        assertThat(UnitId.of("")).isEmpty();
        assertThat(UnitId.of("unknown")).isEmpty();
        assertThat(UnitId.of("0123456789ABCDEF")).isEmpty();
        assertThat(UnitId.of("AAAAAAAA")).isEmpty();
        assertThat(UnitId.normal("ab1")).isEqualTo("AB1");
    }

    @Test
    void unitShape() {
        assertThat(UnitId.valid("7175")).isTrue();
        assertThat(UnitId.valid("71750")).isFalse();
        assertThat(UnitId.valid("717")).isFalse();
        assertThat(UnitId.valid("71A5")).isFalse();
        assertThat(UnitId.valid(null)).isFalse();
        assertThat(UnitId.valid(UnitId.of("AB12S3456YCD"))).isTrue();
    }

    // ---- Lumen's servers and the no-contact rule
    @Test
    void lumenServers() {
        for (String u : new String[] {"https://stats.lumen-os.net/lumen/v1/ping", "https://lumen-os.net/", "https://api.lumen-os.net/store/v3/catalog.json",
                "https://spark.lumen-os.net", "https://LUMEN-OS.NET./x",
                "https://github.com/Project-Lumen-OS/lumen-installer/releases/download/index/catalog-v3.json",
                "https://api.github.com/repos/Project-Lumen-OS/lumen-os/releases", "https://raw.githubusercontent.com/Project-Lumen-OS/x/main/y",
                "not a url at all", "https:///nohost", ""}) {
            assertWithMessage(u).that(LumenServers.isLumen(u)).isTrue();
        }
        for (String u : new String[] {"https://api.open-meteo.com/v1/forecast", "https://github.com/FDH2/UxPlay",
                "https://evil-lumen-os.net/", "https://lumen-os.net.evil.example/", "https://api.github.com/repos/other/x",
                "https://firmware.vendor.example/firmware/x.bin", "http://127.0.0.1:8070/docs"}) {
            assertWithMessage(u).that(LumenServers.isLumen(u)).isFalse();
        }
    }

    @Test
    void everyLumenServerIsALumenOsNetName() {
        // every public client endpoint is a name under lumen-os.net; no other domain is ours
        assertThat(LumenServers.DOMAINS).asList().containsExactly("lumen-os.net");
        assertThat(LumenServers.STATS).isEqualTo("https://stats.lumen-os.net/lumen/v1/");
        assertThat(LumenServers.isLumenName(LumenServers.STATS + "ping")).isTrue();
        for (String u : new String[] {"https://stats.lumen-os.net/lumen/v1/report", "https://LUMEN-OS.NET./x",
                "https://a.b.lumen-os.net:8446/lumen/v1/report"}) {
            assertWithMessage(u).that(LumenServers.isLumenName(u)).isTrue();
        }
        // only https names under the domain; GitHub paths are Lumen's files, not Lumen names; nothing that does not
        // parse (fail closed: a client sends nothing there)
        for (String u : new String[] {"http://stats.lumen-os.net/lumen/v1/report", "https://old.example/lumen/v1/report",
                "https://evil-lumen-os.net/", "https://lumen-os.net.evil.example/", "https://lumen-os.net@evil.example/",
                "https://github.com/Project-Lumen-OS/x", "not a url at all", "https:///nohost", "", null}) {
            assertWithMessage(String.valueOf(u)).that(LumenServers.isLumenName(u)).isFalse();
        }
    }

    @Test
    void theSiteSpeaksRussianToItsReadersAndEnglishToTheRest() {
        for (String l : new String[] {"ru", "uk", "be", "kk"}) assertWithMessage(l).that(LumenServers.site(l, "restore/")).isEqualTo("https://lumen-os.net/restore/");
        for (String l : new String[] {"en", "de", "zh", ""}) assertWithMessage(l).that(LumenServers.site(l, "#donate")).isEqualTo("https://lumen-os.net/en/#donate");
    }

    @Test
    void noContactCutsOnlyLumenServers() {
        assertThat(LumenServers.allowed("https://stats.lumen-os.net/lumen/v1/ping", true)).isFalse();
        assertThat(LumenServers.allowed("https://stats.lumen-os.net/lumen/v1/ping", false)).isTrue();
        assertThat(LumenServers.allowed("https://api.open-meteo.com/v1/forecast", true)).isTrue();
        assertThat(LumenServers.allowed("https://api.open-meteo.com/v1/forecast", false)).isTrue();
    }

    // ---- the carried choice
    @Test
    void statsDefault() {
        assertThat(Choice.statsDefault("0", true)).isFalse();
        assertThat(Choice.statsDefault(" 0\n", true)).isFalse();
        assertThat(Choice.statsDefault("1", false)).isTrue();
        assertThat(Choice.statsDefault("", true)).isTrue();
        assertThat(Choice.statsDefault(null, false)).isFalse();
        assertThat(Choice.statsDefault("yes", true)).isTrue();
        assertThat(Choice.STATS_PROP).isEqualTo("persist.lumen.choice.stats");
    }

    @Test
    void choiceBlock() {
        assertThat(Choice.text(false)).isEqualTo("LUMEN-CHOICE-V1\nstats=0\n");
        assertThat(Choice.text(true)).isEqualTo("LUMEN-CHOICE-V1\nstats=1\n");
        byte[] off = Choice.miscBlock(false);
        assertThat(off.length).isEqualTo(64);
        assertThat(Choice.read(off)).isFalse();
        assertThat(Choice.read(Choice.miscBlock(true))).isTrue();
        assertThat(Choice.read(Choice.text(false).getBytes(StandardCharsets.US_ASCII))).isFalse();
        assertThat(Choice.read(new byte[64])).isNull();
        assertThat(Choice.read(null)).isNull();
        byte[] junk = Choice.miscBlock(false);
        junk[40] = 'x';
        assertThat(Choice.read(junk)).isNull();
        assertThat(Choice.read("LUMEN-CHOICE-V1\nstats=2\n".getBytes(StandardCharsets.US_ASCII))).isNull();
        assertThat(Choice.read("LUMEN-CHOICE-V1\n".getBytes(StandardCharsets.US_ASCII))).isNull();
        assertThat(Choice.MISC_OFFSET).isEqualTo(49152);
        assertThat(Choice.MISC_SIZE).isEqualTo(64);
    }
}
