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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Google services of an installed system that keeps them in a folder on its data: the root side of the page. Whatever goes wrong with it, the folder is whole or it is not there. What the image makes of it
 * at a start is asked in GappsAddonTest of :ota-image.
 */
@ExtendWith(FreshFolder.class)
final class GoogleFolderTest {
    private static int nr;
    private final Map<String, byte[]> files = new LinkedHashMap<>(GoogleKit.FILES);
    private final List<String> labelled = new java.util.ArrayList<>();
    private GoogleFolder.Labels labels = labelled::add;
    private FakeDevice d;
    private Google.Zip zip;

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
        GoogleMain.run(d, word, labels);
        assertThat(d.prop(GoogleMain.REQUEST)).isEmpty();
        return d.prop(GoogleMain.STATE);
    }

    /** path -> what is in the file, for every file of a folder */
    private Map<String, String> under(String folder) throws IOException {
        Path at = d.f(folder).toPath();
        Map<String, String> out = new TreeMap<>();
        if (!Files.exists(at)) return out;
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
        assertWithMessage(about).that(d.f(GoogleFolder.AT).exists()).isFalse();
        assertWithMessage(about).that(d.prop(GoogleMain.NEXT)).isEmpty();
    }

    @Test
    void thePackageBecomesTheFolder() throws Exception {
        projector(true);
        assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
        assertThat(d.prop(GoogleMain.NEXT)).isEqualTo("on");
        assertThat(d.prop(GoogleMain.PCT)).isEqualTo("100");
        assertThat(under(GoogleFolder.AT)).isEqualTo(whole());
        assertThat(labelled).containsExactly(d.f(GoogleFolder.AT + ".new").getPath());
        // the apps see the rights of the folder as those of the system
        try (Stream<Path> all = Files.walk(d.f(GoogleFolder.AT).toPath())) {
            for (Path p : all.toList()) assertWithMessage("" + p).that(PosixFilePermissions.toString(Files.getPosixFilePermissions(p))).isAnyOf("rw-r--r--", "rwxr-xr-x");
        }
        assertThat(d.f(Google.zipPath(zip)).getParentFile().list()).isEmpty();
        assertThat(d.f("/data/lumen").list()).asList().containsExactly("gapps");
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
            assertThat(d.f(GoogleFolder.AT + ".new").exists()).isFalse();
        }
    }

    /** The power goes behind any of the files, or before the folder has its name: there is no folder, and the next try goes through. */
    @Test
    void cutOffAnywhere() throws Exception {
        class Cut extends Error { }
        for (int cut = 0; cut <= files.size(); cut++) {
            projector(true);
            int at = cut;
            int[] n = {0};
            GoogleFolder folder = new GoogleFolder(d, zip, path -> { throw new Cut(); });
            assertThrows(Cut.class, () -> folder.put(d.f(Google.zipPath(zip)), (done, total) -> { if (n[0]++ == at) throw new Cut(); }));
            nothingIsThere("behind file " + cut);
            assertThat(under(GoogleFolder.AT + ".new")).isNotEmpty();
            assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
            assertThat(under(GoogleFolder.AT)).isEqualTo(whole());
            assertThat(d.f("/data/lumen").list()).asList().containsExactly("gapps");
        }
    }

    /** A folder that the reader has refused gives way to a whole one. */
    @Test
    void aDamagedFolderIsReplaced() throws Exception {
        for (int what = 0; what < 4; what++) {
            projector(true);
            ask("on");
            d.props.put(GoogleMain.NOW, "bad:size");
            String path = GoogleFolder.AT + "/product/app/GoogleTTS/GoogleTTS.apk";
            byte[] other = files.get("product/app/GoogleTTS/GoogleTTS.apk").clone();
            other[5] ^= 1;
            if (what == 0) put(path, other);
            else if (what == 1) Files.delete(d.f(path).toPath());
            else if (what == 2) put(GoogleFolder.AT + "/product/more", new byte[1]);
            else put(GoogleFolder.AT + "/MANIFEST", new byte[1]);
            assertWithMessage("fault " + what).that(ask("on")).isEqualTo(GoogleMain.MISSING);
            put(Google.zipPath(zip), GoogleKit.zip(files, null));
            assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
            assertThat(under(GoogleFolder.AT)).isEqualTo(whole());
            assertThat(d.f("/data/lumen").list()).asList().containsExactly("gapps");
        }
    }

    /** Three starts did not complete and the reader has turned them off: whoever wants them again needs no download, for every file is right. */
    @Test
    void aWholeFolderIsTakenAsItIs() throws Exception {
        projector(true);
        ask("on");
        d.props.put(GoogleMain.NOW, "off");
        put(GoogleFolder.OFF, "3 _b build\n".getBytes(StandardCharsets.US_ASCII));
        put(GoogleFolder.COUNT, "2 _b\n".getBytes(StandardCharsets.US_ASCII));
        labels = path -> { throw new IOException("nothing is written"); };
        assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
        assertThat(d.f(GoogleFolder.STATE).list()).isEmpty();
    }

    /** The system runs with the folder, so nobody touches it: off is a mark, and on takes the mark away again. */
    @Test
    void aFolderInUseIsNotTouched() throws Exception {
        projector(true);
        ask("on");
        d.props.put(GoogleMain.NOW, "mounted:6");
        Map<String, String> before = under(GoogleFolder.AT);
        assertThat(ask("off")).isEqualTo(GoogleMain.DONE);
        assertThat(d.prop(GoogleMain.NEXT)).isEqualTo("off");
        assertThat(d.f(GoogleFolder.UNWANTED).exists()).isTrue();
        assertThat(under(GoogleFolder.AT)).isEqualTo(before);
        assertThat(ask("on")).isEqualTo(GoogleMain.DONE);
        assertThat(d.prop(GoogleMain.NEXT)).isEqualTo("on");
        assertThat(d.f(GoogleFolder.UNWANTED).exists()).isFalse();
        assertThat(under(GoogleFolder.AT)).isEqualTo(before);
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
