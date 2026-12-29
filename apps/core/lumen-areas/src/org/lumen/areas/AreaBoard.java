// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The real projector with one half. */
final class AreaBoard extends RootBoard implements AreaHost {
    private static final File BLOCKS = new File("/sys/block");

    AreaBoard(String workDir) { super(workDir); }

    @Override public String dmOver(String name, String partition, List<Sectors> pieces) throws IOException { return dmLinear(name, partition, pieces, true); }

    @Override public String mountRw(String partition) throws IOException {
        File at = new File(work, "mnt/" + partition);
        if (!at.isDirectory() && !at.mkdirs()) throw new IOException("cannot create " + at);
        exec(20, "/system/bin/umount", at.getPath());   // what a run that was killed has left
        must("/system/bin/mount", "-t", "ext4", "-o", "rw,noatime,nosuid,nodev,noexec", byName(partition), at.getPath());
        return at.getPath();
    }

    @Override public void unmountRw(String folder) throws IOException { must("/system/bin/umount", folder); }

    @Override public List<String> under(String name) throws IOException {
        List<String> out = new ArrayList<>();
        String[] all = BLOCKS.list((dir, n) -> n.startsWith("dm-"));
        if (all == null) throw new IOException(BLOCKS + " cannot be read");
        for (String dm : all) {
            File said = new File(BLOCKS, dm + "/dm/name");
            if (!said.isFile() || !new String(Files.readAllBytes(said.toPath()), StandardCharsets.US_ASCII).trim().equals(name)) continue;
            String[] slaves = new File(BLOCKS, dm + "/slaves").list();
            if (slaves != null) Collections.addAll(out, slaves);
        }
        return out;
    }
}
