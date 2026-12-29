// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/**
 * What a system is asked before its table is written. A system that does not come as far as its init cannot be taken back by anything on this projector, so it has
 * to have the same kind of init as the running one, everything by which the running one lives with the vendor and the kernel of the maker, and the way back itself.
 */
final class AreaImage {
    private static final String INIT = "/system/bin/init", PROPS = "/system/product/etc/build.prop", BASE = "/system/build.prop";
    /** the mounts that both stages leave out: a mount of the partition with the system would fail, and the start with it */
    private static final String SKIPPED = "/system/system_ext/etc/init/config/skip_mount.cfg";
    private static final String EARLY = "/system/etc/init/lumen_areas.rc", GATE = "/system/etc/lumen/lumen_ota.sh", CONF = "/system/etc/lumen/ota_gate.conf";
    /** the kind of a program: its class, its byte order and its machine */
    private static final int ELF = 20;

    private final AreaHost d;
    private final File root;

    AreaImage(AreaHost d, String root) { this.d = d; this.root = new File(root); }

    /** null when it may start, else why not */
    String why(AreaOrder o) throws IOException {
        Properties said = props(PROPS), base = props(BASE);
        for (String[] same : new String[][] {{"ro.lumen.build_id", o.build()}, {"ro.lumen.device", d.prop("ro.lumen.device")}})
            if (same[1].isEmpty() || !same[1].equals(said.getProperty(same[0]))) return same[0] + " is " + said.getProperty(same[0]) + ", not " + same[1];
        if (!List.of(said.getProperty("ro.lumen.models", "").split("[ ,]+")).containsAll(List.of(d.prop("ro.lumen.models").split("[ ,]+")))) return "it is for " + said.getProperty("ro.lumen.models");
        if (number(base.getProperty("ro.build.version.sdk")) < number(d.prop("ro.build.version.sdk"))) return "its Android is older: " + base.getProperty("ro.build.version.sdk");
        if (!Arrays.equals(kind(head(file(INIT))), kind(Arrays.copyOf(d.readFile(INIT), ELF)))) return "its init is another kind of program";
        for (String path : needed()) if (!file(path).exists()) return "it has no " + path + ", which the running system needs here";
        if (!text(SKIPPED).lines().anyMatch(("/" + o.spare())::equals)) return "it would mount /" + o.spare() + ", where a system can lie";
        boolean back = text(EARLY).contains("lumen_ota.sh early") && text(GATE).contains("areas_early") && text(CONF).lines().anyMatch("hal=areas"::equals)
                && "1".equals(said.getProperty("ro.lumen.ota.gate"));
        return back ? null : "it cannot take itself back when it does not start";
    }

    /** What the running system has for the vendor and the kernel that stay: the libraries and the rules for the version of the vendor, our module for the kernel. */
    private List<String> needed() throws IOException {
        List<String> out = new ArrayList<>();
        String vndk = "/system/system_ext/apex/com.android.vndk.v" + d.prop("ro.vndk.version"), rules = "/vendor/etc/selinux/plat_sepolicy_vers.txt";
        out.add(vndk);
        out.add(vndk + ".apex");
        if (d.exists(rules)) out.add("/system/etc/selinux/mapping/" + new String(d.readFile(rules), StandardCharsets.US_ASCII).trim() + ".cil");
        String[] modules = d.file("/system/etc/lumen").list((dir, name) -> name.startsWith("lumen_port_") && name.endsWith(".ko"));
        if (modules != null) for (String name : modules) out.add("/system/etc/lumen/" + name);
        out.removeIf(path -> !d.exists(path));
        return out;
    }

    /** Closed at once: the image is unmounted right behind the questions. */
    private static byte[] head(File program) throws IOException {
        try (InputStream in = Files.newInputStream(program.toPath())) {
            return in.readNBytes(ELF);
        }
    }

    private static byte[] kind(byte[] head) throws IOException {
        if (head.length < ELF || head[0] != 0x7f || head[1] != 'E' || head[2] != 'L' || head[3] != 'F') throw new IOException("no program");
        return new byte[] {head[4], head[5], head[18], head[19]};
    }

    private static int number(String said) { return said != null && said.matches("[0-9]{1,4}") ? Integer.parseInt(said) : -1; }

    /** a file of the image, never one that a link leads to outside of it */
    private File file(String path) throws IOException {
        File f = new File(root, path);
        if (!f.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) throw new IOException(path + " leads out of the image");
        return f;
    }

    private String text(String path) throws IOException { return new String(Files.readAllBytes(file(path).toPath()), StandardCharsets.UTF_8); }

    private Properties props(String path) throws IOException {
        Properties p = new Properties();
        for (String line : text(path).split("\n")) {
            int at = line.indexOf('=');
            if (at > 0 && line.charAt(0) != '#') p.setProperty(line.substring(0, at).trim(), line.substring(at + 1).trim());   // init keeps the last one
        }
        return p;
    }
}
