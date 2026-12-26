/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * Lumen AirPlay stands under the GPL, and its source is this repository (assets/licenses/SOURCE.txt). So NOTICE names the commits of the submodules that the app is
 * really made of, and the app carries this NOTICE and the licence.
 */
final class LicenceTest {
    private static final Path APP = Path.of(System.getProperty("lumen.root"), "apps/airplay");

    @Test void theNoticeNamesTheCommitOfEverySubmodule() throws Exception {
        String notice = Files.readString(APP.resolve("NOTICE"));
        // "160000 commit <commit>\tapps/third_party/UxPlay", as git ls-tree says it
        String[] submodules = System.getProperty("airplay.submodules").lines().filter(line -> line.contains(" commit ")).toArray(String[]::new);
        assertThat(submodules).isNotEmpty();
        for (String line : submodules) assertWithMessage(line).that(notice).contains("commit " + line.split(" ")[2].substring(0, 8));
    }

    @Test void theAppCarriesTheNoticeAndTheLicence() throws Exception {
        assertThat(Files.readString(APP.resolve("assets/licenses/NOTICE.txt"))).isEqualTo(Files.readString(APP.resolve("NOTICE")));
        assertThat(Files.readString(APP.resolve("assets/licenses/GPL-3.0.txt"))).isEqualTo(Files.readString(APP.resolve("LICENSE")));
    }
}
