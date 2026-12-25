// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.security.KeyStore;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** TLS between the two ends of a test on this computer, with a key that is made for the one run. */
final class OwnTls {
    private OwnTls() {}

    /** The key lies in [dir] for the time of the test. */
    static SSLContext context(File dir) throws Exception {
        File keys = new File(dir, "tls.p12");
        String word = "lumen-test";
        Process made = new ProcessBuilder(System.getProperty("java.home") + "/bin/keytool", "-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1", "-alias", "t",
                "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1", "-validity", "2", "-keystore", keys.getPath(), "-storetype", "PKCS12",
                "-storepass", word, "-keypass", word).redirectErrorStream(true).start();
        String said = new String(made.getInputStream().readAllBytes());
        if (made.waitFor() != 0) throw new IllegalStateException("keytool: " + said);
        KeyStore k = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(keys)) {
            k.load(in, word.toCharArray());
        }
        KeyManagerFactory own = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        own.init(k, word.toCharArray());
        TrustManagerFactory other = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        other.init(k);
        SSLContext c = SSLContext.getInstance("TLS");
        c.init(own.getKeyManagers(), other.getTrustManagers(), null);
        return c;
    }
}
