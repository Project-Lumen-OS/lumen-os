// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAKeyGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * The app's own adb key (RSA 2048, e 65537), kept in the app's private files: the unit's adbd asks the user once to
 * allow it (the same on-screen prompt a computer gets). Signing and the public key text follow adbd's checks:
 * the 20-byte AUTH token is verified as a SHA-1 digest (RSA PKCS#1 v1.5 with the SHA-1 DigestInfo), the public key
 * is the mincrypt RSAPublicKey struct (android_pubkey_encode) in base64 followed by a name.
 */
final class AdbKey {
    static final int BITS = 2048;
    private static final byte[] SHA1_DIGEST_INFO = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a,
            0x05, 0x00, 0x04, 0x14};
    static final String PRIVATE = "adbkey.pk8", PUBLIC = "adbkey.x509";

    final RSAPublicKey pub;
    final RSAPrivateKey priv;

    AdbKey(RSAPublicKey pub, RSAPrivateKey priv) {
        this.pub = pub;
        this.priv = priv;
    }

    static AdbKey generate() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(new RSAKeyGenParameterSpec(BITS, RSAKeyGenParameterSpec.F4));
        KeyPair p = g.generateKeyPair();
        return new AdbKey((RSAPublicKey) p.getPublic(), (RSAPrivateKey) p.getPrivate());
    }

    /** The key in dir, made on first use. */
    static AdbKey loadOrCreate(File dir) throws GeneralSecurityException, IOException {
        File k = new File(dir, PRIVATE), c = new File(dir, PUBLIC);
        if (k.isFile() && c.isFile()) {
            KeyFactory f = KeyFactory.getInstance("RSA");
            return new AdbKey((RSAPublicKey) f.generatePublic(new X509EncodedKeySpec(Files.readAllBytes(c.toPath()))),
                    (RSAPrivateKey) f.generatePrivate(new PKCS8EncodedKeySpec(Files.readAllBytes(k.toPath()))));
        }
        AdbKey a = generate();
        Files.write(c.toPath(), a.pub.getEncoded());
        Files.write(k.toPath(), a.priv.getEncoded());
        return a;
    }

    /** The AUTH signature of an adbd token: PKCS#1 v1.5 type 1 block over DigestInfo(SHA-1) || token, raw RSA. */
    byte[] sign(byte[] token) {
        int k = (pub.getModulus().bitLength() + 7) / 8;
        int t = SHA1_DIGEST_INFO.length + token.length;
        if (k - 3 - t < 8) throw new IllegalArgumentException("token too long");
        byte[] block = new byte[k];
        block[1] = 1;
        for (int i = 2; i < k - t - 1; i++) block[i] = (byte) 0xff;
        System.arraycopy(SHA1_DIGEST_INFO, 0, block, k - t, SHA1_DIGEST_INFO.length);
        System.arraycopy(token, 0, block, k - token.length, token.length);
        BigInteger s = new BigInteger(1, block).modPow(priv.getPrivateExponent(), priv.getModulus());
        return fixed(s, k, false);
    }

    /** android_pubkey_encode: len words, n0inv, n and R^2 mod n little-endian, exponent. */
    static byte[] encodePublic(RSAPublicKey key) {
        BigInteger n = key.getModulus();
        if (n.bitLength() != BITS) throw new IllegalArgumentException("adb keys are RSA 2048");
        int bytes = BITS / 8;
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32));
        BigInteger rr = BigInteger.ONE.shiftLeft(2 * BITS).mod(n);
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + bytes + bytes + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(BITS / 32).putInt(n0inv.intValue());
        b.put(fixed(n, bytes, true)).put(fixed(rr, bytes, true));
        b.putInt(key.getPublicExponent().intValue());
        return b.array();
    }

    /** The AUTH RSAPUBLICKEY payload: base64 key, a space, the name adbd shows, a NUL. */
    byte[] publicPayload(String name) {
        String s = Base64.getEncoder().encodeToString(encodePublic(pub)) + " " + name + "\0";
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    /** v as exactly len bytes, big-endian, or little-endian when le. */
    static byte[] fixed(BigInteger v, int len, boolean le) {
        byte[] be = v.toByteArray();
        byte[] out = new byte[len];
        int n = Math.min(len, be.length);
        System.arraycopy(be, be.length - n, out, len - n, n);
        if (le) for (int i = 0; i < len / 2; i++) {
            byte x = out[i];
            out[i] = out[len - 1 - i];
            out[len - 1 - i] = x;
        }
        return out;
    }
}
