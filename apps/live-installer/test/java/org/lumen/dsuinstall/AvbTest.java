// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.dsuinstall.Installs.hb;

import java.nio.file.Files;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** The verification data of an image: the flags of a vbmeta, and the hash tree that avbtool has written. */
@ExtendWith(FreshFolder.class)
final class AvbTest {
    /** vbmeta flags |= 3 changes exactly the 4 flag bytes */
    @Test
    void theFlagsAreFourBytesAndNothingElse() throws Exception {
        byte[] v = Scenario.vbmetaImage(5, 65536);
        byte[] w = Avb.withFlags(v, 3);
        assertWithMessage("flags").that(Avb.flags(w)).isEqualTo(3L);
        for (int i = 0; i < v.length; i++) if (i < 120 || i > 123) assertWithMessage("byte " + i + " changed").that(v[i] == w[i]).isTrue();
        assertWithMessage("or").that(Avb.flags(Avb.withFlags(Avb.withFlags(v, 2), 1))).isEqualTo(3L);
    }

    /** hash tree of an avbtool footer recomputed; one flipped byte fails */
    @Test
    void oneChangedByteBreaksTheHashTree() throws Exception {
        Scenario s = hb();
        try (Blk b = s.d.open(s.d.mapper("system_gsi"), false)) {
            Avb.Footer f = Avb.footer(b);
            assertWithMessage("no footer").that(f).isNotNull();
            assertWithMessage("original size").that(f.originalImageSize).isEqualTo((long) Scenario.IMAGE);
            Avb.VbMeta v = Avb.footerVbmeta(b, f);
            assertWithMessage("hashtrees").that(v.hashtrees.size()).isEqualTo(1);
            Avb.Hashtree h = v.hashtrees.get(0);
            assertWithMessage("partition").that(h.partition).isEqualTo("system");
            String[] sha = new String[1];
            assertWithMessage("hash tree mismatch on a good image").that(Avb.verifyHashtree(b, h, sha, null)).isTrue();
            assertWithMessage("sha of the data").that(sha[0]).isEqualTo(Bin.hex(Bin.sha256(Arrays.copyOf(Files.readAllBytes(s.system.toPath()), Scenario.IMAGE))));
        }
        try (Blk w = s.d.open(s.d.mapper("system_gsi"), true)) { w.write(4096 * 300 + 7, new byte[] {42}, 0, 1); }
        try (Blk b = s.d.open(s.d.mapper("system_gsi"), false)) {
            Avb.Footer f = Avb.footer(b);
            assertWithMessage("corruption not seen").that(Avb.verifyHashtree(b, Avb.footerVbmeta(b, f).hashtrees.get(0), null, null)).isFalse();
        }
    }
}
