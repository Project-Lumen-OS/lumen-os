// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.open;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/** Install from USB (1.0.1): which files of a stick are offered (root, apks/, lumen-os/, one level deep). */
public final class ApkFilesTest {
    @Test
    public void whatCountsAsAnApp() throws Exception {
        assertWithMessage("plain .apk").that(ApkFiles.candidate("Kodi.apk")).isTrue();
        assertWithMessage("upper-case .APK").that(ApkFiles.candidate("FDROID.APK")).isTrue();
        assertWithMessage("macOS resource fork ._ file").that(ApkFiles.candidate("._Kodi.apk")).isFalse();
        assertWithMessage("hidden file").that(ApkFiles.candidate(".hidden.apk")).isFalse();
        assertWithMessage(".apks bundle (not in 1.0.1)").that(ApkFiles.candidate("bundle.apks")).isFalse();
        assertWithMessage(".xapk").that(ApkFiles.candidate("app.xapk")).isFalse();
        assertWithMessage("bare extension").that(ApkFiles.candidate(".apk")).isFalse();
        assertWithMessage("null").that(ApkFiles.candidate(null)).isFalse();
    }

    @Test
    public void theAppsOfAStick() throws Exception {
        File root = Files.createTempDirectory("usbapks").toFile();
        try {
            put(root, "b.apk", 3);
            put(root, "A.APK", 3);
            put(root, "._b.apk", 3);
            put(root, "empty.apk", 0);
            put(root, "notes.txt", 3);
            put(root, "apks/c.apk", 3);
            put(root, "apks/deeper/d.apk", 3);
            put(root, "lumen-os/e.apk", 3);
            put(root, "other/f.apk", 3);
            new File(root, "dir.apk").mkdirs();
            List<String> got = new ArrayList<>();
            String rp = root.getAbsolutePath() + "/";
            for (File f : ApkFiles.files(root)) got.add(f.getAbsolutePath().substring(rp.length()));
            assertWithMessage("files of a stick").that(String.join(",", got)).isEqualTo("A.APK,b.apk,apks/c.apk,lumen-os/e.apk");
        } finally {
            delete(root);
        }
    }

    private static void put(File root, String rel, int size) throws Exception {
        File f = new File(root, rel);
        f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) {
            o.write(new byte[size]);
        }
    }

    private static void delete(File f) {
        File[] l = f.listFiles();
        if (l != null) for (File c : l) delete(c);
        f.delete();
    }
}
