/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;

/**
 * Lumen AirPlay stands under the GPL, and its source is this repository (assets/licenses/SOURCE.txt) with the archives of others that the build takes. So NOTICE names
 * exactly those, and the app carries this NOTICE and the licence.
 */
final class LicenceTest {
    private static final Path ROOT = Path.of(System.getProperty("lumen.root")), APP = ROOT.resolve("apps/airplay");

    @Test void theNoticeNamesEveryArchiveThatTheAppIsMadeOf() throws Exception {
        String notice = Files.readString(APP.resolve("NOTICE"));
        // name, file, size, sha256, content-size, content-sha256, licence, address, purpose
        List<String[]> archives = Files.readAllLines(ROOT.resolve("inputs.lock")).stream().filter(line -> line.startsWith("airplay-")).map(line -> line.split("\t")).toList();
        assertThat(archives).hasSize(4);
        for (String[] row : archives) {
            assertWithMessage(row[0]).that(notice).contains("Source archive: " + row[7] + "\n");
            assertWithMessage(row[0]).that(notice).contains(String.format(Locale.ROOT, "(%,d bytes, sha256 %s)", Long.parseLong(row[2]), row[3]));
        }
    }

    @Test void theAppCarriesTheNoticeAndTheLicence() throws Exception {
        assertThat(Files.readString(APP.resolve("assets/licenses/NOTICE.txt"))).isEqualTo(Files.readString(APP.resolve("NOTICE")));
        assertThat(Files.readString(APP.resolve("assets/licenses/GPL-3.0.txt"))).isEqualTo(Files.readString(APP.resolve("LICENSE")));
    }
}
