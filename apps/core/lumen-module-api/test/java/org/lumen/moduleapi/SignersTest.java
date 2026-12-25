// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** Signers: the digest form every side compares (lower case hex, 64 digits) and the trust check. */
public final class SignersTest {
    private static final String MODULE = "69314f6e631a3746f160b9c38f9dd975e640e0396571b0e9616f78ef2370cecc";
    private static final String TEST = "6cbe940b498a084bd90bb3e0668279e689e74e98d7d108add70a8e66b77940ee";

    @Test
    public void sha256OfBytesIsLowerHex() {
        // sha256("abc"), FIPS 180-2 appendix B.1
        assertThat(Signers.sha256Hex("abc".getBytes(StandardCharsets.US_ASCII)))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(Signers.sha256Hex(new byte[0]))
                .isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    }

    @Test
    public void normalizeTakesColonsSpacesAndCase() {
        String colons = MODULE.toUpperCase().replaceAll("(..)(?!$)", "$1:");
        assertThat(Signers.normalize(colons)).isEqualTo(MODULE);
        assertThat(Signers.normalize("  " + MODULE.toUpperCase() + "\n")).isEqualTo(MODULE);
        assertThat(Signers.normalize(MODULE.substring(1))).isNull();          // 63 digits
        assertThat(Signers.normalize(MODULE + "0")).isNull();                  // 65 digits
        assertThat(Signers.normalize(MODULE.replace('a', 'g'))).isNull();      // not hex
        assertThat(Signers.normalize(null)).isNull();
        assertThat(Signers.normalize("")).isNull();
    }

    @Test
    public void trustedWhenAnyCallerDigestIsListed() {
        Set<String> trusted = Signers.set(Arrays.asList(MODULE));
        assertThat(Signers.anyTrusted(Arrays.asList(TEST, MODULE.toUpperCase()), trusted)).isTrue();
        assertThat(Signers.anyTrusted(Collections.singletonList(TEST), trusted)).isFalse();
        assertThat(Signers.anyTrusted(Collections.emptyList(), trusted)).isFalse();
        assertThat(Signers.anyTrusted(Collections.singletonList("junk"), Signers.set(Arrays.asList("junk")))).isFalse();
        assertThat(Signers.anyTrusted(null, trusted)).isFalse();
    }

    @Test
    public void setDropsMalformedDigests() {
        Set<String> s = Signers.set(Arrays.asList(MODULE.toUpperCase(), "nope", null, TEST));
        assertThat(s).containsExactly(MODULE, TEST);
        assertThat(Signers.set(null)).isEmpty();
    }

    @Test
    public void certListReadsTheFingerprintFormat() {
        String text = "# Lumen OS release certificates (public). SHA-256 of the DER certificate.\n"
                + "platform      43690bdf8027f77c41b365c1b83da1cf340d030db98a4524575dbc6417ecb320\n"
                + "\n"
                + "lumen-module  " + MODULE + "\n";
        assertThat(Signers.fingerprint(text, "lumen-module")).isEqualTo(MODULE);
        assertThat(Signers.fingerprint(text, "platform"))
                .isEqualTo("43690bdf8027f77c41b365c1b83da1cf340d030db98a4524575dbc6417ecb320");
        assertThat(Signers.fingerprint(text, "ota")).isNull();
        assertThat(Signers.fingerprint("lumen-module  zz\n", "lumen-module")).isNull();
    }

    @Test
    public void certListRefusesTwoRowsOfOneName() {
        String text = "lumen-module " + MODULE + "\nlumen-module " + TEST + "\n";
        assertThrows(IllegalArgumentException.class, () -> Signers.fingerprint(text, "lumen-module"));
    }

    @Test
    public void digestsOfAList() {
        List<String> l = Signers.digests(Arrays.asList(new byte[0], "abc".getBytes(StandardCharsets.US_ASCII)));
        assertThat(l).containsExactly("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad").inOrder();
    }
}
