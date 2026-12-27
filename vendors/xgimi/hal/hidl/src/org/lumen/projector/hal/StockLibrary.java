// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Set;

/**
 * The library that gives every call of the HIDL interface its number. A number is the place of a method in it, and a firmware with one method more has
 * another call behind every later number, under the same name of the interface. So before the first call the library of the projector is compared with
 * the one that the numbers of this app are from (HalCodes.LIBRARY). With that of another table of ours the image is one for another firmware, and nothing
 * is sent at all. One that nobody has read yet proves nothing: a firmware can have a new library over the same table, so the app goes on, and its report
 * names the checksum. It does not change while the projector runs, so it is read once. Plain Java.
 */
final class StockLibrary {
    static final File PLACE = new File("/vendor/lib64/xgimi.hardware.gmpf@1.0.so");

    enum Found { SAME, OTHER, UNKNOWN, UNREAD }

    private final File file;
    private final String wanted;
    private final Set<String> others;
    private String sum;
    private Found found;

    /** {@code wanted}: of the table of this app, {@code others}: of the other tables that we have. */
    StockLibrary(File file, String wanted, String... others) {
        this.file = file;
        this.wanted = wanted;
        this.others = Set.of(others);
    }

    synchronized Found found() {
        if (found == null) {
            try {
                sum = sum(file);
                found = sum.equals(wanted) ? Found.SAME : others.contains(sum) ? Found.OTHER : Found.UNKNOWN;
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

    @Override public String toString() { return file + ": " + found() + (found() == Found.UNKNOWN ? " " + sum : ""); }
}
