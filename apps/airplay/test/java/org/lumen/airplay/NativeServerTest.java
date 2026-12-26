/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The clocks of the native server: the sources that the app is built from, compiled for this computer, with a sender and a network that a simulation plays (test/native). */
final class NativeServerTest {
    private static final Path TREE = Path.of(System.getProperty("lumen.root"));
    private static final Path OWN = TREE.resolve("apps/airplay/test/native"), OTHERS = TREE.resolve("apps/third_party");
    @TempDir Path dir;

    /** Packets that come late, twice or never, and a sender whose play times jump or drift (jni/glue/pcm_timeline.h). */
    @Test void theSoundKeepsItsTime() throws Exception { simulate("timeline_sim"); }

    /** Decoders that need longer for some of the frames (jni/glue/video_pacing.h). */
    @Test void thePictureKeepsItsPace() throws Exception { simulate("pacing_sim"); }

    /** UxPlay learns the clock of the sender, with our patches. */
    @Test void theClockOfTheSender() throws Exception {
        Path uxPlay = OTHERS.resolve("UxPlay/lib"), plist = OTHERS.resolve("libplist/include"), lib = Files.createDirectory(dir.resolve("lib"));
        assumeTrue(Files.exists(uxPlay.resolve("raop_ntp.c")) && Files.isDirectory(plist),
                "no sources of UxPlay and libplist: git submodule update --init --depth 1 apps/third_party/UxPlay apps/third_party/libplist");
        run("cp", "-R", uxPlay + "/.", "" + lib);
        for (Path patch : files(TREE.resolve("apps/airplay/jni/patches/uxplay"), "*.patch"))
            run("patch", "-d", "" + lib, "-p1", "--forward", "--fuzz=0", "--no-backup-if-mismatch", "-s", "-i", "" + patch);
        List<String> compile = new ArrayList<>(List.of("cc", "-std=gnu11", "-O1", "-w", "-I" + lib, "-I" + plist, "-o", "" + dir.resolve("clock"), "" + OWN.resolve("ntp_sync_test.c")));
        for (String source : List.of("raop_ntp", "byteutils", "netutils", "utils", "logger")) compile.add("" + lib.resolve(source + ".c"));
        compile.add("-lpthread");
        run(compile.toArray(new String[0]));
        run("" + dir.resolve("clock"));
    }

    private void simulate(String name) throws Exception {
        run("c++", "-std=c++17", "-O2", "-Wall", "-Wextra", "-Werror", "-o", "" + dir.resolve(name), "" + OWN.resolve(name + ".cpp"));
        run("" + dir.resolve(name), "-q");
    }

    private static TreeSet<Path> files(Path folder, String pattern) throws IOException {
        TreeSet<Path> all = new TreeSet<>();
        try (DirectoryStream<Path> found = Files.newDirectoryStream(folder, pattern)) { found.forEach(all::add); }
        return all;
    }

    private void run(String... command) throws Exception {
        File said = Files.createTempFile(dir, "said", "").toFile();
        int exit = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(said).start().waitFor();
        assertWithMessage("%s ended with %s: %s", String.join(" ", command), exit, Files.readString(said.toPath())).that(exit).isEqualTo(0);
    }
}
