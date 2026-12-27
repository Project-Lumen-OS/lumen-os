// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** A small file that is there whole or as it was before, also when the power goes in the middle. Android's AtomicFile keeps quiet about a rename that failed, this throws. */
public final class WholeFile {
    private WholeFile() {}

    public static void write(File f, byte[] data) throws IOException {
        File half = new File(f.getPath() + ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(half)) {
                out.write(data);
                out.getFD().sync();
            }
            Files.move(half.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            half.delete();
            throw e;
        }
    }
}
