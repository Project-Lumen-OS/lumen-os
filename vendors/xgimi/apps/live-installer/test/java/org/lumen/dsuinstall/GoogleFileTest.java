// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.lumen.areas.Bin;
import org.lumen.areas.Mkfs;

/**
 * Google services of an installed system that keeps them in a file on its data: the root side of the page. Whatever goes wrong with it, the file is whole or it is not there. What the image makes of it
 * at a start is asked in GappsAddonTest of :ota-image. The ext4 is a real one, made by the mke2fs of this computer out of a folder that stands in for its mount.
 */
@ExtendWith(FreshFolder.class)
final class GoogleFileTest {
    private static int nr;
    private final Map<String, byte[]> files = new LinkedHashMap<>(GoogleKit.FILES);
    /** what is in each ext4 that was made, by its digest */
    private final Map<String, Map<String, String>> made = new HashMap<>();
    private GoogleFile.Drive drive = new Mounted();
    private FakeDevice d;
    private Google.Zip zip;

    private final class Mounted implements GoogleFile.Drive {
        private File image, at;
        private long blocks;

        @Override public File open(File image, long blocks) throws IOException {
            this.image = image;
            this.blocks = blocks;
            Files.write(image.toPath(), new byte[1]);
            at = d.f("/mnt/new-" + nr++);
            assertThat(at.mkdirs()).isTrue();
            return at;
        }

        @Override public void close() throws IOException {
            // the apps see the rights of the files as those of the system
            if (new File(at, "MANIFEST").exists()) try (Stream<Path> all = Files.walk(at.toPath())) {
                for (Path p : all.filter(p -> !p.equals(at.toPath())).toList()) assertWithMessage("" + p).that(PosixFilePermissions.toString(Files.getPosixFilePermissions(p))).isEqualTo(Files.isDirectory(p) ? "rwxr-xr-x" : "rw-r--r--");
            }
            // unlinked by a failure: what was mounted goes nowhere
            if (!image.exists()) return;
            byte[] bytes = Mkfs.image(at, (int) (blocks * 4096), "-t", "ext4", "-b", "4096", "-I", "256", "-N", "1024", "-m", "0", "-O", "^has_journal,^resize_inode");
            Files.write(image.toPath(), bytes);
            made.put(Bin.hex(Bin.sha256(bytes)), under(at.toPath()));
        }
    }

    /** An installed Lumen OS, whose image has the list of {@code listed}, and the package with {@code packed} if the page has downloaded it. */
    private void projector(Map<String, byte[]> listed, Map<String, byte[]> packed, boolean downloaded) throws Exception {
        d = new FakeDevice(new File(Installs.folder, "installed-" + nr++));
        byte[] pack = GoogleKit.zip(packed, null);
        String allow = GoogleKit.allow(pack, listed, "https://github.com/MindTheGapps/test/releases/download/x/MindTheGapps-test-arm-ATV.zip");
        put(Google.ALLOW, allow.getBytes(StandardCharsets.US_ASCII));
        put(Google.BOOT_SCRIPT, "#!/system/bin/sh\n".getBytes(StandardCharsets.US_ASCII));
        String[][] props = {{"ro.lumen.gms", "0"}, {Google.PLACE_PROP, Google.IN_DATA}, {"ro.gsid.image_running", "0"}, {GoogleMain.NOW, "none"}};
        for (String[] p : props) d.props.put(p[0], p[1]);
        d.free.put("/data", 2L << 30);
        d.f("/data").mkdirs();
        zip = Google.parseAllow(allow).get(0);
        if (downloaded) {
            put(Google.zipPath(zip), pack);
            put(Google.zipPath(zip) + ".sha256", zip.sha256.getBytes(StandardCharsets.US_ASCII));
        }
    }

    private void projector(boolean downloaded) throws Exception { projector(files, files, downloaded); }

    private void put(String path, byte[] b) throws IOException {
        d.f(path).getParentFile().mkdirs();
        Files.write(d.f(path).toPath(), b);
    }

    private String ask(String word) {
        GoogleMain.run(d, word, drive);
        assertThat(d.prop(GoogleMain.REQUEST)).isEmpty();
        return d.prop(GoogleMain.STATE);
    }

    /** path -> what is in the file, for every file of the add-on, null when it is no ext4 that was made here */
    private Map<String, String> addOn() throws IOException { return made.get(Bin.sha256Of(d.f(GoogleFile.AT))); }

    private static Map<String, String> under(Path at) throws IOException {
        Map<String, String> out = new TreeMap<>();
        try (Stream<Path> all = Files.walk(at)) {
            for (Path p : all.filter(Files::isRegularFile).toList()) out.put(at.relativize(p).toString(), Files.readString(p, StandardCharsets.ISO_8859_1));
        }
        return out;
    }

    private Map<String, String> whole() {
        Map<String, String> want = new TreeMap<>();
        files.forEach((path, bytes) -> want.put(path, new String(bytes, StandardCharsets.ISO_8859_1)));
        want.put("MANIFEST", new String(Google.manifest(zip), StandardCharsets.ISO_8859_1));
        return want;
    }

    private void nothingIsThere(String about) throws IOException {
        for (String path : new String[] {GoogleFile.AT, GoogleFile.AT + ".new", GoogleFile.WHOLE}) assertWithMessage(about + " " + path).that(d.f(path).exists()).isFalse();
        assertWithMessage(about).that(d.prop(GoogleMain.NEXT)).isEmpty();
    }

    @Test
    void thePackageBecomesTheFile() throws Exception {
        projector(true);
        assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
        assertThat(d.prop(GoogleMain.NEXT)).isEqualTo("on");
        assertThat(d.prop(GoogleMain.PCT)).isEqualTo("100");
        assertThat(addOn()).isEqualTo(whole());
        assertThat(d.f(Google.zipPath(zip)).getParentFile().list()).isEmpty();
        assertThat(d.f("/data/lumen").list()).asList().containsExactly("gapps.img", "gapps_state");
        assertThat(d.f(GoogleFile.STATE).list()).asList().containsExactly("whole");
        // nothing but files on the data
        assertThat(d.events).isEmpty();
    }

    /** The page asks first, and downloads only when there is nothing yet. */
    @Test
    void withoutThePackage() throws Exception {
        projector(false);
        assertThat(ask("on")).isEqualTo(GoogleMain.MISSING);
        nothingIsThere("no package");
        put(Google.zipPath(zip), new byte[(int) zip.size]);
        assertThat(ask("on")).isEqualTo(GoogleMain.MISSING);
        nothingIsThere("another package");
    }

    @Test
    void aFileThatIsNotThatOfTheList() throws Exception {
        for (int what = 0; what < 4; what++) {
            Map<String, byte[]> packed = new LinkedHashMap<>(files);
            String path = "product/priv-app/GmsCore/GmsCore.apk";
            byte[] was = files.get(path), other = was.clone();
            other[100] ^= 1;
            if (what == 0) packed.put(path, other);
            else if (what == 1) packed.put(path, Arrays.copyOf(was, was.length + 1));
            else if (what == 2) packed.put(path, Arrays.copyOf(was, was.length - 1));
            else packed.remove(path);
            projector(files, packed, true);
            assertThat(ask("on")).isEqualTo(GoogleMain.FAILED);
            nothingIsThere("fault " + what);
        }
    }

    /** The power goes behind any of the files, or before the file has its name: there is none, and the next try goes through. */
    @Test
    void cutOffAnywhere() throws Exception {
        class Cut extends Error { }
        for (int cut = 0; cut <= files.size(); cut++) {
            projector(true);
            int at = cut;
            int[] n = {0};
            GoogleFile file = new GoogleFile(d, zip, new GoogleFile.Drive() {
                private final GoogleFile.Drive real = new Mounted();

                @Override public File open(File image, long blocks) throws IOException { return real.open(image, blocks); }

                @Override public void close() { throw new Cut(); }
            });
            assertThrows(Cut.class, () -> file.put(d.f(Google.zipPath(zip)), (done, total) -> { if (n[0]++ == at) throw new Cut(); }));
            assertThat(d.f(GoogleFile.AT).exists() || file.isWhole()).isFalse();
            assertThat(d.f(GoogleFile.AT + ".new").exists()).isTrue();
            assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
            assertThat(addOn()).isEqualTo(whole());
            assertThat(d.f("/data/lumen").list()).asList().containsExactly("gapps.img", "gapps_state");
        }
    }

    /** The tools of the image refuse, or the mount does not let go: that is said, and nothing stays that a start would read. */
    @Test
    void aDriveThatFails() throws Exception {
        for (boolean opens : new boolean[] {false, true}) {
            projector(true);
            GoogleFile.Drive real = new Mounted();
            drive = new GoogleFile.Drive() {
                @Override public File open(File image, long blocks) throws IOException {
                    File at = real.open(image, blocks);
                    if (opens) return at;
                    throw new IOException("mke2fs (1)");
                }

                @Override public void close() throws IOException { if (opens) throw new IOException("umount: busy"); }
            };
            assertThat(ask("on")).isEqualTo(GoogleMain.FAILED);
            assertThat(d.f(GoogleFile.AT).exists()).isFalse();
            assertThat(d.prop(GoogleMain.NEXT)).isEmpty();
            drive = real;
            assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
            assertThat(addOn()).isEqualTo(whole());
        }
    }

    /** A file that the reader has refused gives way to a whole one, and so does one of another list: a new version of Lumen OS can have one. */
    @Test
    void aDamagedFileIsReplaced() throws Exception {
        for (int what = 0; what < 4; what++) {
            projector(true);
            ask("on");
            d.props.put(GoogleMain.NOW, "bad:size");
            byte[] other = Files.readAllBytes(d.f(GoogleFile.AT).toPath());
            other[other.length / 2] ^= 1;
            if (what == 0) put(GoogleFile.AT, other);
            else if (what == 1) Files.delete(d.f(GoogleFile.AT).toPath());
            else if (what == 2) Files.delete(d.f(GoogleFile.WHOLE).toPath());
            else {
                files.remove("product/lib/libempty.so");
                byte[] pack = GoogleKit.zip(GoogleKit.FILES, null);
                put(Google.ALLOW, GoogleKit.allow(pack, files, "https://github.com/MindTheGapps/test/releases/download/x/MindTheGapps-test-arm-ATV.zip").getBytes(StandardCharsets.US_ASCII));
                zip = Google.offer(d).zip;
            }
            assertWithMessage("fault " + what).that(ask("on")).isEqualTo(GoogleMain.MISSING);
            assertWithMessage("its space is needed").that(d.f(GoogleFile.AT).exists()).isFalse();
            put(Google.zipPath(zip), GoogleKit.zip(GoogleKit.FILES, null));
            assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
            assertThat(addOn()).isEqualTo(whole());
        }
    }

    /** Three starts did not complete and the reader has turned them off: whoever wants them again needs no download, for the file is right. */
    @Test
    void aWholeFileIsTakenAsItIs() throws Exception {
        projector(true);
        ask("on");
        d.props.put(GoogleMain.NOW, "off");
        put(GoogleFile.OFF, "3 _b build\n".getBytes(StandardCharsets.US_ASCII));
        put(GoogleFile.COUNT, "2 _b\n".getBytes(StandardCharsets.US_ASCII));
        drive = null;
        assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
        assertThat(d.f(GoogleFile.STATE).list()).asList().containsExactly("whole");
    }

    /** The system runs with the file, so nobody touches it: off is a mark, and on takes the mark away again. */
    @Test
    void aFileInUseIsNotTouched() throws Exception {
        projector(true);
        ask("on");
        d.props.put(GoogleMain.NOW, "mounted:6");
        Files.delete(d.f(GoogleFile.WHOLE).toPath());
        drive = null;
        assertThat(ask("off")).isEqualTo(GoogleMain.DONE);
        assertThat(d.prop(GoogleMain.NEXT)).isEqualTo("off");
        assertThat(d.f(GoogleFile.UNWANTED).exists()).isTrue();
        assertThat(addOn()).isEqualTo(whole());
        assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
        assertThat(d.prop(GoogleMain.NEXT)).isEqualTo("on");
        assertThat(d.f(GoogleFile.UNWANTED).exists()).isFalse();
        assertThat(addOn()).isEqualTo(whole());
    }

    /** The download asks for what is needed behind it too, or somebody loads 220 MB and hears only then that there is no room. */
    @Test
    void theDownloadAsksForTheSameSpace() throws Exception {
        projector(false);
        Google.Zip offered = Google.offer(d).zip;
        assertThat(offered.room() - GoogleFile.MARGIN).isEqualTo(files.values().stream().mapToLong(b -> b.length).sum());
        assertThat(Fetch.needs(offered, 0)).isEqualTo(offered.size + offered.room());
        put(Google.zipPath(offered), GoogleKit.zip(files, null));
        d.free.put("/data", offered.room());
        assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
    }

    @Test
    void noSpaceIsSaidWithItsNumbers() throws Exception {
        projector(true);
        d.free.put("/data", 100L << 20);
        assertThat(ask("on")).startsWith(Fetch.SPACE);
        assertThat(CheckText.room(d.prop(GoogleMain.STATE))).asList().containsExactly("257", "100").inOrder();
        nothingIsThere("no space");
    }

    /** A trial, whose data go with the installation, an image that keeps them in a partition, one without a list, and a word that nobody knows. */
    @Test
    void whereThereIsNothingToChoose() throws Exception {
        for (String[] p : new String[][] {{"ro.gsid.image_running", "1"}, {Google.PLACE_PROP, ""}, {"ro.lumen.gms", ""}, {"ro.lumen.gms", "1"}}) {
            projector(true);
            d.props.put(p[0], p[1]);
            for (String word : new String[] {"on", "off"}) assertWithMessage(p[0] + "=" + p[1] + " " + word).that(ask(word)).isEqualTo(GoogleMain.FAILED);
            assertThat(d.f("/data/lumen").exists()).isFalse();
        }
        projector(true);
        assertThat(ask("remove")).isEqualTo(GoogleMain.FAILED);
        assertThat(d.f("/data/lumen").exists()).isFalse();
    }
}
