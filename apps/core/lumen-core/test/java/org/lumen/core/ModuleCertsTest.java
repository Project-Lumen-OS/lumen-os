// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.Signers;

/**
 * The projector trusts exactly the Lumen module key: the knownCerts array of lumen-core (res/values/lumen_core_certs.xml)
 * is the SHA-256 of tools/sign/release_certs/lumen-module.x509.pem and its FINGERPRINTS.txt row, and never the test
 * key of the host tests (apps/core/lumen-module-api/test/keys).
 */
public final class ModuleCertsTest {
    private static Path root() {
        return Paths.get(System.getProperty("lumen.gsi"));          // lumen.readsTree in test/build.gradle.kts
    }

    static String read(String rel) throws Exception {
        return new String(Files.readAllBytes(file(rel)), StandardCharsets.UTF_8);
    }

    /** A file of the tree; the public export keeps the release certificates in keys/public/ (docs/repo/publish_audit.py). */
    static Path file(String rel) {
        String certs = "tools/sign/release_certs/";
        Path p = root().resolve(rel);
        return Files.exists(p) || !rel.startsWith(certs) ? p : root().resolve("keys/public/" + rel.substring(certs.length()));
    }

    /** SHA-256 of the DER of a PEM certificate. */
    static String pemDigest(String pem) {
        String b64 = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        return Signers.sha256Hex(Base64.getDecoder().decode(b64));
    }

    static List<String> items(String xml) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("<item>([^<]*)</item>").matcher(xml);
        while (m.find()) out.add(m.group(1).trim());
        return out;
    }

    @Test
    public void knownCertsIsTheModuleKey() throws Exception {
        String cert = pemDigest(read("tools/sign/release_certs/lumen-module.x509.pem"));
        assertThat(Signers.fingerprint(read("tools/sign/release_certs/FINGERPRINTS.txt"), "lumen-module")).isEqualTo(cert);
        List<String> known = items(read("apps/core/lumen-core/res/values/lumen_core_certs.xml"));
        assertThat(known).containsExactly(cert);
    }

    @Test
    public void testKeyIsNeverTrusted() throws Exception {
        String test = pemDigest(read("apps/core/lumen-module-api/test/keys/lumen-module-test.x509.pem"));
        assertThat(Signers.set(items(read("apps/core/lumen-core/res/values/lumen_core_certs.xml")))).doesNotContain(test);
        assertThat(read("tools/sign/release_certs/FINGERPRINTS.txt")).doesNotContain(test);
    }
}
