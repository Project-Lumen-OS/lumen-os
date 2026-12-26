// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.irislight;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The step of the boot that copies the laser tables of a unit to where the app may read them (image/lumen_wbtable.sh), as root over a made-up
 * projector. It never writes to the vendor, and a copy that is not whole does not say that it is.
 */
public final class LaserTableCopyTest {
    private static final Path SCRIPT = Path.of(System.getProperty("lumen.root"), "vendors/xgimi/hal/mt9681-aidl/image/lumen_wbtable.sh");
    private static final String MODEL = "ro.boot.xgimi.modelname", OTHER_LENS = "wbElecsEN_LENS_FIVE_SEG_iris0LvL0.json";
    private static final int MOST = 200;

    @TempDir Path root;
    private Path tables, config, out;

    @BeforeEach
    void aUnit() throws IOException {
        tables = Files.createDirectories(root.resolve("mnt/vendor/xgimisps/whitebalance"));
        config = root.resolve("mnt/vendor/xgimiconfig/G0111");
        out = root.resolve("dev/lumen_wb");
        aperture(config);
        Path made = LaserTables.unit(Files.createDirectories(root.resolve("made")), 8, 7).toPath();
        for (String zoom : LaserTables.ZOOMS) for (int iris : new int[] {IrisLight.F5_5, IrisLight.F7}) Files.move(made.resolve(LaserTables.name(zoom, iris)), tables.resolve(LaserTables.name(zoom, iris)));
        Files.writeString(tables.resolve(OTHER_LENS), "{}");
        Files.writeString(tables.resolve("wbSamples.json"), "{}");
        Path getprop = Files.createDirectories(root.resolve("bin")).resolve("getprop");
        Files.writeString(getprop, "#!/bin/sh\ncat \"$LUMEN_WB_ROOT/props/$1\" 2>/dev/null\n");
        Files.setPosixFilePermissions(getprop, PosixFilePermissions.fromString("rwxr-xr-x"));
        model("G0111");
    }

    private void aperture(Path config) throws IOException { LaserTables.aperture(Files.createDirectories(config.resolve("aperture"))); }

    private void model(String name) throws IOException { Files.writeString(Files.createDirectories(root.resolve("props")).resolve(MODEL), name); }

    private void boot() throws Exception {
        ProcessBuilder b = new ProcessBuilder("sh", SCRIPT.toString()).redirectErrorStream(true);
        b.environment().put("LUMEN_WB_ROOT", root.toString());
        b.environment().merge("PATH", root.resolve("bin").toString(), (path, bin) -> bin + ":" + path);
        Process p = b.start();
        String said = new String(p.getInputStream().readAllBytes(), UTF_8);
        assertWithMessage(said).that(p.waitFor()).isEqualTo(0);
    }

    private static Map<String, String> files(Path dir) throws IOException {
        Map<String, String> all = new TreeMap<>();
        if (!Files.isDirectory(dir)) return all;
        try (Stream<Path> tree = Files.walk(dir)) {
            for (Path f : (Iterable<Path>) tree.filter(Files::isRegularFile)::iterator) all.put(dir.relativize(f).toString(), Files.readString(f));
        }
        return all;
    }

    private static String mode(Path f) throws IOException { return PosixFilePermissions.toString(Files.getPosixFilePermissions(f)); }

    private void isNone(String why) throws Exception {
        boot();
        assertWithMessage(why).that(files(out)).doesNotContainKey(UnitLaserTables.DONE);
        assertWithMessage(why).that(UnitLaserTables.read(out.toFile())).isNull();
    }

    @Test
    void theAppReadsTheTablesOfTheUnit() throws Exception {
        Map<String, String> vendor = files(root.resolve("mnt"));
        boot();
        UnitLaserTables read = UnitLaserTables.read(out.toFile());
        assertThat(IrisLight.cap(read.at(IrisLight.F5_5))).isEqualTo(8);
        assertThat(IrisLight.cap(read.at(IrisLight.F7))).isEqualTo(7);
        Map<String, String> copies = files(out);
        assertThat(copies.remove(UnitLaserTables.DONE)).isEqualTo("ok\n");
        assertThat(copies.remove(UnitLaserTables.APERTURE)).isEqualTo(Files.readString(config.resolve("aperture/aperture.ini")));
        assertWithMessage("the tables of its lens and no other file").that(copies).hasSize(2 * LaserTables.ZOOMS.length);
        copies.forEach((name, text) -> assertWithMessage(name).that(text).isEqualTo(vendor.get("vendor/xgimisps/whitebalance/" + name)));
        assertWithMessage("the files of the vendor").that(files(root.resolve("mnt"))).isEqualTo(vendor);
        assertThat(mode(out)).isEqualTo("rwxr-x---");
        for (String name : files(out).keySet()) assertWithMessage(name).that(mode(out.resolve(name))).isEqualTo("rw-r-----");
    }

    /** With it the app sees that an update replaces a current, and keeps the lock. */
    @Test
    void theCurrentsOfAnUpdateComeAlong() throws Exception {
        Path ota = Files.createDirectories(config.resolve("whitebalance")).resolve(UnitLaserTables.OTA);
        Files.writeString(ota, "[{\"key\": \"EN_LENS_THREE_SEG+EN_LUMENS_MOVIE\"}]");
        boot();
        assertThat(files(out)).containsKey(UnitLaserTables.DONE);
        assertThat(files(out).get(UnitLaserTables.OTA)).isEqualTo(Files.readString(ota));
        assertThat(UnitLaserTables.read(out.toFile())).isNull();
    }

    @Test
    void theCopyOfAnEarlierRunIsGone() throws Exception {
        boot();
        Files.writeString(out.resolve("wbElecsEN_LENS_THREE_SEG_old.json"), "{}");
        boot();
        assertThat(files(out)).doesNotContainKey("wbElecsEN_LENS_THREE_SEG_old.json");
        Files.delete(config.resolve("aperture/aperture.ini"));
        isNone("without the aperture");
    }

    /** The name goes into a path, and the step runs as root. */
    @Test
    void aNameThatIsNoModelReachesNoFolder() throws Exception {
        for (String name : new String[] {"", "../G0111", "g0111", "G0111 x", "G0111/../G0111", "."}) {
            aperture(root.resolve("mnt/vendor/xgimiconfig").resolve(name.isEmpty() ? "." : name));
            model(name);
            isNone("'" + name + "'");
        }
    }

    @Test
    void oneTableThatCannotBeTakenIsNoCopy() throws Exception {
        Path one = tables.resolve(LaserTables.name("0", IrisLight.F7));
        String good = Files.readString(one);
        Files.delete(one);
        Files.createSymbolicLink(one, root.resolve("props").resolve(MODEL));
        isNone("a link");
        Files.delete(one);
        Files.writeString(one, good);
        Path big = tables.resolve("wbElecsEN_LENS_THREE_SEG_big.json");
        Files.writeString(big, "x".repeat((1 << 20) + 1));
        isNone("more than a megabyte");
        Files.writeString(big, "x".repeat(1 << 20));
        boot();
        assertThat(files(out)).containsKey(UnitLaserTables.DONE);
    }

    @Test
    void noTablesAndFarTooManyAreNoCopy() throws Exception {
        for (int i = 2 * LaserTables.ZOOMS.length; i < MOST; i++) Files.writeString(tables.resolve("wbElecsEN_LENS_THREE_SEG_" + i + ".json"), "{}");
        boot();
        assertThat(files(out)).containsKey(UnitLaserTables.DONE);
        Files.writeString(tables.resolve("wbElecsEN_LENS_THREE_SEG_more.json"), "{}");
        isNone("one more than there can be");
        try (Stream<Path> all = Files.list(tables)) {
            for (Path f : (Iterable<Path>) all::iterator) if (!f.endsWith(OTHER_LENS)) Files.delete(f);
        }
        isNone("only another lens");
    }
}
