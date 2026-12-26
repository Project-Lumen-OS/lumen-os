// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static com.google.common.truth.Truth.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lumen.projector.hal.StockLibrary.Found;

/** Which library lets the calls of the app go out. */
public final class StockLibraryTest {
    /** The SHA-256 of "abc", as FIPS 180-2 has it. */
    private static final String ABC = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @TempDir File folder;

    private Found found(String content) throws IOException {
        File f = new File(folder, "lib.so");
        Files.writeString(f.toPath(), content);
        return new StockLibrary(f, ABC).found();
    }

    @Test void theLibraryOfTheTableAndAnyOther() throws IOException {
        assertThat(found("abc")).isEqualTo(Found.SAME);
        assertThat(found("abcd")).isEqualTo(Found.OTHER);
        assertThat(found("")).isEqualTo(Found.OTHER);
    }

    /** It proves nothing, and the projector worked without the question. */
    @Test void oneThatCannotBeReadIsNoOther() {
        assertThat(new StockLibrary(new File(folder, "none.so"), ABC).found()).isEqualTo(Found.UNREAD);
        assertThat(new StockLibrary(folder, ABC).found()).isEqualTo(Found.UNREAD);
    }

    @Test void itIsReadOnce() throws IOException {
        File f = new File(folder, "lib.so");
        Files.writeString(f.toPath(), "abc");
        StockLibrary library = new StockLibrary(f, ABC);
        assertThat(library.found()).isEqualTo(Found.SAME);
        Files.writeString(f.toPath(), "abcd");
        assertThat(library.found()).isEqualTo(Found.SAME);
    }
}
