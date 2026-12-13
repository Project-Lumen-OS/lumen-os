// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    static final Pattern NAME = KmodRows.PROFILE;
    static final Pattern FILE = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]{0,80}\\.ko");

    /** One kernel ABI. */
    public static final class Profile {
        public final String name;
        /** arm64 or arm32 */
        public final String arch;
        /** sizeof(struct module) = the size of .gnu.linkonce.this_module */
        public final int structModule;
        /** the CRC of module_layout */
        public final long moduleLayout;

        Profile(String name, String arch, int structModule, long moduleLayout) {
            this.name = name;
            this.arch = arch;
            this.structModule = structModule;
            this.moduleLayout = moduleLayout;
        }

        public boolean is64() {
            return "arm64".equals(arch);
        }
    }

    /** The image's Lumen port hub of a profile. */
    public static final class Hub {
        public final String profile, file, sha256;
        public final int api;

        Hub(String profile, int api, String file, String sha256) {
            this.profile = profile;
            this.api = api;
            this.file = file;
            this.sha256 = sha256;
        }
    }

    public static final class Bad extends Exception {
        private static final long serialVersionUID = 1L;

        Bad(int line, String why) {
            super("line " + line + ": " + why);
        }
    }

    private final Map<String, Profile> profiles;
    private final Map<String, String> kernels;
    private final Map<String, Hub> hubs;

    private KernelProfiles(Map<String, Profile> p, Map<String, String> k, Map<String, Hub> h) {
        profiles = Collections.unmodifiableMap(p);
        kernels = Collections.unmodifiableMap(k);
        hubs = Collections.unmodifiableMap(h);
    }

    public static KernelProfiles parse(String text) throws Bad {
        Map<String, Profile> p = new LinkedHashMap<>();
        Map<String, String> k = new LinkedHashMap<>();
        Map<String, Hub> h = new LinkedHashMap<>();
        List<String[]> later = new ArrayList<>();
        String[] lines = text == null ? new String[0] : text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            if (l.endsWith("\r")) l = l.substring(0, l.length() - 1);
            if (l.isEmpty() || l.startsWith("#")) continue;
            String[] w = l.split("\t", -1);
            int n = i + 1;
            switch (w[0]) {
                case "profile": {
                    if (w.length != 5) throw new Bad(n, "profile needs NAME ARCH STRUCT_MODULE MODULE_LAYOUT");
                    String name = name(w[1], n);
                    if (!"arm64".equals(w[2]) && !"arm32".equals(w[2])) throw new Bad(n, "bad arch " + w[2]);
                    if (!w[3].matches("[1-9][0-9]{1,4}")) throw new Bad(n, "bad struct module size " + w[3]);
                    if (!w[4].matches("[0-9a-f]{8}")) throw new Bad(n, "bad module_layout " + w[4]);
                    if (p.containsKey(name)) throw new Bad(n, "profile twice: " + name);
                    p.put(name, new Profile(name, w[2], Integer.parseInt(w[3]), Long.parseLong(w[4], 16)));
                    break;
                }
                case "kernel":
                    if (w.length != 3) throw new Bad(n, "kernel needs NAME BANNER");
                    name(w[1], n);
                    if (!w[2].startsWith("Linux version ") || !w[2].equals(w[2].trim())) throw new Bad(n, "bad banner");
                    if (k.containsKey(w[2])) throw new Bad(n, "banner twice");
                    k.put(w[2], w[1]);
                    later.add(new String[] {w[1], Integer.toString(n)});
                    break;
                case "hub": {
                    if (w.length != 5) throw new Bad(n, "hub needs NAME API FILE SHA256");
                    String name = name(w[1], n);
                    if (!w[2].matches("[1-9][0-9]?")) throw new Bad(n, "bad hub api " + w[2]);
                    if (!FILE.matcher(w[3]).matches()) throw new Bad(n, "bad hub file " + w[3]);
                    if (!KmodRows.SHA256.matcher(w[4]).matches()) throw new Bad(n, "bad hub sha256");
                    if (h.containsKey(name)) throw new Bad(n, "hub twice: " + name);
                    h.put(name, new Hub(name, Integer.parseInt(w[2]), w[3], w[4]));
                    later.add(new String[] {name, Integer.toString(n)});
                    break;
                }
                default:
                    throw new Bad(n, "unknown row " + w[0]);
            }
        }
        for (String[] r : later) {
            if (!p.containsKey(r[0])) throw new Bad(Integer.parseInt(r[1]), "no profile row for " + r[0]);
        }
        return new KernelProfiles(p, k, h);
    }

    private static String name(String v, int line) throws Bad {
        if (!NAME.matcher(v).matches()) throw new Bad(line, "bad profile name " + v);
        return v;
    }

    /** The profile of a kernel by its /proc/version (trailing blanks and the newline left out), null when no row. */
    public Profile ofBanner(String banner) {
        if (banner == null) return null;
        String name = kernels.get(banner.trim());
        return name == null ? null : profiles.get(name);
    }

    public Profile profile(String name) {
        return profiles.get(name);
    }

    /** The profile's hub, null when the image has none for it. */
    public Hub hub(String profile) {
        return hubs.get(profile);
    }

    public int kernelCount() {
        return kernels.size();
    }
}
