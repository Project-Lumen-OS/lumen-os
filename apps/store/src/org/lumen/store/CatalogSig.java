// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.io.ByteArrayInputStream;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collection;

/**
 * The catalog's signature: RSA PKCS#1 v1.5 over SHA-256 of the catalog file, made on the Mac with the Lumen module key
 * (openssl dgst -sha256 -sign, the scheme of the installer catalog: tools/devices/installer_index.py sign) and checked
 * against the certificate the image carries (tools/sign/release_certs/lumen-module.x509.pem, an asset of Lumen Store).
 * Plain Java.
 */
public final class CatalogSig {
    private CatalogSig() {}

    /** The certificate of a PEM text. */
    public static X509Certificate cert(byte[] pem) throws Exception {
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(pem));
    }

    /** True when {@code sig} signs {@code data} with the key of one of {@code certs}. */
    public static boolean verify(byte[] data, byte[] sig, Collection<X509Certificate> certs) {
        if (data == null || sig == null || certs == null) return false;
        for (X509Certificate c : certs) {
            try {
                Signature s = Signature.getInstance("SHA256withRSA");
                s.initVerify(c.getPublicKey());
                s.update(data);
                if (s.verify(sig)) return true;
            } catch (Exception ignored) {
                // the next certificate
            }
        }
        return false;
    }
}
