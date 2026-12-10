// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Signer digests as every side compares them: SHA-256 of the DER signing certificate, 64 lower case hex digits (the
 * format of tools/sign/release_certs/FINGERPRINTS.txt; Android's knownCerts and apksigner print the same bytes in
 * upper case or with colons). The Core trusts a caller, the Store an APK, only through {@link #anyTrusted}.
 */
public final class Signers {
    private Signers() {}

    /** SHA-256 of {@code b} as 64 lower case hex digits. */
    public static String sha256Hex(byte[] b) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(b);
            StringBuilder s = new StringBuilder(64);
            for (byte x : d) s.append(Character.forDigit((x >> 4) & 0xf, 16)).append(Character.forDigit(x & 0xf, 16));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The digests of every certificate, in order. */
    public static List<String> digests(Collection<byte[]> certs) {
        List<String> out = new ArrayList<>();
        for (byte[] c : certs) out.add(sha256Hex(c));
        return out;
    }

    /** {@code hex} in the compared form (colons, spaces and case dropped), or null when it is not 64 hex digits. */
    public static String normalize(String hex) {
        if (hex == null) return null;
        String h = hex.replace(":", "").trim().toLowerCase(Locale.ROOT);
        return h.matches("[0-9a-f]{64}") ? h : null;
    }

    /** The well formed digests of {@code list}, normalized (a malformed one is dropped, never trusted). */
    public static Set<String> set(Collection<String> list) {
        Set<String> out = new LinkedHashSet<>();
        if (list == null) return out;
        for (String s : list) {
            String n = normalize(s);
            if (n != null) out.add(n);
        }
        return out;
    }

    /** True when one of the caller's certificate digests is one of {@code trusted}. */
    public static boolean anyTrusted(Collection<String> callerDigests, Set<String> trusted) {
        if (callerDigests == null || trusted == null) return false;
        for (String d : callerDigests) {
            String n = normalize(d);
            if (n != null && trusted.contains(n)) return true;
        }
        return false;
    }

    /**
     * The digest of certificate {@code name} in a FINGERPRINTS.txt text ("name digest" rows, '#' comments), null when
     * the name has no row or its digest is malformed; two rows of one name are refused.
     */
    public static String fingerprint(String text, String name) {
        String found = null;
        boolean seen = false;
        for (String line : text.split("\n")) {
            String l = line.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] f = l.split("\\s+");
            if (f.length < 2 || !f[0].equals(name)) continue;
            if (seen) throw new IllegalArgumentException("two rows of " + name);
            seen = true;
            found = normalize(f[1]);
        }
        return found;
    }
}
