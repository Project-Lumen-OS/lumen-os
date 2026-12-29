// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.function.IntPredicate;

import org.lumen.system.RemovableVolumes;

/**
 * The folder {@link #FOLDER} of a USB stick or a memory card, for a projector without the internet: the signed list and the packages, each file under
 * the name that it has on the server. It is trusted no more than the server is: the list goes through {@link SignedCatalog}, a package through
 * Access.check. Entitled builds are never read here, only the server gives them out.
 */
final class Stick {
    static final String FOLDER = "lumen-store", LIST = "catalog.json";

    /** What the Store shows of the lists on the sticks. */
    enum Shown {
        /** No stick has a list, or the server's list is shown. */
        NONE,
        /** The list on the screen is the one of the stick. */
        LIST,
        /** A stick has a list that is damaged or older than the last one: it is not used. */
        REFUSED
    }

    private Stick() {}

    /** The folder of every stick that has one. */
    static List<File> folders(Context c) {
        return RemovableVolumes.roots(c).stream().map(root -> new File(root, FOLDER)).filter(File::isDirectory).toList();
    }

    /**
     * Copies the package of {@code b} to {@code to}. {@code goesOn} hears the per cent and answers false to stop.
     * @return false when no stick has exactly this file, or it was stopped: then nothing is left at {@code to}
     * @throws Room.None when a stick may have it and the projector has no room for it
     */
    static boolean copy(Context c, Catalog.Build b, File to, IntPredicate goesOn) throws Room.None {
        for (File folder : folders(c)) {
            File from = new File(folder, b.file());
            if (!from.isFile() || from.length() != b.size) continue;
            Room.need(to, b.size);
            try {
                if (copy(from, b, to, goesOn)) return true;
                Log.w(Engine.TAG, "stick: " + from + " is not the file of the list");
            } catch (IOException e) {
                Log.w(Engine.TAG, "stick: " + from + ": " + e);
            }
            to.delete();
            Room.need(to, b.size);              // it has run out meanwhile: the file on the stick is not to blame
        }
        return false;
    }

    private static boolean copy(File from, Catalog.Build b, File to, IntPredicate goesOn) throws IOException {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] part = new byte[256 * 1024];
            long had = 0;
            for (int n; had < b.size && (n = in.read(part, 0, (int) Math.min(part.length, b.size - had))) > 0; ) {
                out.write(part, 0, n);
                sha.update(part, 0, n);
                had += n;
                if (!goesOn.test((int) (had * 100 / b.size))) throw new IOException("stopped");
            }
            return HexFormat.of().formatHex(sha.digest()).equals(b.sha256);
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
