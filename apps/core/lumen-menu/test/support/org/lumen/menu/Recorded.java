// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The menu as text, recorded in test/snapshots, so that a change of a profile or of the rules is a difference that somebody reads. A text
 * that is another one now lies in {@link #NEW} afterwards. If it should be so, copy it over the recorded one.
 */
public final class Recorded {
    private static final Path TREE = Path.of(System.getProperty("lumen.gsi")), FILES = TREE.resolve("apps/core/lumen-menu/test/snapshots"),
            NEW = TREE.resolve(System.getProperty("lumen.recorded"));

    private Recorded() {}

    public static void same(String name, String now) {
        Path file = FILES.resolve(name), changed = NEW.resolve(name);
        String was = Files.isRegularFile(file) ? Model.read(file) : "";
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

    /** The names without .txt in a folder of the recorded texts, "" for the menus themselves. */
    public static List<String> names(String folder) {
        try (Stream<Path> all = Files.list(FILES.resolve(folder))) {
            return all.filter(Files::isRegularFile).map(f -> f.getFileName().toString().replace(".txt", "")).sorted().collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The recorded text itself. */
    public static String text(String name) { return Model.read(FILES.resolve(name)); }
}
