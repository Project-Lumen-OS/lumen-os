// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

import java.io.IOException;
import java.io.RandomAccessFile;

/** A file on the device's own storage (internal or USB) as a {@link Mkv.Source}: plain random reads. */
final class FileSource implements Mkv.Source, java.io.Closeable {
    private final RandomAccessFile file;

    FileSource(String path) throws IOException {
        this.file = new RandomAccessFile(path, "r");
    }

    @Override public synchronized long size() throws IOException { return file.length(); }

    @Override public synchronized int read(long pos, byte[] b, int off, int len) throws IOException {
        if (pos < 0 || pos >= file.length()) return -1;
        file.seek(pos);
        return file.read(b, off, len);
    }

    @Override public synchronized void close() throws IOException { file.close(); }
}
