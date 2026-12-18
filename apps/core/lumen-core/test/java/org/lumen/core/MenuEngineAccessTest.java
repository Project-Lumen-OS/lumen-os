// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Core reaches the menu engine through CoreHolder.engine only (MenuThread: the menu is built on first use and it is the
 * main thread's alone). The engine supplier LumenCore.start hands over builds the menu when it is asked, so any other
 * read of it runs that build on the caller's thread: a module's first OP_CAPS lists the limits of the stereo and the
 * colorspace capabilities, whose units asked it on the module's binder thread, so two modules starting together built
 * the menu twice next to the main thread's own menu work and a build died in the rows of the Store modules
 * (ConcurrentModificationException in ModuleMenu.Rows; their menu rows were missing until the next start, on every
 * family: RS30 Pro Flagship with its default-on modules, a user report before it). The first fix covered Core's own
 * operations and the control capability; this holds the rest, for good.
 */
public final class MenuEngineAccessTest {
    private static final String ANDROID_SIDE = "apps/core/lumen-core/src/org/lumen/core/android";
    /** The one write of the supplier: LumenCore.start hands it over. */
    private static final Pattern HAND_OVER = Pattern.compile("CoreHolder\\.projector\\s*=(?!=)");

    private static Path dir() {
        return Paths.get(System.getProperty("lumen.gsi")).resolve(ANDROID_SIDE);     // lumen.readsTree in test/build.gradle.kts
    }

    private static String read(Path f) throws IOException {
        return new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
    }

    @Test void onlyCoreHolderReadsTheEngineSupplier() throws IOException {
        List<String> reads = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir(), "*.java")) {
            for (Path f : files) {
                String name = f.getFileName().toString();
                seen.add(name);
                if (name.equals("CoreHolder.java")) continue;
                String code = HAND_OVER.matcher(read(f)).replaceAll("");
                if (code.contains("CoreHolder.projector")) reads.add(name);
            }
        }
        assertThat(seen).containsAtLeast("CoreHolder.java", "LumenCore.java", "StereoCaps.java", "ColorSpaceCaps.java");
        assertThat(reads).isEmpty();
    }

    @Test void theSupplierIsOnlyCalledOnTheMenuThread() throws IOException {
        String holder = read(dir().resolve("CoreHolder.java"));
        assertThat(holder).contains("return p == null ? null : MENU.get(p);");
        assertThat(holder).doesNotContain("projector.get()");
        assertThat(holder).doesNotContain("p.get()");
    }

    @Test void theCapabilityUnitsAskThroughTheEngineGetter() throws IOException {
        for (String unit : new String[] {"StereoCaps.java", "ColorSpaceCaps.java"}) {
            String s = read(dir().resolve(unit));
            assertThat(s).contains("CoreHolder.engine()");
        }
    }
}
