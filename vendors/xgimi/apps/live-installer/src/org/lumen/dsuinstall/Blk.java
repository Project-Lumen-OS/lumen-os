// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * A block device (or, in the host tests, a plain file standing in for one) opened for positioned reads and writes.
 * Every write the installer makes goes through {@link #write} and is followed by {@link #sync} and a read-back.
 */
public interface Blk extends Closeable {
    long size() throws IOException;

    void readFully(long off, byte[] b, int o, int n) throws IOException;

    void write(long off, byte[] b, int o, int n) throws IOException;

    void sync() throws IOException;

    default byte[] read(long off, int n) throws IOException {
        byte[] b = new byte[n];
        readFully(off, b, 0, n);
        return b;
    }

    /** RandomAccessFile over a path. Block devices report length 0 to Java, so the size comes from the caller. */
    final class Raf implements Blk {
        private final RandomAccessFile f;
        private final long size;
        private final String path;

        public Raf(String path, boolean write, long knownSize) throws IOException {
            this.path = path;
            this.f = new RandomAccessFile(new File(path), write ? "rw" : "r");
            long len = f.length();
            this.size = knownSize > 0 ? knownSize : len;
        }

        @Override public long size() { return size; }

        @Override public void readFully(long off, byte[] b, int o, int n) throws IOException {
            if (off < 0 || off + n > size) throw new IOException("read outside " + path + ": " + off + "+" + n + " > " + size);
            f.seek(off);
            f.readFully(b, o, n);
        }

        @Override public void write(long off, byte[] b, int o, int n) throws IOException {
            if (off < 0 || off + n > size) throw new IOException("write outside " + path + ": " + off + "+" + n + " > " + size);
            f.seek(off);
            f.write(b, o, n);
        }

        @Override public void sync() throws IOException { f.getFD().sync(); }

        @Override public void close() throws IOException { f.close(); }
    }
}
