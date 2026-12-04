// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The edges of the photo screensavers' plain classes that the behaviour tests (PhotosTest, GalleryTest) do not reach:
 * exact boundaries, unknown sizes, the path of each slot of the drift, the index on disk after the daily turn.
 */
public final class EdgesTest {
    static InputStream in(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void photoSize() {
        assertWithMessage("a 3:2 photo: the screen width with the drift, its own height")
                .that(PhotoSize.cover(6000, 4000, 1920, 1080, 1.08f)).asList().containsExactly(2074, 1383).inOrder();
        assertWithMessage("a 16:9 photo is sized by the width").that(PhotoSize.cover(3840, 2160, 1920, 1080, 1.08f))
                .asList().containsExactly(2074, 1167).inOrder();
        assertWithMessage("a panorama: the height with the drift, at most 4096 wide")
                .that(PhotoSize.cover(8000, 2000, 1920, 1080, 1.08f)).asList().containsExactly(4096, 1024).inOrder();
        assertWithMessage("no width known: a square that covers").that(PhotoSize.cover(0, 100, 1920, 1080, 1.08f))
                .asList().containsExactly(2074, 2074).inOrder();
        assertWithMessage("no height known: a square that covers").that(PhotoSize.cover(100, 0, 1920, 1080, 1.08f))
                .asList().containsExactly(2074, 2074).inOrder();
    }

    @Test
    void kenBurns() {
        assertWithMessage("a 4K photo on a 1080p screen: half its size")
                .that(KenBurns.at(3840, 2160, 1920, 1080, 0, 0f, 1.08f)[0]).isWithin(1e-4f).of(0.5f);
        assertWithMessage("a portrait 4K photo: the width covers")
                .that(KenBurns.at(2160, 3840, 1920, 1080, 0, 0f, 1.08f)[0]).isWithin(1e-4f).of(1920f / 2160f);
        assertWithMessage("no width known: the screen's size").that(KenBurns.at(0, 1080, 1920, 1080, 0, 0f, 1.08f)[0])
                .isWithin(1e-4f).of(1f);
        assertWithMessage("no height known: the screen's size").that(KenBurns.at(1920, 0, 1920, 1080, 0, 0f, 1.08f)[0])
                .isWithin(1e-4f).of(1f);
        // a screen-sized photo zoomed 1.08 has 153.6 x 86.4 px to drift in: where each slot's path starts or ends
        float[] s0 = KenBurns.at(1920, 1080, 1920, 1080, 0, 1f, 1.08f);   // in, path 0 at its end (0.65, 0.60)
        assertThat(s0[1]).isWithin(1e-2f).of(-99.84f);
        assertThat(s0[2]).isWithin(1e-2f).of(-51.84f);
        float[] s1 = KenBurns.at(1920, 1080, 1920, 1080, 1, 0f, 1.08f);   // out, path 1 at its start (0.65, 0.60)
        assertThat(s1[1]).isWithin(1e-2f).of(-99.84f);
        assertThat(s1[2]).isWithin(1e-2f).of(-51.84f);
        float[] s3 = KenBurns.at(1920, 1080, 1920, 1080, 3, 0f, 1.08f);   // out, path 0 at its start (0.35, 0.40)
        assertThat(s3[1]).isWithin(1e-2f).of(-53.76f);
        assertThat(s3[2]).isWithin(1e-2f).of(-34.56f);
        assertWithMessage("no fade time: shown at once, also before it starts").that(KenBurns.fade(-5, 0)).isEqualTo(1f);
    }

    @Test
    void usbPick() {
        assertWithMessage("a file named only .jpg is no photo").that(UsbPick.image(".jpg")).isFalse();
        assertThat(UsbPick.image("a.jpg")).isTrue();
        List<UsbPick.Found> l = UsbPick.choose(Arrays.asList(new UsbPick.Found("photo.jpg", 5, 1)), 3);
        assertWithMessage("a file at the top of a drive (no folder in its path)").that(l).hasSize(1);
    }

    @Test
    void httpReply() {
        assertThat(new Http.Reply(199, null).ok()).isFalse();
        assertThat(new Http.Reply(200, null).ok()).isTrue();
        assertThat(new Http.Reply(299, "x").ok()).isTrue();
        assertThat(new Http.Reply(300, "x").ok()).isFalse();
        assertThat(new Http.Reply(204, null).body).isEmpty();
    }

    @Test
    void entry() {
        String f = PhotoIndex.fileFor("usb", "a");
        PhotoIndex.Entry e = new PhotoIndex.Entry("usb", "a", f, 1, "p", "a", "l");
        assertThat(e.equals("not an entry")).isFalse();
        assertThat(e.equals(e)).isTrue();
        assertWithMessage("entries that differ hash apart").that(e.hashCode())
                .isNotEqualTo(new PhotoIndex.Entry("usb", "b", f, 1, "p", "a", "l").hashCode());
    }

    @Test
    void store(@TempDir File dir) throws IOException {
        PhotoStore s = new PhotoStore(new File(dir, "p"), 3, 5);
        assertThat(s.roomLeft()).isEqualTo(3);
        assertWithMessage("exactly the most bytes is kept").that(s.save("usb", "a", 1, in("12345"))).isNotNull();
        assertThat(s.roomLeft()).isEqualTo(2);
        Files.delete(s.file(s.list().get(0)).toPath());
        assertWithMessage("a copy that went is saved again").that(s.save("usb", "a", 2, in("12345"))).isNotNull();
        assertWithMessage("once in the list, not twice").that(s.list()).hasSize(1);
        assertThat(new PhotoStore(new File(dir, "p"), 3, 5).list().get(0).taken).isEqualTo(2L);
        File notDir = new File(dir, "file");
        Files.write(notDir.toPath(), new byte[] {1});
        try {
            new PhotoStore(notDir, 3, 5).save("usb", "b", 1, in("x"));
            assertWithMessage("a folder that cannot be made").fail();
        } catch (IOException expected) {
            assertThat(expected).hasMessageThat().startsWith("no folder");
        }
        PhotoStore g = new PhotoStore(new File(dir, "g"), 10, 100);
        for (int i = 0; i < 4; i++) g.save("commons", "f" + i, i, "", "A", "CC0", in("x" + i));
        g.dropOldest(3);
        String index = new String(Files.readAllBytes(new File(dir, "g/" + PhotoIndex.FILE).toPath()), StandardCharsets.UTF_8);
        assertWithMessage("the daily turn writes the index").that(index.split("\n")).hasLength(1);
    }

    @Test
    void unsplashEdges() {
        assertWithMessage("an address that starts with its query").that(Unsplash.imageUrl("?a", 1)).isEqualTo("?a&w=1&fit=max&fm=jpg&q=80");
        String base = "\"urls\":{\"raw\":\"https://images.unsplash.com/x\"},\"user\":{\"name\":\"X\"}";
        assertWithMessage("no height: no photo").that(Unsplash.parse("[{\"id\":\"a\",\"width\":4000,\"height\":0," + base + "}]",
                1920, 1080, Unsplash.API)).isEmpty();
        assertWithMessage("no size: no photo").that(Unsplash.parse("[{\"id\":\"a\",\"width\":0,\"height\":0," + base + "}]",
                1920, 1080, Unsplash.API)).isEmpty();
    }

    @Test
    void commonsEdges() {
        assertWithMessage("a cut at the middle word").that(Commons.cut("abcde fghijk", 10)).isEqualTo("abcde fghi\u2026");
        assertWithMessage("a cut after the middle word").that(Commons.cut("abcdef ghijk", 10)).isEqualTo("abcdef\u2026");
        String exact = "{\"query\":{\"pages\":[{\"title\":\"File:R.jpg\",\"imageinfo\":[{\"width\":1300,\"height\":1000,\"mime\":\"image/jpeg\","
                + "\"thumburl\":\"https://t/x.jpg\",\"extmetadata\":{\"Artist\":{\"value\":\"A\"},\"LicenseShortName\":{\"value\":\"CC0\"}}}]}]}}";
        assertWithMessage("1.3 wide, under 1920: too small").that(Commons.parse(exact)).isEmpty();
        assertWithMessage("exactly 1.3 wide is a landscape").that(Commons.parse(exact.replace("1300", "2600").replace("1000", "2000"))).hasSize(1);
        assertThat(Commons.freeLicence("PD-France")).isTrue();
        assertThat(Commons.freeLicence("CC BY-SA 3.0 at")).isTrue();
        assertThat(Commons.freeLicence("cc by nd")).isFalse();
        assertThat(Commons.freeLicence("CC BY 4.0 international")).isFalse();
    }

    @Test
    void refreshEdges(@TempDir File dir) throws IOException {
        long now = 1796212800000L;
        // 30 kept: a top-up of 70 in calls of 30, 30, 10
        PhotoStore store = new PhotoStore(dir, 120, 1 << 20);
        for (int i = 0; i < 30; i++) store.save("unsplash", "k" + i, 1, "", "A", "", in("k" + i));
        GalleryTest.Fake http = new GalleryTest.Fake();
        for (int i = 0; i < 6; i++) http.on(GalleryTest.RANDOM, 200, GalleryTest.unsplashPage("p" + i + "x", 30));
        GalleryRefresh g = new GalleryRefresh(http, GalleryConfig.parse("access_key=K"), store, new GalleryTest.Mem(), () -> now,
                new Random(1), 1920, 1080, "en");
        assertThat(g.run(() -> false)).isEqualTo(GalleryRefresh.Result.DONE);
        List<String> counts = new ArrayList<>();
        for (String u : http.asked) if (u.startsWith(GalleryTest.RANDOM)) counts.add(u.substring(u.indexOf("&count=") + 7));
        assertThat(counts).containsExactly("30", "30", "10").inOrder();
        assertThat(store.count()).isEqualTo(100);
        // small pages: never more than four calls
        GalleryTest.Fake small = new GalleryTest.Fake();
        for (int i = 0; i < 6; i++) small.on(GalleryTest.RANDOM, 200, GalleryTest.unsplashPage("s" + i + "x", 5));
        new GalleryRefresh(small, GalleryConfig.parse("access_key=K"), new PhotoStore(new File(dir, "s"), 120, 1 << 20),
                new GalleryTest.Mem(), () -> now, new Random(1), 1920, 1080, "en").run(() -> false);
        int calls = 0;
        for (String u : small.asked) if (u.startsWith(GalleryTest.RANDOM)) calls++;
        assertThat(calls).isEqualTo(GalleryRefresh.CALLS);
        // a daily turn that gets exactly its 20 asks once
        PhotoStore full = new PhotoStore(new File(dir, "f"), 120, 1 << 20);
        for (int i = 0; i < 100; i++) full.save("unsplash", "o" + i, 1, "", "A", "", in("o" + i));
        GalleryTest.Fake exact = new GalleryTest.Fake().on(GalleryTest.RANDOM, 200, GalleryTest.unsplashPage("e", 20));
        GalleryTest.Mem mem = new GalleryTest.Mem();
        mem.last = now - 30 * 3600_000L;
        new GalleryRefresh(exact, GalleryConfig.parse("access_key=K"), full, mem, () -> now, new Random(1), 1920, 1080, "en").run(() -> false);
        int c2 = 0;
        for (String u : exact.asked) if (u.startsWith(GalleryTest.RANDOM)) c2++;
        assertWithMessage("20 new in one call: no second call").that(c2).isEqualTo(1);
        mem.last = now;
        GalleryTest.Fake none = new GalleryTest.Fake();
        assertWithMessage("refreshed right now: fresh").that(new GalleryRefresh(none, GalleryConfig.parse("access_key=K"), full, mem,
                () -> now, new Random(1), 1920, 1080, "en").run(() -> false)).isEqualTo(GalleryRefresh.Result.FRESH);
        // Commons: the kept order is shuffled, not the page's
        GalleryTest.Fake c = new GalleryTest.Fake().on(GalleryTest.COMMONS, 200, GalleryTest.commonsPage("c", 50));
        PhotoStore cs = new PhotoStore(new File(dir, "c"), 120, 1 << 20);
        new GalleryRefresh(c, GalleryConfig.parse(null), cs, new GalleryTest.Mem(), () -> now, new Random(1), 1920, 1080, "en").run(() -> false);
        List<String> ids = new ArrayList<>();
        for (PhotoIndex.Entry e : cs.list()) ids.add(e.id);
        List<String> pageOrder = new ArrayList<>();
        for (int i = 0; i < 50; i++) pageOrder.add("File:c" + i + ".jpg");
        assertThat(ids).containsExactlyElementsIn(pageOrder);
        assertWithMessage("shuffled").that(ids).isNotEqualTo(pageOrder);
    }
}
