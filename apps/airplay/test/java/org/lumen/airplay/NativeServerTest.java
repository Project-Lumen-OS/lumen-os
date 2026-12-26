/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The native server of the app, compiled for this computer out of the same sources and patches (test/native). A simulation plays the sender and the network. What reads
 * the bytes of a sender is compiled with the sanitizers, so a read behind their end is a failure too.
 */
final class NativeServerTest {
    private static final Path OWN = Path.of(System.getProperty("lumen.root"), "apps/airplay"), TESTS = OWN.resolve("test/native"), GLUE = OWN.resolve("jni/glue");
    private static final Path UX_PLAY = others("UxPlay"), PLIST = others("libplist"), CRYPTO = others("boringssl"), ALAC = others("alac");
    /** Without the reads at odd addresses, which both processors of a projector can do. */
    private static final List<String> SANITIZED = List.of("-g", "-fsanitize=address,undefined", "-fno-sanitize=alignment", "-fno-sanitize-recover=undefined");
    private static final List<String> LIST_WORDS = List.of("-D_GNU_SOURCE", "-DHAVE_STRNDUP", "-DHAVE_MEMMEM", "-DHAVE_STRPTIME", "-DHAVE_TM_TM_GMTOFF", "-DHAVE_TM_TM_ZONE", "-DHAVE_LOCALTIME_R",
            "-DPACKAGE_VERSION=\"2.8.0\"");
    /** For the tests with host/check.h. */
    private static final String MOVED_CLOCK = "-Wl,--wrap=clock_gettime";
    @TempDir static Path built;
    @TempDir Path dir;
    private static Path lib, server;
    private static List<String> words;

    /** The library as jni/Android.mk makes it. What it takes of UxPlay and libplist, and in which order, does not matter here. */
    @BeforeAll static void compile() throws Exception {
        lib = patched(UX_PLAY.resolve("lib"), "uxplay");
        words = List.of("-std=gnu11", "-O1", "-w", "-DNDEBUG", "-DPLIST_210", "-DPLIST_230", "-DNOHOLD", "-D_GNU_SOURCE", "-I" + lib, "-I" + lib.resolve("llhttp"), "-I" + lib.resolve("playfair"),
                "-I" + PLIST.resolve("include"), "-I" + CRYPTO.resolve("include"), "-I" + GLUE, "-I" + TESTS.resolve("host"));
        List<List<String>> all = new ArrayList<>();
        for (Path folder : List.of(lib, lib.resolve("llhttp"), lib.resolve("playfair"))) for (Path source : files(folder, "*.c")) all.add(cc(source, SANITIZED, words));
        all.add(cc(GLUE.resolve("dnssd_nsd.c"), SANITIZED, words));
        List<String> list = List.of("-std=gnu11", "-O1", "-w", "-I" + PLIST.resolve("include"), "-I" + PLIST.resolve("src"), "-I" + PLIST.resolve("libcnary/include"));
        for (Path source : files(PLIST.resolve("src"), "*.c")) all.add(cc(source, SANITIZED, LIST_WORDS, list));
        for (String source : List.of("node.c", "node_list.c")) all.add(cc(PLIST.resolve("libcnary").resolve(source), SANITIZED, LIST_WORDS, list));
        // The cryptography is no part of what is asked. Without its assembler, and as the app has it otherwise.
        for (String source : cryptography()) all.add(command("c++", "-c", "" + CRYPTO.resolve(source), "-o", object(source), "-std=c++17", "-O1", "-w", "-DBORINGSSL_IMPLEMENTATION", "-DOPENSSL_SMALL",
                "-DOPENSSL_NO_ASM", "-I" + CRYPTO.resolve("include")));
        atOnce(all);
        server = built.resolve("server.a");
        List<String> pack = new ArrayList<>(List.of("ar", "rcs", "" + server));
        for (Path object : files(built, "*.o")) pack.add("" + object);
        run(pack);
    }

    /** Who may pair, what somebody may do before that, and whether any request ends the server. */
    @Test void aSenderInTheNetwork() throws Exception { overTheServer("server_test", MOVED_CLOCK); }

    /** Packets of the sound that come late, twice or never (jni/patches/uxplay/z9x-0010 and 0011). */
    @Test void thePacketsOfTheSound() throws Exception { overTheServer("audio_buffer_test", MOVED_CLOCK); }

    @Test void thePlaylistsOfAVideo() throws Exception { overTheServer("playlist_test", MOVED_CLOCK); }

    /** UxPlay learns the clock of the sender, with our patches. */
    @Test void theClockOfTheSender() throws Exception { overTheServer("ntp_sync_test"); }

    /** Packets of Apple Lossless that no encoder has made. */
    @Test void theDecoderOfTheSound() throws Exception {
        Path codec = patched(ALAC.resolve("codec"), "alac"), test = dir.resolve("alac_test");
        List<String> compile = new ArrayList<>(command("c++", "-std=c++17", "-O1", "-w", "-DTARGET_RT_LITTLE_ENDIAN=1", "-I" + codec, "-o", "" + test, "" + TESTS.resolve("alac_test.cpp"), "" + codec.resolve("ALACDecoder.cpp")));
        compile.addAll(SANITIZED);
        // In C they have other names than in C++.
        for (String source : List.of("ALACBitUtilities", "ag_dec", "dp_dec", "matrix_dec", "EndianPortable")) {
            run(command("cc", "-c", "" + codec.resolve(source + ".c"), "-o", "" + dir.resolve(source + ".o"), "-O1", "-w", "-g", "-fsanitize=address", "-DTARGET_RT_LITTLE_ENDIAN=1", "-I" + codec));
            compile.add("" + dir.resolve(source + ".o"));
        }
        run(compile);
        run(List.of("" + test));
    }

    /** Packets that come late, twice or never, and a sender whose play times jump or drift (jni/glue/pcm_timeline.h). */
    @Test void theSoundKeepsItsTime() throws Exception { simulate("timeline_sim"); }

    /** Decoders that need longer for some of the frames (jni/glue/video_pacing.h). */
    @Test void thePictureKeepsItsPace() throws Exception { simulate("pacing_sim"); }

    private void overTheServer(String name, String... link) throws Exception {
        String object = "" + dir.resolve(name + ".o"), test = "" + dir.resolve(name);
        List<String> compile = new ArrayList<>(command("cc", "-c", "" + TESTS.resolve(name + ".c"), "-o", object));
        compile.addAll(SANITIZED);
        compile.addAll(words);
        run(compile);
        List<String> program = new ArrayList<>(command("c++", "-fsanitize=address,undefined", "-o", test, object, "" + server, "-lpthread", "-lm"));
        program.addAll(Arrays.asList(link));
        run(program);
        run(List.of(test));
    }

    private void simulate(String name) throws Exception {
        run(command("c++", "-std=c++17", "-O2", "-Wall", "-Wextra", "-Werror", "-o", "" + dir.resolve(name), "" + TESTS.resolve(name + ".cpp")));
        run(command("" + dir.resolve(name), "-q"));
    }

    /** The projects that the app is compiled of, as the build has unpacked them. */
    private static Path others(String name) { return Path.of(System.getProperty("airplay." + name)); }

    /** A copy of [from] with the patches of jni/patches/[name], in the order of their names as build_native.sh applies them. */
    private static Path patched(Path from, String name) throws Exception {
        Path to = built.resolve(name);
        if (Files.isDirectory(to)) return to;
        Files.createDirectory(to);
        run(command("cp", "-R", from + "/.", "" + to));
        for (Path patch : files(OWN.resolve("jni/patches").resolve(name), "*.patch"))
            run(command("patch", "-d", "" + to, "-p1", "--forward", "--fuzz=0", "--no-backup-if-mismatch", "-s", "-i", "" + patch));
        return to;
    }

    /** The files of libcrypto by the list of BoringSSL itself, gen/sources.mk, that jni/Android.mk reads too. */
    private static List<String> cryptography() throws IOException {
        List<String> sources = new ArrayList<>();
        Matcher list = Pattern.compile("(?m)^boringssl_(?:bcm|crypto)_sources := \\\\\n((?:.+\\\\\n)*.+)$").matcher(Files.readString(CRYPTO.resolve("gen/sources.mk")));
        while (list.find()) for (String word : list.group(1).split("[\\s\\\\]+")) if (!word.isEmpty()) sources.add(word);
        assertWithMessage("the sources of BoringSSL").that(sources.size()).isGreaterThan(200);
        return sources;
    }

    @SafeVarargs private static List<String> cc(Path source, List<String>... more) {
        List<String> all = new ArrayList<>(List.of("cc", "-c", "" + source, "-o", object("" + source)));
        for (List<String> some : more) all.addAll(some);
        return all;
    }

    /** Two projects have a file of one name, so the whole path is in the name of the object. */
    private static String object(String source) { return "" + built.resolve(source.replaceAll("[^A-Za-z0-9]", "_") + ".o"); }

    private static void atOnce(List<List<String>> commands) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(Math.min(8, Runtime.getRuntime().availableProcessors()));
        try {
            List<Future<Void>> jobs = new ArrayList<>();
            for (List<String> command : commands) jobs.add(workers.submit(() -> { run(command); return null; }));
            for (Future<Void> job : jobs) job.get();
        } finally {
            workers.shutdownNow();
        }
    }

    private static TreeSet<Path> files(Path folder, String pattern) throws IOException {
        TreeSet<Path> all = new TreeSet<>();
        try (DirectoryStream<Path> found = Files.newDirectoryStream(folder, pattern)) { found.forEach(all::add); }
        return all;
    }

    private static List<String> command(String... words) { return Arrays.asList(words); }

    private static void run(List<String> command) throws Exception {
        File said = Files.createTempFile(built, "said", "").toFile();
        ProcessBuilder program = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(said);
        // UxPlay keeps some of its memory to its end. That is another question.
        program.environment().put("ASAN_OPTIONS", "detect_leaks=0");
        int exit = program.start().waitFor();
        assertWithMessage("%s ended with %s: %s", String.join(" ", command), exit, Files.readString(said.toPath())).that(exit).isEqualTo(0);
    }
}
