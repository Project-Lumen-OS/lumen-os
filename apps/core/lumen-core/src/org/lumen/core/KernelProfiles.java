// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The stock kernels Lumen kernel modules may load into: the image's /system/etc/lumen/kprofiles.tsv (the vendor
 * layer's table; the root loader lumen_kmod.sh reads the same file). TAB-separated rows, '#' comments:
 * <pre>
 * profile NAME ARCH STRUCT_MODULE MODULE_LAYOUT   arm64|arm32, sizeof(struct module), module_layout CRC (hex)
 * kernel  NAME BANNER                             one stock build of that profile: its /proc/version, byte for byte
 * hub     NAME API FILE SHA256                    the profile's Lumen port hub in the image (its API major)
 * </pre>
 * Fail-closed: a row outside the grammar refuses the whole table ({@link Bad}): no kernel module loads. Plain Java.
 */
public final class KernelProfiles {
    private static final String NAME = "\t([a-z][a-z0-9]{0,15})\t";
    /** Each kind of row as a whole. */
    private static final Map<String, Pattern> ROWS = Map.of(
            "profile", Pattern.compile("profile" + NAME + "(arm64|arm32)\t([1-9][0-9]{1,4})\t([0-9a-f]{8})"),
            "kernel", Pattern.compile("kernel" + NAME + "(Linux version [^\t]*\\S)"),
            "hub", Pattern.compile("hub" + NAME + "([1-9][0-9]?)\t([A-Za-z0-9_][A-Za-z0-9_.-]{0,80}\\.ko)\t([0-9a-f]{64})"));

    /** One kernel ABI. {@code structModule}: sizeof(struct module) = the size of .gnu.linkonce.this_module; {@code moduleLayout}: the CRC of module_layout. */
    public record Profile(String name, boolean is64, int structModule, long moduleLayout) { }

    /** The image's Lumen port hub of a profile. */
    public record Hub(int api, String file, String sha256) { }

    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;

        Bad(int line, String why) {
            super("line " + line + ": " + why);
        }
    }

    private final Map<String, Profile> profiles = new HashMap<>();
    /** The profile of each banner. */
    private final Map<String, String> kernels = new HashMap<>();
    private final Map<String, Hub> hubs = new HashMap<>();

    private KernelProfiles() {}

    public static KernelProfiles parse(String text) throws Bad {
        KernelProfiles t = new KernelProfiles();
        Map<Integer, String> names = new LinkedHashMap<>();
        String[] lines = text == null ? new String[0] : text.split("\n", -1);
        for (int n = 1; n <= lines.length; n++) {
            String line = lines[n - 1].replaceFirst("\r$", "");
            if (line.isEmpty() || line.startsWith("#")) continue;
            String kind = line.split("\t", 2)[0];
            if (!ROWS.containsKey(kind)) throw new Bad(n, "unknown row " + kind);
            Matcher row = ROWS.get(kind).matcher(line);
            if (!row.matches()) throw new Bad(n, "bad " + kind + " row: " + line);
            String name = row.group(1);
            Object before = switch (kind) {
                case "profile" -> t.profiles.put(name, new Profile(name, "arm64".equals(row.group(2)), Integer.parseInt(row.group(3)), Long.parseLong(row.group(4), 16)));
                case "kernel" -> t.kernels.put(row.group(2), name);
                default -> t.hubs.put(name, new Hub(Integer.parseInt(row.group(2)), row.group(3), row.group(4)));
            };
            if (before != null) throw new Bad(n, kind + " twice: " + name);
            names.put(n, name);
        }
        for (Map.Entry<Integer, String> e : names.entrySet()) {
            if (!t.profiles.containsKey(e.getValue())) throw new Bad(e.getKey(), "no profile row for " + e.getValue());
        }
        return t;
    }

    /** The profile of a kernel by its /proc/version (trailing blanks and the newline left out), null when no row. */
    public Profile ofBanner(String banner) {
        return banner == null ? null : profiles.get(kernels.get(banner.trim()));
    }

    /** The profile's hub, null when the image has none for it. */
    public Hub hub(String profile) {
        return hubs.get(profile);
    }
}
