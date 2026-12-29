// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * What the updater app orders: the downloaded package, which system lies in it, and the partition beside super that is free for one. The numbers are those of the
 * signed manifest. It lies in a file beside the package, one {@code key=value} on a line.
 */
public record AreaOrder(String pack, long size, String sha256, String build, String spare) {
    /** the one file of a package */
    public static final String ENTRY = "system.img";
    private static final long LARGEST = 4L << 30;

    public byte[] bytes() {
        return ("package=" + pack + "\nsize=" + size + "\nsha256=" + sha256 + "\nbuild=" + build + "\nspare=" + spare + "\n").getBytes(StandardCharsets.UTF_8);
    }

    public static AreaOrder read(byte[] file) throws AreaFailure {
        Map<String, String> said = new HashMap<>();
        for (String line : new String(file, StandardCharsets.UTF_8).split("\n")) {
            int at = line.indexOf('=');
            if (at > 0 && said.put(line.substring(0, at), line.substring(at + 1)) != null) throw bad(line);
        }
        String size = said.getOrDefault("size", ""), sum = said.getOrDefault("sha256", ""), build = said.getOrDefault("build", ""), spare = said.getOrDefault("spare", "");
        String pack = said.getOrDefault("package", "");
        if (!pack.startsWith("/")) throw bad("package " + pack);
        if (!size.matches("[1-9][0-9]{0,10}") || Long.parseLong(size) > LARGEST || Long.parseLong(size) % 4096 != 0) throw bad("size " + size);
        if (!sum.matches("[0-9a-f]{64}")) throw bad("sha256 " + sum);
        if (build.isEmpty()) throw bad("build");
        if (!spare.matches("[a-z0-9_]{1,32}")) throw bad("spare " + spare);
        return new AreaOrder(pack, Long.parseLong(size), sum, build, spare);
    }

    private static AreaFailure bad(String what) { return new AreaFailure(AreaFailure.Why.STATE, "a malformed order: " + what); }
}
