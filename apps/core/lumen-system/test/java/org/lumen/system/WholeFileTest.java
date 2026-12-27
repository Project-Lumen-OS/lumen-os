// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The files that nobody else has: a token that was paid for, a backup, the check of a download. */
final class WholeFileTest {
    private final byte[] old = {1, 2}, fresh = {3, 4, 5};

    @Test
    void aFileIsWhatWasWritten(@TempDir Path dir) throws Exception {
        File f = dir.resolve("a.token").toFile();
        WholeFile.write(f, old);
        WholeFile.write(f, fresh);
        assertThat(Files.readAllBytes(f.toPath())).isEqualTo(fresh);
        assertThat(dir.toFile().list()).asList().containsExactly("a.token");
    }

    /** The new file does not get its name. */
    @Test
    void aFileThatDoesNotGetItsNameIsNoSuccess(@TempDir Path dir) {
        File f = dir.resolve("a.token").toFile();
        assertThat(new File(f, "something").mkdirs()).isTrue();
        assertThrows(IOException.class, () -> WholeFile.write(f, fresh));
        assertThat(dir.toFile().list()).asList().containsExactly("a.token");
    }
}
