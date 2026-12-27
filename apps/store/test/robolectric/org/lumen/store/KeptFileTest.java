// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** The files of the Store that nobody else has: the token of an app that was paid for, and the catalog for a day without a network. */
@RunWith(RobolectricTestRunner.class)
public final class KeptFileTest {
    private final byte[] old = {1, 2}, fresh = {3, 4, 5};

    @Test public void aFileIsWhatWasWritten() throws Exception {
        File f = new File(Files.createTempDirectory("store").toFile(), "a.token");
        Engine.write(f, old);
        Engine.write(f, fresh);
        assertThat(Files.readAllBytes(f.toPath())).isEqualTo(fresh);
    }

    /** The new file does not get its name. Android's own writer keeps quiet about that. */
    @Test public void aFileThatDoesNotGetItsNameIsNoSuccess() throws Exception {
        File f = new File(Files.createTempDirectory("store").toFile(), "a.token");
        assertThat(new File(f, "something").mkdirs()).isTrue();
        assertThrows(IOException.class, () -> Engine.write(f, fresh));
    }
}
