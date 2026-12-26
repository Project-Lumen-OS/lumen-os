// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * The library that gives every call of the HIDL interface its number. A number is the place of a method in it, and a firmware with one method more has
 * another call behind every later number, under the same name of the interface. So before the first call the library of the projector is compared with
 * the one that the numbers of this app are from (HalCodes.LIBRARY). With another one nothing is sent at all. One that cannot be read proves nothing, and
 * the app goes on. It does not change while the projector runs, so it is read once. Plain Java.
 */
final class StockLibrary {
    static final File PLACE = new File("/vendor/lib64/xgimi.hardware.gmpf@1.0.so");

    enum Found { SAME, OTHER, UNREAD }

    private final File file;
    private final String wanted;
    private Found found;

    StockLibrary(File file, String wanted) {
        this.file = file;
        this.wanted = wanted;
    }

    synchronized Found found() {
        if (found == null) {
            try {
                found = wanted.equals(sum(file)) ? Found.SAME : Found.OTHER;
            } catch (IOException | RuntimeException e) {
                found = Found.UNREAD;
            }
        }
        return found;
    }

    private static String sum(File file) throws IOException {
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        try (InputStream in = Files.newInputStream(file.toPath())) {
            byte[] part = new byte[1 << 16];
            for (int n; (n = in.read(part)) > 0; ) sha.update(part, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : sha.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    @Override public String toString() { return file + ": " + found(); }
}
