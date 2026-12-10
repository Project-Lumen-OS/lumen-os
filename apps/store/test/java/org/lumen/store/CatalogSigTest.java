// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.Date;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.Signers;

/**
 * CatalogSig: the catalog is accepted only with an RSA SHA-256 signature by the key of the certificate the image
 * carries; the certificate in the tree is the Lumen module key's (lumen-module.x509.pem, FINGERPRINTS row).
 */
public final class CatalogSigTest {
    static byte[] tree(String rel) throws Exception {
        String certs = "tools/sign/release_certs/";     // keys/public/ of the public export (docs/repo/publish_audit.py)
        java.nio.file.Path p = Paths.get(System.getProperty("lumen.gsi"), rel);
        if (!Files.exists(p) && rel.startsWith(certs)) p = Paths.get(System.getProperty("lumen.gsi"), "keys/public", rel.substring(certs.length()));
        return Files.readAllBytes(p);
    }

    static byte[] sign(PrivateKey k, byte[] data) throws Exception {
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(k);
        s.update(data);
        return s.sign();
    }

    /** A certificate stand-in carrying a public key (CatalogSig only reads the key). */
    static X509Certificate certOf(PublicKey pub) {
        return new X509Certificate() {
            @Override public PublicKey getPublicKey() { return pub; }
            @Override public void checkValidity() { }
            @Override public void checkValidity(Date d) { }
            @Override public int getVersion() { return 3; }
            @Override public BigInteger getSerialNumber() { return BigInteger.ONE; }
            @Override public java.security.Principal getIssuerDN() { return null; }
            @Override public java.security.Principal getSubjectDN() { return null; }
            @Override public Date getNotBefore() { return null; }
            @Override public Date getNotAfter() { return null; }
            @Override public byte[] getTBSCertificate() { return new byte[0]; }
            @Override public byte[] getSignature() { return new byte[0]; }
            @Override public String getSigAlgName() { return "SHA256withRSA"; }
            @Override public String getSigAlgOID() { return ""; }
            @Override public byte[] getSigAlgParams() { return null; }
            @Override public boolean[] getIssuerUniqueID() { return null; }
            @Override public boolean[] getSubjectUniqueID() { return null; }
            @Override public boolean[] getKeyUsage() { return null; }
            @Override public int getBasicConstraints() { return -1; }
            @Override public byte[] getEncoded() { return new byte[0]; }
            @Override public void verify(PublicKey key) { }
            @Override public void verify(PublicKey key, String sigProvider) { }
            @Override public String toString() { return "test cert"; }
            @Override public boolean hasUnsupportedCriticalExtension() { return false; }
            @Override public Set<String> getCriticalExtensionOIDs() { return null; }
            @Override public Set<String> getNonCriticalExtensionOIDs() { return null; }
            @Override public byte[] getExtensionValue(String oid) { return null; }
        };
    }

    @Test
    public void signedByTheKeyIsAccepted() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair lumen = g.generateKeyPair(), other = g.generateKeyPair();
        byte[] data = CatalogTest.catalog("").getBytes(StandardCharsets.UTF_8);
        byte[] sig = sign(lumen.getPrivate(), data);
        assertThat(CatalogSig.verify(data, sig, Collections.singletonList(certOf(lumen.getPublic())))).isTrue();
        assertThat(CatalogSig.verify(data, sign(other.getPrivate(), data), Collections.singletonList(certOf(lumen.getPublic()))))
                .isFalse();
        byte[] changed = data.clone();
        changed[changed.length - 2] ^= 1;
        assertThat(CatalogSig.verify(changed, sig, Collections.singletonList(certOf(lumen.getPublic())))).isFalse();
        assertThat(CatalogSig.verify(data, sig, java.util.Arrays.asList(certOf(other.getPublic()), certOf(lumen.getPublic()))))
                .isTrue();
        assertThat(CatalogSig.verify(null, sig, Collections.singletonList(certOf(lumen.getPublic())))).isFalse();
        assertThat(CatalogSig.verify(data, null, Collections.singletonList(certOf(lumen.getPublic())))).isFalse();
        assertThat(CatalogSig.verify(data, sig, null)).isFalse();
        assertThat(CatalogSig.verify(data, new byte[] {1, 2}, Collections.singletonList(certOf(lumen.getPublic())))).isFalse();
    }

    @Test
    public void theImageCarriesTheModuleKey() throws Exception {
        byte[] pem = tree("tools/sign/release_certs/lumen-module.x509.pem");
        X509Certificate c = CatalogSig.cert(pem);
        String fp = Signers.fingerprint(new String(tree("tools/sign/release_certs/FINGERPRINTS.txt"), StandardCharsets.UTF_8),
                "lumen-module");
        assertThat(Signers.sha256Hex(c.getEncoded())).isEqualTo(fp);
        assertThat(c.getSubjectX500Principal().getName()).contains("Lumen OS module");
        assertThat(c.getPublicKey().getAlgorithm()).isEqualTo("RSA");
    }
}
