// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.about;

import android.os.SystemProperties;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

/** XgimiFacts of the running projector: its properties and its own config file, read only. */
public final class UnitFacts {
    private static final int MAX_INI = 64 * 1024;

    private UnitFacts() {}

    /** without the HAL line and the controller table (the Back to the XGIMI system screen needs neither) */
    public static XgimiFacts read() {
        return read(() -> null, null);
    }

    /** dlpImage: the light engine line of the projector HAL, null when it cannot be read; dlpParts: the text of the
     *  module's controller table (DlpParts.TABLE), null when the app has none */
    static XgimiFacts read(Supplier<String> dlpImage, String dlpParts) {
        return XgimiFacts.read(p -> SystemProperties.get(p, ""), UnitFacts::text, "", dlpImage,
                code -> DlpParts.of(dlpParts, code));
    }

    /** the text of a small file, null when it cannot be read */
    static String text(String path) {
        File f = new File(path);
        if (!f.isFile() || f.length() > MAX_INI) return null;
        try (InputStream in = new FileInputStream(f)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException | SecurityException e) {
            return null;
        }
    }
}
