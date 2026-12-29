// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import java.io.File;
import java.io.IOException;
import java.util.function.ToLongFunction;

/** Whether the projector has the room for a file, asked before it is copied from a stick or loaded: a full storage is not the fault of the stick or of the server. */
final class Room {
    /** The projector has too little of it. */
    static final class None extends IOException {
        private None(String what) { super(what); }
    }

    /** What is free in a folder. A test has a projector that is full. */
    static volatile ToLongFunction<File> free = File::getUsableSpace;

    private Room() {}

    /** {@code bytes} still have to go to {@code to}, over what is there under this name. */
    static void need(File to, long bytes) throws None {
        long room = free.applyAsLong(to.getParentFile()) + to.length();
        if (room < bytes) throw new None(to.getName() + " needs " + bytes + " bytes, " + room + " are free");
    }
}
