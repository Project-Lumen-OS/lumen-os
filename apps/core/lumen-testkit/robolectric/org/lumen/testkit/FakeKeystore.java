// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.security.keystore.KeyGenParameterSpec;

import java.io.InputStream;
import java.io.OutputStream;
import java.security.InvalidAlgorithmParameterException;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.KeyStoreSpi;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;
import java.security.UnrecoverableEntryException;
import java.security.cert.Certificate;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.KeyGeneratorSpi;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * The AndroidKeyStore of a test, which Robolectric has not: AES keys by their names, in the memory of the test. It outlives the app, and it can
 * refuse, as the one of a projector does whose key service is broken. Put it in with {@link #install} and take it out with {@link #remove}.
 */
public final class FakeKeystore extends Provider {
    private static final String NAME = "AndroidKeyStore";
    private static final Map<String, SecretKey> KEYS = new ConcurrentHashMap<>();
    /** Nobody gets a key out of it, and nobody gets a new one. */
    public static volatile boolean refuses;

    private FakeKeystore() {
        super(NAME, "1.0", "keys of a test");
        put("KeyStore." + NAME, Keys.class.getName());
        put("KeyGenerator.AES", Maker.class.getName());
    }

    public static void install() {
        remove();
        Security.addProvider(new FakeKeystore());
    }

    public static void remove() {
        Security.removeProvider(NAME);
        KEYS.clear();
        refuses = false;
    }

    /** The app has a key of this name. */
    public static boolean has(String alias) { return KEYS.containsKey(alias); }

    /** The key service has lost it. */
    public static void lose(String alias) { KEYS.remove(alias); }

    public static final class Maker extends KeyGeneratorSpi {
        private String alias;

        @Override protected void engineInit(SecureRandom random) { throw new IllegalStateException("a key needs a name"); }

        @Override protected void engineInit(int size, SecureRandom random) { engineInit(random); }

        @Override protected void engineInit(AlgorithmParameterSpec spec, SecureRandom random) throws InvalidAlgorithmParameterException {
            if (refuses) throw new InvalidAlgorithmParameterException("no key service");
            alias = ((KeyGenParameterSpec) spec).getKeystoreAlias();
        }

        @Override protected SecretKey engineGenerateKey() {
            byte[] key = new byte[32];
            new SecureRandom().nextBytes(key);
            SecretKey k = new SecretKeySpec(key, "AES");
            KEYS.put(alias, k);
            return k;
        }
    }

    public static final class Keys extends KeyStoreSpi {
        @Override public KeyStore.Entry engineGetEntry(String alias, KeyStore.ProtectionParameter with) throws UnrecoverableEntryException {
            if (refuses) throw new UnrecoverableEntryException("no key service");
            SecretKey k = KEYS.get(alias);
            return k == null ? null : new KeyStore.SecretKeyEntry(k);
        }

        @Override public void engineDeleteEntry(String alias) throws KeyStoreException {
            if (refuses) throw new KeyStoreException("no key service");
            KEYS.remove(alias);
        }

        @Override public boolean engineContainsAlias(String alias) { return KEYS.containsKey(alias); }

        @Override public Enumeration<String> engineAliases() { return Collections.enumeration(KEYS.keySet()); }

        @Override public int engineSize() { return KEYS.size(); }

        @Override public Key engineGetKey(String alias, char[] password) { return KEYS.get(alias); }

        @Override public boolean engineIsKeyEntry(String alias) { return KEYS.containsKey(alias); }

        @Override public void engineLoad(InputStream in, char[] password) { }

        // no certificates, and nothing that is brought in or written out
        @Override public Certificate[] engineGetCertificateChain(String alias) { return null; }

        @Override public Certificate engineGetCertificate(String alias) { return null; }

        @Override public String engineGetCertificateAlias(Certificate c) { return null; }

        @Override public boolean engineIsCertificateEntry(String alias) { return false; }

        @Override public Date engineGetCreationDate(String alias) { return null; }

        @Override public void engineSetKeyEntry(String alias, Key k, char[] password, Certificate[] chain) { throw new UnsupportedOperationException(); }

        @Override public void engineSetKeyEntry(String alias, byte[] k, Certificate[] chain) { throw new UnsupportedOperationException(); }

        @Override public void engineSetCertificateEntry(String alias, Certificate c) { throw new UnsupportedOperationException(); }

        @Override public void engineStore(OutputStream out, char[] password) { throw new UnsupportedOperationException(); }
    }
}
