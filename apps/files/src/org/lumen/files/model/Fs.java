// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.model;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * A store Files lists and copies through: a local drive ({@link LocalFs}), an SMB share, a DLNA server. Paths are
 * the store's own strings ({@link #child}, {@link #parent}); a store that only gives (a server) says nothing of writing, and every write is refused.
 */
public interface Fs {
    default boolean writable() { return false; }

    List<Entry> list(String dir) throws IOException;

    /** The entry at a path, null when nothing is there. */
    Entry stat(String path) throws IOException;

    InputStream read(String path) throws IOException;

    /** A new file (its folder exists); the store refuses to replace a folder. */
    default OutputStream create(String path) throws IOException { throw new IOException("read only"); }

    default void mkdir(String path) throws IOException { throw new IOException("read only"); }

    /** One file or one empty folder. */
    default void remove(String path) throws IOException { throw new IOException("read only"); }

    /** A rename or move inside this store; false when the store cannot do it. */
    default boolean rename(String from, String to) { return false; }

    /** Free bytes where {@code dir} lies, -1 when unknown. */
    default long free(String dir) { return -1; }

    String child(String dir, String name);

    /** The folder of a path, null at the store's root. */
    String parent(String path);

    /** True when a move between this store and {@code other} is a rename. */
    boolean same(Fs other);

    /** Nobody reads from it any more: a connection that it holds is closed, also under a read that still waits. Not for the main thread. */
    default void close() { }
}
