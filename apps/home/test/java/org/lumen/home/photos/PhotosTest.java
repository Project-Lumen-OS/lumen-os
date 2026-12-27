// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Host checks of the Photos screensaver (org.lumen.home.photos, plain Java): the saved photos and their index, the
 * slow drift of a photo (Ken Burns, never an edge on screen), the USB pick and the setup screen model.
 */
public final class PhotosTest {
    // ------------------------------------------------------------------ the Gallery's mix
    @Test
    void walkFindsStickPhotosOnly(@TempDir File stick) throws IOException {
        File dcim = new File(stick, "DCIM/Camera"), thumbs = new File(stick, "DCIM/.thumbnails"), android = new File(stick, "Android");
        assertWithMessage("folders").that(dcim.mkdirs() && thumbs.mkdirs() && android.mkdirs()).isTrue();
        Files.write(new File(dcim, "IMG_1.JPG").toPath(), new byte[] {1});
        Files.write(new File(stick, "b.png").toPath(), new byte[] {1});
        Files.write(new File(stick, "notes.txt").toPath(), new byte[] {1});
        Files.write(new File(thumbs, "t.jpg").toPath(), new byte[] {1});
        Files.write(new File(android, "a.jpg").toPath(), new byte[] {1});
        List<UsbPick.Found> found = new ArrayList<>();
        UsbPick.walk(stick, 0, found, () -> false);
        Set<String> names = new HashSet<>();
        for (UsbPick.Found f : found) names.add(new File(f.path).getName());
        assertWithMessage("walk: the photos, not text, thumbnails or Android's folder").that(names)
                .isEqualTo(new HashSet<>(Arrays.asList("IMG_1.JPG", "b.png")));
        List<UsbPick.Found> none = new ArrayList<>();
        UsbPick.walk(stick, 0, none, () -> true);
        assertWithMessage("walk: a cancel stops it at once").that(none).isEmpty();
        List<UsbPick.Found> deep = new ArrayList<>();
        UsbPick.walk(stick, UsbPick.DEPTH + 1, deep, () -> false);
        assertWithMessage("walk: never deeper than DEPTH").that(deep).isEmpty();
        List<UsbPick.Found> last = new ArrayList<>();
        UsbPick.walk(stick, UsbPick.DEPTH, last, () -> false);
        assertWithMessage("walk: a folder at DEPTH itself is still read").that(last.size()).isEqualTo(1);
    }

    @Test
    void walkReadsInNameOrderUpToFiles(@TempDir File stick) throws IOException {
        List<String> want = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String n = String.format("p%02d.jpg", i);
            Files.write(new File(stick, n).toPath(), new byte[] {1});
            want.add(n);
        }
        List<UsbPick.Found> found = new ArrayList<>();
        UsbPick.walk(stick, 0, found, () -> false);
        List<String> names = new ArrayList<>();
        for (UsbPick.Found f : found) names.add(new File(f.path).getName());
        assertWithMessage("walk: the files of a folder in name order (listFiles has none)").that(names).isEqualTo(want);
        List<UsbPick.Found> full = new ArrayList<>();
        for (int i = 0; i < UsbPick.FILES - 1; i++) full.add(new UsbPick.Found("/s/f" + i + ".jpg", 1, i));
        UsbPick.walk(stick, 0, full, () -> false);
        assertWithMessage("walk: never more than FILES photos").that(full.size()).isEqualTo(UsbPick.FILES);
    }

    @Test
    void sampleTakesAtMostMaxAtRandom() {
        List<UsbPick.Found> all = new ArrayList<>();
        for (int i = 0; i < 50; i++) all.add(new UsbPick.Found("/s/p" + i + ".jpg", 10, i));
        all.add(new UsbPick.Found("/s/empty.jpg", 0, 99));
        all.add(new UsbPick.Found("/s/clip.mp4", 10, 99));
        all.add(new UsbPick.Found("/s/x/.jpg", 10, 99));
        assertWithMessage("sample: every photo when they fit, no empty file, no video").that(UsbPick.sample(all, 100, 1).size()).isEqualTo(50);
        List<UsbPick.Found> a = UsbPick.sample(all, 10, 1), b = UsbPick.sample(all, 10, 2);
        assertWithMessage("sample: at most max").that(a.size()).isEqualTo(10);
        assertWithMessage("sample: another round, another pick").that(paths(a)).isNotEqualTo(paths(b));
        assertWithMessage("sample: the same seed, the same pick").that(paths(UsbPick.sample(all, 10, 1))).isEqualTo(paths(a));
        assertWithMessage("sample: none wanted, none").that(UsbPick.sample(all, 0, 1)).isEmpty();
        assertWithMessage("sample: exactly max, every photo in its order").that(paths(UsbPick.sample(all, 50, 1)))
                .isEqualTo(paths(UsbPick.sample(all, 100, 1)));
    }

    private static List<String> paths(List<UsbPick.Found> l) {
        List<String> out = new ArrayList<>();
        for (UsbPick.Found f : l) out.add(f.path);
        return out;
    }

    @Test
    void galleryMixesItsPhotosTheSavedOnesAndTheStick(@TempDir File dir) throws IOException {
        PhotoStore gallery = new PhotoStore(new File(dir, "gallery")), saved = new PhotoStore(new File(dir, "photos"));
        gallery.save("unsplash", "u1", 1, "Alps", "Ann", "", new ByteArrayInputStream(new byte[] {1}));
        UsbPick.Found again = new UsbPick.Found("/s/me.jpg", 10, 5), fresh = new UsbPick.Found("/s/new.jpg", 20, 7);
        saved.save(UsbPick.SOURCE, UsbPick.id(again), 5, new ByteArrayInputStream(new byte[] {2}));
        List<PhotoMix.Item> mix = PhotoMix.mix(PhotoMix.of(gallery), PhotoMix.of(saved), PhotoMix.drives(Arrays.asList(again, fresh)));
        assertWithMessage("mix: a landscape, the saved photo once, the new photo of the stick").that(mix.size()).isEqualTo(3);
        assertWithMessage("mix: the saved copy wins over the same photo on the stick")
                .that(mix.get(1).file).isEqualTo(saved.file(saved.list().get(0)));
        PhotoMix.Item stick = mix.get(2);
        assertWithMessage("mix: the stick's photo is read in place").that(stick.file).isEqualTo(new File("/s/new.jpg"));
        assertWithMessage("mix: as a USB photo with its time (the Photos caption)")
                .that(stick.entry.source.equals(UsbPick.SOURCE) && stick.entry.taken == 7).isTrue();
        assertWithMessage("mix: no stick, no saved photos: the landscapes").that(PhotoMix.mix(PhotoMix.of(gallery),
                PhotoMix.of(new PhotoStore(new File(dir, "none"))), PhotoMix.drives(new ArrayList<>())).size()).isEqualTo(1);
        assertWithMessage("mix: no store, nothing").that(PhotoMix.of(null)).isEmpty();
        List<PhotoMix.Item> order = PhotoIndex.order(mix, 3);
        assertWithMessage("order: every photo once").that(new HashSet<>(order)).isEqualTo(new HashSet<>(mix));
    }

    // ------------------------------------------------------------------ index
    @Test
    void index() {
        String f = PhotoIndex.fileFor("unsplash", "abc");
        assertWithMessage("file name: source, hash, jpg")
                .that(f.startsWith("unsplash-") && f.endsWith(".jpg") && PhotoIndex.safeFile(f)).isTrue();
        assertWithMessage("file name is stable for one id").that(PhotoIndex.fileFor("unsplash", "abc")).isEqualTo(f);
        assertWithMessage("another id, another file").that(!PhotoIndex.fileFor("unsplash", "abd").equals(f)).isTrue();
        assertWithMessage("another source, another file").that(!PhotoIndex.fileFor("usb", "abc").equals(f)).isTrue();
        assertWithMessage("an index line can never name a file outside the folder")
                .that(!PhotoIndex.safeFile("../x.jpg") && !PhotoIndex.safeFile("a/b.jpg") && !PhotoIndex.safeFile("x.png")).isTrue();
        List<PhotoIndex.Entry> l = PhotoIndex.parse("# photos\nunsplash\tid1\t" + f + "\t1700000000000\n"
                + "broken line\nusb\tid2\t../evil.jpg\t5\nusb\tid3\t" + PhotoIndex.fileFor("usb", "id3") + "\tx\n");
        assertWithMessage("index: good lines only (bad file name dropped, bad time read as 0)")
                .that(l.size()).isEqualTo(2);
        assertWithMessage("index: time").that(l.get(0).taken).isEqualTo(1700000000000L);
        assertWithMessage("index: unreadable time is 0").that(l.get(1).taken).isEqualTo(0L);
        assertWithMessage("index: format reads back").that(PhotoIndex.parse(PhotoIndex.format(l)).size()).isEqualTo(2);
        assertWithMessage("index: id reads back")
                .that(PhotoIndex.parse(PhotoIndex.format(l)).get(0).id).isEqualTo("id1");
        assertWithMessage("index: a tab or newline in an id cannot break a line").that(PhotoIndex.parse(PhotoIndex.format(Arrays.asList(new PhotoIndex.Entry("usb", "a\tb\nc",
                PhotoIndex.fileFor("usb", "x"), 1)))).get(0).id).isEqualTo("a b c");
        List<PhotoIndex.Entry> many = new ArrayList<>();
        for (int i = 0; i < 30; i++) many.add(new PhotoIndex.Entry("usb", "i" + i, PhotoIndex.fileFor("usb", "i" + i), i));
        List<PhotoIndex.Entry> o1 = PhotoIndex.order(many, 7), o2 = PhotoIndex.order(many, 7), o3 = PhotoIndex.order(many, 8);
        assertWithMessage("order keeps every photo").that(o1.size()).isEqualTo(30);
        assertWithMessage("order: same photos").that(new HashSet<>(o1).equals(new HashSet<>(many))).isTrue();
        assertWithMessage("order: one seed, one order").that(o1.equals(o2)).isTrue();
        assertWithMessage("order: another start, another order").that(!o1.equals(o3)).isTrue();
        assertWithMessage("order is shuffled, not the saved order").that(!o1.equals(many)).isTrue();
    }

    // ------------------------------------------------------------------ store
    @Test
    void store() throws IOException {
        File dir = Files.createTempDirectory("photos").toFile();
        PhotoStore s = new PhotoStore(dir, 3, 64);
        assertWithMessage("store: empty").that(s.count()).isEqualTo(0);
        assertWithMessage("store: room when empty").that(s.room()).isTrue();
        PhotoIndex.Entry e = s.save("unsplash", "g1", 11, in("abc"));
        assertWithMessage("store: saved file").that(e != null && s.file(e).isFile()).isTrue();
        assertWithMessage("store: bytes kept")
                .that(new String(Files.readAllBytes(s.file(e).toPath()), StandardCharsets.UTF_8)).isEqualTo("abc");
        assertWithMessage("store: has per source").that(s.has("unsplash", "g1") && !s.has("usb", "g1")).isTrue();
        assertWithMessage("store: the same photo is not saved twice")
                .that(s.save("unsplash", "g1", 11, in("zzz"))).isEqualTo(null);
        assertWithMessage("store: count").that(s.count()).isEqualTo(1);
        assertWithMessage("store: no part file left")
                .that(!new File(dir, s.file(e).getName() + ".part").exists()).isTrue();
        try {
            s.save("unsplash", "big", 1, in(new String(new char[65])));
            assertWithMessage("store: a file over the limit is refused").that(false).isTrue();
        } catch (IOException x) {
            assertWithMessage("store: a file over the limit is refused").that(true).isTrue();
        }
        assertWithMessage("store: the refused file is not counted").that(s.count()).isEqualTo(1);
        assertWithMessage("store: refused file and its part gone (photo + index only)")
                .that(dir.list().length == 2).isTrue();
        try {
            s.save("unsplash", "empty", 1, in(""));
            assertWithMessage("store: an empty answer is refused").that(false).isTrue();
        } catch (IOException x) {
            assertWithMessage("store: an empty answer is refused").that(true).isTrue();
        }
        s.save("usb", "u1", 22, in("d"));
        s.save("usb", "u2", 33, in("e"));
        assertWithMessage("store: full at the limit").that(!s.room()).isTrue();
        try {
            s.save("usb", "u3", 44, in("f"));
            assertWithMessage("store: full refuses").that(false).isTrue();
        } catch (IOException x) {
            assertWithMessage("store: full refuses").that(true).isTrue();
        }
        PhotoStore again = new PhotoStore(dir, 3, 64);
        assertWithMessage("store: the index survives a restart").that(again.count()).isEqualTo(3);
        new File(dir, PhotoIndex.fileFor("usb", "u1")).delete();
        assertWithMessage("store: a photo whose file is gone is not shown").that(again.list().size()).isEqualTo(2);
        again.clear();
        assertWithMessage("store: clear").that(again.count()).isEqualTo(0);
        assertWithMessage("store: clear removes every file").that(dir.list().length).isEqualTo(0);
        Files.write(new File(dir, "stray.jpg.part").toPath(), new byte[] {1});
        new PhotoStore(dir, 3, 64);
        assertWithMessage("store: a part file of a broken run is removed at start")
                .that(!new File(dir, "stray.jpg.part").exists()).isTrue();
        dir.delete();
    }

    /** The disk does not take the list with a new photo: that photo is not saved, neither now nor at the next look, and the others stay. */
    @Test
    void aListThatTheDiskRefuses() throws IOException {
        File dir = Files.createTempDirectory("photos").toFile();
        PhotoStore s = new PhotoStore(dir, 3, 64);
        s.save("usb", "u1", 1, in("a"));
        File part = new File(dir, PhotoIndex.FILE + ".part");
        assertThat(part.mkdir()).isTrue();
        assertThrows(IOException.class, () -> s.save("usb", "u2", 2, in("b")));
        assertThat(s.has("usb", "u2")).isFalse();
        assertThat(s.count()).isEqualTo(1);
        assertThat(new File(dir, PhotoIndex.fileFor("usb", "u2")).exists()).isFalse();
        assertThat(part.delete()).isTrue();
        assertThat(s.save("usb", "u2", 2, in("b"))).isNotNull();
        assertThat(new PhotoStore(dir, 3, 64).count()).isEqualTo(2);
    }

    /** The list cannot be read for a moment. A new one in its place would take the photos of the user away. */
    @Test
    void aListThatCannotBeReadIsNotWrittenOver() throws IOException {
        File dir = Files.createTempDirectory("photos").toFile();
        new PhotoStore(dir, 3, 64).save("usb", "u1", 1, in("a"));
        File list = new File(dir, PhotoIndex.FILE), aside = new File(dir, "aside");
        assertThat(list.renameTo(aside) && list.mkdir()).isTrue();
        PhotoStore s = new PhotoStore(dir, 3, 64);
        assertThat(s.count()).isEqualTo(0);
        assertThrows(IOException.class, () -> s.save("usb", "u2", 2, in("b")));
        assertThrows(IOException.class, () -> s.save("usb", "u1", 1, in("a")));
        assertThrows(IOException.class, () -> s.dropOldest(1));
        assertThat(list.delete() && aside.renameTo(list)).isTrue();
        assertThat(s.count()).isEqualTo(1);
        assertThat(s.save("usb", "u2", 2, in("b"))).isNotNull();
        assertThat(new PhotoStore(dir, 3, 64).count()).isEqualTo(2);
    }

    @Test
    void anEmptiedStoreTakesPhotosAgain() throws IOException {
        File dir = Files.createTempDirectory("photos").toFile();
        PhotoStore s = new PhotoStore(dir, 3, 64);
        s.save("usb", "u1", 1, in("a"));
        s.clear();
        assertThat(s.count()).isEqualTo(0);
        assertThat(s.save("usb", "u1", 1, in("a"))).isNotNull();
        assertThat(s.count()).isEqualTo(1);
    }

    @Test
    void aRunThatKeptNothingHasFailed() {
        assertThat(PhotoView.after(5, 0)).isEqualTo(PhotoView.Failure.FAILED);
        assertThat(PhotoView.after(5, 1)).isNull();
        assertThat(PhotoView.after(0, 0)).isNull();
    }

    // ------------------------------------------------------------------ Ken Burns
    @Test
    void kenBurns() {
        int[][] photos = {{4032, 3024}, {3024, 4032}, {1920, 1080}, {800, 600}, {6000, 1000}};
        boolean covers = true, inside = true, grows = true, shrinks = true;
        for (int[] p : photos) {
            for (int slot = 0; slot < 8; slot++) {
                float[] m0 = KenBurns.at(p[0], p[1], 1920, 1080, slot, 0f, 1.08f);
                float[] m1 = KenBurns.at(p[0], p[1], 1920, 1080, slot, 1f, 1.08f);
                for (float t = 0f; t <= 1f; t += 0.05f) {
                    float[] m = KenBurns.at(p[0], p[1], 1920, 1080, slot, t, 1.08f);
                    float w = p[0] * m[0], h = p[1] * m[0];
                    if (w < 1920 - 0.5f || h < 1080 - 0.5f) covers = false;
                    if (m[1] > 0.5f || m[2] > 0.5f || m[1] + w < 1920 - 0.5f || m[2] + h < 1080 - 0.5f) inside = false;
                }
                if (slot % 2 == 0 && !(m1[0] > m0[0])) grows = false;
                if (slot % 2 == 1 && !(m1[0] < m0[0])) shrinks = false;
            }
        }
        assertWithMessage("ken burns: the photo always covers the screen").that(covers).isTrue();
        assertWithMessage("ken burns: never an edge on screen (pan within the photo)").that(inside).isTrue();
        assertWithMessage("ken burns: even slots drift in").that(grows).isTrue();
        assertWithMessage("ken burns: odd slots drift out").that(shrinks).isTrue();
        float[] a = KenBurns.at(4032, 3024, 1920, 1080, 0, 0f, 1.08f), b = KenBurns.at(4032, 3024, 1920, 1080, 0, 1f, 1.08f);
        assertWithMessage("ken burns: the drift is the zoom asked for")
                .that(Math.round(b[0] / a[0] * 100)).isEqualTo(108L);
        float[] c = KenBurns.at(4032, 3024, 1920, 1080, 2, 0.5f, 1.08f), d = KenBurns.at(4032, 3024, 1920, 1080, 2, 0.5f, 1.08f);
        assertWithMessage("ken burns: same slot and time, same place").that(Arrays.equals(c, d)).isTrue();
        assertWithMessage("ken burns: the pan direction changes from photo to photo").that(!Arrays.equals(KenBurns.at(4032, 3024, 1920, 1080, 0, 0.2f, 1.08f), KenBurns.at(4032, 3024, 1920, 1080, 4, 0.2f, 1.08f))
                && !Arrays.equals(KenBurns.at(4032, 3024, 1920, 1080, 1, 0.2f, 1.08f), KenBurns.at(4032, 3024, 1920, 1080, 3, 0.2f, 1.08f))).isTrue();
        assertWithMessage("fade starts at 0").that(KenBurns.fade(0, 800)).isEqualTo(0f);
        assertWithMessage("fade ends at 1").that(KenBurns.fade(800, 800)).isEqualTo(1f);
        assertWithMessage("fade stays at 1").that(KenBurns.fade(5000, 800)).isEqualTo(1f);
        assertWithMessage("fade half way at half time (ease in and out)").that(KenBurns.fade(400, 800)).isEqualTo(0.5f);
        assertWithMessage("fade starts slow").that(KenBurns.fade(100, 800) < 100f / 800).isTrue();
        assertWithMessage("fade ends slow").that(KenBurns.fade(700, 800) > 700f / 800).isTrue();
        float[] z = KenBurns.at(0, 0, 1920, 1080, 0, 0.5f, 1.08f);
        assertWithMessage("ken burns: a photo with no size does not break")
                .that(z[0] > 0 && !Float.isNaN(z[1])).isTrue();
        // the size a Google photo is asked for: just big enough to cover the screen with the drift
        int[] sz = PhotoSize.cover(4032, 3024, 1920, 1080, 1.08f);
        assertWithMessage("cover size: covers the screen with the zoom, keeps the shape")
                .that(sz[0] >= 1920 * 1.08f - 1 && sz[1] >= 1080 * 1.08f - 1 && Math.abs(sz[0] / (float) sz[1] - 4032f / 3024) < 0.01f).isTrue();
        int[] tall = PhotoSize.cover(3024, 4032, 1920, 1080, 1.08f);
        assertWithMessage("cover size: a tall photo is asked wide enough")
                .that(tall[0] >= 2073 && tall[1] > tall[0]).isTrue();
        int[] small = PhotoSize.cover(800, 600, 1920, 1080, 1.08f);
        assertWithMessage("cover size: never bigger than the photo itself")
                .that(small[0] == 800 && small[1] == 600).isTrue();
        int[] huge = PhotoSize.cover(20000, 1000, 1920, 1080, 1.08f);
        assertWithMessage("cover size: a panorama is capped").that(huge[0] <= PhotoSize.MAX_SIDE).isTrue();
        int[] none = PhotoSize.cover(0, 0, 1920, 1080, 1.08f);
        assertWithMessage("cover size: unknown shape asks a square box that covers either way")
                .that(none[0] >= 2073 && none[1] >= 2073).isTrue();
    }

    // ------------------------------------------------------------------ USB
    @Test
    void usb() {
        assertWithMessage("usb: photo files")
                .that(UsbPick.image("IMG_1.JPG") && UsbPick.image("a.jpeg") && UsbPick.image("b.png") && UsbPick.image("c.webp")).isTrue();
        assertWithMessage("usb: other files are not photos")
                .that(!UsbPick.image("v.mp4") && !UsbPick.image("x.txt") && !UsbPick.image("jpg")).isTrue();
        assertWithMessage("usb: system folders skipped, photo folders read").that(UsbPick.skipDir(".thumbnails") && UsbPick.skipDir("Android") && UsbPick.skipDir(".Trash-1000") && UsbPick.skipDir("LOST.DIR")
                && !UsbPick.skipDir("DCIM") && !UsbPick.skipDir("Holiday 2023")).isTrue();
        List<UsbPick.Found> all = new ArrayList<>();
        all.add(new UsbPick.Found("/mnt/media_rw/A/old.jpg", 10, 1000));
        all.add(new UsbPick.Found("/mnt/media_rw/A/new.jpg", 10, 3000));
        all.add(new UsbPick.Found("/mnt/media_rw/A/mid.png", 10, 2000));
        all.add(new UsbPick.Found("/mnt/media_rw/A/empty.jpg", 0, 4000));
        all.add(new UsbPick.Found("/mnt/media_rw/A/clip.mp4", 10, 5000));
        List<UsbPick.Found> two = UsbPick.choose(all, 2);
        assertWithMessage("usb: only the room left").that(two.size()).isEqualTo(2);
        assertWithMessage("usb: newest first").that(two.get(0).path).isEqualTo("/mnt/media_rw/A/new.jpg");
        assertWithMessage("usb: then the next newest (empty and video skipped)")
                .that(two.get(1).path).isEqualTo("/mnt/media_rw/A/mid.png");
        assertWithMessage("usb: no room, nothing").that(UsbPick.choose(all, 0).size()).isEqualTo(0);
        assertWithMessage("usb: a changed file is a new photo")
                .that(!UsbPick.id(all.get(0)).equals(UsbPick.id(new UsbPick.Found("/mnt/media_rw/A/old.jpg", 11, 1000)))).isTrue();
    }

    // ------------------------------------------------------------------ the setup screen
    @Test
    void view() {
        PhotoView start = PhotoView.of(PhotoView.State.IDLE, 0);
        assertWithMessage("view: start").that(start.screen).isEqualTo(PhotoView.Screen.START);
        assertWithMessage("view: USB, close (nothing to remove yet)")
                .that(start.actions.toString()).isEqualTo("[USB, CLOSE]");
        assertWithMessage("view: focus on the USB drive").that(start.focus).isEqualTo(PhotoView.Action.USB);
        PhotoView some = PhotoView.of(PhotoView.State.IDLE, 5);
        assertWithMessage("view: with photos: USB, remove, close")
                .that(some.actions.toString()).isEqualTo("[USB, REMOVE, CLOSE]");
        assertWithMessage("view: focus on USB then").that(some.focus).isEqualTo(PhotoView.Action.USB);
        assertWithMessage("view: no state is the start")
                .that(PhotoView.of(null, 0).screen).isEqualTo(PhotoView.Screen.START);
        assertWithMessage("view: saving: cancel")
                .that(PhotoView.of(PhotoView.State.SAVING, 0).focus).isEqualTo(PhotoView.Action.CANCEL);
        assertWithMessage("view: done")
                .that(PhotoView.of(PhotoView.State.DONE, 3).actions.toString()).isEqualTo("[DONE]");
        assertWithMessage("view: failed: try again, close")
                .that(PhotoView.of(PhotoView.State.FAILED, 3).actions.toString()).isEqualTo("[RETRY, CLOSE]");
        assertWithMessage("view: remove asks first")
                .that(PhotoView.of(PhotoView.State.CONFIRM_REMOVE, 3).actions.toString()).isEqualTo("[REMOVE_YES, CANCEL]");
        assertWithMessage("view: remove: focus on cancel")
                .that(PhotoView.of(PhotoView.State.CONFIRM_REMOVE, 3).focus).isEqualTo(PhotoView.Action.CANCEL);
        assertWithMessage("view: back on start leaves").that(start.back()).isEqualTo(PhotoView.Back.LEAVE);
        assertWithMessage("view: back while saving cancels")
                .that(PhotoView.of(PhotoView.State.SAVING, 0).back()).isEqualTo(PhotoView.Back.CANCEL);
        assertWithMessage("view: back on done -> start")
                .that(PhotoView.of(PhotoView.State.DONE, 0).back()).isEqualTo(PhotoView.Back.START);
        assertWithMessage("view: back on remove -> start")
                .that(PhotoView.of(PhotoView.State.CONFIRM_REMOVE, 0).back()).isEqualTo(PhotoView.Back.START);
        assertWithMessage("view: progress of nothing").that(PhotoView.progress(0, 0)).isEqualTo(0f);
        assertWithMessage("view: progress").that(PhotoView.progress(1, 4)).isEqualTo(0.25f);
        assertWithMessage("view: progress capped").that(PhotoView.progress(9, 4)).isEqualTo(1f);
    }

    static InputStream in(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }
}
