// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Room: what is free, and what the file that is replaced gives back. */
public final class RoomTest {
    @TempDir Path folder;

    @AfterEach
    public void theProjectorAgain() { Room.free = File::getUsableSpace; }

    @Test
    public void aFileThatFitsToTheLastByteIsTaken() throws Exception {
        File to = folder.resolve("dl-3.apk").toFile();
        Room.free = at -> at.equals(folder.toFile()) ? 4096 : 0;
        Room.need(to, 4096);
        Room.None none = assertThrows(Room.None.class, () -> Room.need(to, 4097));
        assertThat(none).hasMessageThat().isEqualTo("dl-3.apk needs 4097 bytes, 4096 are free");
    }

    @Test
    public void theFileUnderThisNameMakesRoom() throws Exception {
        File to = folder.resolve("dl-3.apk").toFile();
        Files.write(to.toPath(), new byte[100]);
        Room.free = at -> 4000;
        Room.need(to, 4100);
        assertThrows(Room.None.class, () -> Room.need(to, 4101));
    }
}
