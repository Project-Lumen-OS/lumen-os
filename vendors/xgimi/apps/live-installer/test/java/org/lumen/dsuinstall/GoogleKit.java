// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.lumen.areas.Bin;

/** Google services for a made-up projector: a small package with the structure of MindTheGapps, and its allow-list. */
final class GoogleKit {
    private GoogleKit() {}

    static final String HB_URL = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x-hb/update-hb-nogms.json";

    /** made-up add-on files (MindTheGapps structure: members under system/) */
    static final Map<String, byte[]> FILES = new LinkedHashMap<>();
    static {
        FILES.put("product/app/GoogleTTS/GoogleTTS.apk", bytes(9000, 1));
        FILES.put("product/priv-app/GmsCore/GmsCore.apk", bytes(20000, 2));
        FILES.put("product/etc/permissions/privapp-permissions-google-p.xml", bytes(700, 3));
        FILES.put("system_ext/priv-app/GoogleServicesFramework/GoogleServicesFramework.apk", bytes(5000, 4));
        FILES.put("system/etc/permissions/com.google.android.maps.xml", bytes(300, 5));
        FILES.put("product/lib/libempty.so", new byte[0]);
    }

    static byte[] bytes(int n, int seed) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) (i * 31 + seed * 7);
        return b;
    }

    static byte[] zip(Map<String, byte[]> files, String extra) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                z.putNextEntry(entry("system/" + e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
            if (extra != null) { z.putNextEntry(entry(extra)); z.write(1); z.closeEntry(); }
        }
        return bo.toByteArray();
    }

    /** Of one day: a package that is made twice has the same bytes, also when a second of the clock went by between. */
    private static ZipEntry entry(String name) {
        ZipEntry e = new ZipEntry(name);
        e.setTimeLocal(LocalDateTime.of(2026, 1, 1, 0, 0));
        return e;
    }

    static String allow(byte[] zip, Map<String, byte[]> files, String url) {
        StringBuilder b = new StringBuilder("# test Google allow-list\n");
        b.append("zip=").append(Bin.hex(Bin.sha256(zip))).append(" MindTheGapps-test-arm-ATV.zip size=").append(zip.length)
                .append(" part=536870912 gmsversion=14_test url=").append(url).append('\n');
        for (Map.Entry<String, byte[]> e : files.entrySet())
            b.append(Bin.hex(Bin.sha256(e.getValue()))).append(' ').append(e.getValue().length).append(' ').append(e.getKey()).append('\n');
        return b.toString();
    }

    /** The fake HB as a no-Google image with the add-on support and its manifest URL; the zip downloaded when dl. */
    static Google.Zip kit(Scenario s, boolean dl) throws Exception {
        byte[] z = zip(FILES, null);
        String al = allow(z, FILES, "https://github.com/MindTheGapps/test/releases/download/x/MindTheGapps-test-arm-ATV.zip");
        s.put(Google.ALLOW, al.getBytes(StandardCharsets.US_ASCII));
        s.put(Google.BOOT_SCRIPT, "#!/system/bin/sh\n".getBytes(StandardCharsets.US_ASCII));
        s.d.props.put("ro.lumen.gms", "0");
        s.d.props.put("ro.lumen.ota.manifest_url", HB_URL);
        Google.Zip gz = Google.parseAllow(al).get(0);
        if (dl) s.put(Google.zipPath(gz), z);
        return gz;
    }

    /** the same for a Z9X or an X50, and the user has said yes */
    static void yes(Scenario s) throws Exception {
        byte[] z = zip(FILES, null);
        String al = allow(z, FILES, "https://github.com/MindTheGapps/14.0.0-arm64-ATV/releases/download/x/MindTheGapps-test-arm64-ATV.zip");
        s.put(Google.ALLOW, al.getBytes(StandardCharsets.US_ASCII));
        s.put(Google.BOOT_SCRIPT, "#!/system/bin/sh\n".getBytes(StandardCharsets.US_ASCII));
        s.put(Google.zipPath(Google.parseAllow(al).get(0)), z);
        s.d.props.put(Google.PROP, "on");
    }

    static String build(Erofs.Layout L, File zf, File out) throws IOException {
        try (ZipFile zip = new ZipFile(zf)) {
            return Erofs.build(L, m -> {
                ZipEntry e = zip.getEntry(m);
                return e == null ? null : zip.getInputStream(e);
            }, out, null);
        }
    }
}
