// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * What the module needs of every image: the Bluetooth remotes answer the public address of the projector alone. Android calls
 * them from a private one unless a property says no, and then a paired remote is lost after a restart (seen on the Z9X HB).
 * Only the text of the images can say it: Android reads the property long before the module starts.
 */
final class PublicAddressOfTheImagesTest {
    private static final Path TREE = Path.of(System.getProperty("lumen.root"));
    /** A line of an init file, of a property file, or of the edits of one. */
    private static final Pattern PUBLIC = Pattern.compile("(?m)^(\\s*setprop |\\+)?bluetooth\\.core\\.gap\\.le\\.privacy\\.enabled[ =]false$");

    private static boolean says(String path) throws IOException {
        Path file = TREE.resolve(path);
        return path.matches(".+\\.(rc|txt)") && Files.isRegularFile(file) && PUBLIC.matcher(Files.readString(file)).find();
    }

    @Test void theImageOfEveryModelCallsARemoteFromItsPublicAddress() throws IOException {
        List<Path> plans;
        try (Stream<Path> all = Files.list(TREE.resolve("image-plan/layer/plans"))) { plans = all.sorted().collect(Collectors.toList()); }
        assertThat(plans).isNotEmpty();
        for (Path plan : plans) {
            boolean said = false;
            for (String path : Files.readString(plan).split("[\\t\\n,]")) said |= says(path);
            assertWithMessage(plan.getFileName() + ": a file of the image sets the property").that(said).isTrue();
        }
    }
}
