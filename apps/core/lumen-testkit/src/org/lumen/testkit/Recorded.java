// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Texts that are kept in a folder of the tree beside the tests, so that a change of what the app shows or does is a difference that somebody
 * reads. A text that is another one now lies in {@code build/gradle/<module>/recorded} afterwards. If it should be so, copy it over the
 * recorded one. The test task reads the folder ({@code lumen.readsTree}) and says with the property lumen.recorded where the new texts go.
 */
public final class Recorded {
    private static final Path TREE = Path.of(System.getProperty("lumen.root")), NEW = TREE.resolve(System.getProperty("lumen.recorded"));
    private final Path files;

    /** {@code folder} from the root of the tree. */
    public Recorded(String folder) { files = TREE.resolve(folder); }

    public void same(String name, String now) {
        Path file = files.resolve(name), changed = NEW.resolve(name);
        String was = Files.isRegularFile(file) ? read(file) : "";
        try {
            Files.deleteIfExists(changed);
            if (!was.equals(now)) {
                Files.createDirectories(changed.getParent());
                Files.writeString(changed, now);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        assertWithMessage("%s; the new text is %s", file, changed).that(now).isEqualTo(was);
    }

    /** The names without .txt in a folder of the recorded texts, "" for the texts themselves. */
    public List<String> names(String folder) {
        try (Stream<Path> all = Files.list(files.resolve(folder))) {
            return all.filter(Files::isRegularFile).map(f -> f.getFileName().toString().replace(".txt", "")).sorted().collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The recorded text itself. */
    public String text(String name) { return read(files.resolve(name)); }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
