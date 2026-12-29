// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.io.IOException;
import java.util.List;

/** What an update of a projector with one half needs beside {@link Board}: the partition that nobody has mounted, and what lies under the running system. */
public interface AreaHost extends Board {
    /** A read-only dm-linear device over these pieces of a partition, as the first stage makes one of a table. Returns its path. */
    String dmOver(String name, String partition, List<Sectors> pieces) throws IOException;

    /** Mounts the ext4 partition for writing at a folder of its own and returns that folder. It fails while anything else holds the partition. */
    String mountRw(String partition) throws IOException;

    /** Everything that was written there is on the disk when this returns, and nothing holds the partition any more. */
    void unmountRw(String folder) throws IOException;

    /** The names of the kernel for the devices under the device-mapper device {@code name}, empty when there is none. */
    List<String> under(String name) throws IOException;
}
