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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Host checks of the Gallery screensaver (org.lumen.home.photos, plain Java): Unsplash's random photos and their
 * credit, Wikimedia Commons' featured landscapes (licence, author, place from the title), the Unsplash access file, the
 * index lines with the caption, the daily turn of the kept photos and the whole refresh against a scripted Unsplash
 * and Commons (first fill, daily turn, not due, a refused key, the hourly limit, no network, a broken photo).
 */
public final class GalleryTest {
    static final int W = 1920, H = 1080;
    static final String API = Unsplash.API;

    // ------------------------------------------------------------------ Unsplash
    static String photo(String id, int w, int h, String loc, String extra) {
        return "{\"id\":\"" + id + "\",\"width\":" + w + ",\"height\":" + h + extra
                + ",\"urls\":{\"raw\":\"https://images.unsplash.com/photo-" + id + "?ixid=abc\"},"
                + "\"user\":{\"name\":\" Ann  Lee \",\"username\":\"ann\"},"
                + "\"links\":{\"download_location\":\"https://api.unsplash.com/photos/" + id + "/download?ixid=abc\"}"
                + (loc == null ? "" : ",\"location\":" + loc) + "}";
    }

    @Test
    void unsplashRequests() {
        assertThat(Unsplash.randomUrl(API, "6sMVjTLSkeQ", 20)).isEqualTo(
                "https://api.unsplash.com/photos/random?topics=6sMVjTLSkeQ&orientation=landscape&content_filter=high&count=20");
        assertWithMessage("count at most 30").that(Unsplash.randomUrl(API, "t", 100)).endsWith("&count=30");
        assertWithMessage("count at least 1").that(Unsplash.randomUrl(API, "t", 0)).endsWith("&count=1");
        assertWithMessage("topics encoded").that(Unsplash.randomUrl(API, "a,b", 1)).contains("topics=a%2Cb&");
        assertThat(Arrays.asList(Unsplash.headers("KEY")))
                .containsExactly("Authorization", "Client-ID KEY", "Accept-Version", "v1").inOrder();
        assertWithMessage("through a proxy: no key sent").that(Arrays.asList(Unsplash.headers("")))
                .containsExactly("Accept-Version", "v1").inOrder();
        assertThat(Arrays.asList(Unsplash.headers(null))).containsExactly("Accept-Version", "v1").inOrder();
        assertThat(Unsplash.imageUrl("https://images.unsplash.com/p?ixid=1", 2074))
                .isEqualTo("https://images.unsplash.com/p?ixid=1&w=2074&fit=max&fm=jpg&q=80");
        assertThat(Unsplash.imageUrl("https://images.unsplash.com/p", 100)).isEqualTo("https://images.unsplash.com/p?w=100&fit=max&fm=jpg&q=80");
        assertThat(Unsplash.track("https://api.unsplash.com/photos/x/download?ixid=1", API))
                .isEqualTo("https://api.unsplash.com/photos/x/download?ixid=1");
        assertWithMessage("the download count through our own proxy").that(
                Unsplash.track("https://api.unsplash.com/photos/x/download?ixid=1", "https://lumen.example/u/"))
                .isEqualTo("https://lumen.example/u/photos/x/download?ixid=1");
        assertWithMessage("a count address elsewhere is never called").that(Unsplash.track("https://evil.example/x", API)).isNull();
        assertThat(Unsplash.track(null, API)).isNull();
    }

    @Test
    void unsplashPlace() {
        Map<String, Object> m = new HashMap<>();
        assertThat(Unsplash.place(null)).isEmpty();
        assertThat(Unsplash.place(m)).isEmpty();
        m.put("country", "Canada");
        assertThat(Unsplash.place(m)).isEqualTo("Canada");
        m.put("city", " Banff ");
        assertThat(Unsplash.place(m)).isEqualTo("Banff, Canada");
        m.remove("country");
        assertThat(Unsplash.place(m)).isEqualTo("Banff");
        m.put("name", "Moraine  Lake, Canada");
        assertWithMessage("the photographer's own name of the place first").that(Unsplash.place(m)).isEqualTo("Moraine Lake, Canada");
    }

    @Test
    void unsplashParse() {
        String json = "[" + photo("a1", 6000, 4000, "{\"name\":\"Lake Bled, Slovenia\",\"city\":null,\"position\":{\"latitude\":46.36,\"longitude\":14.09}}", "")
                + "," + photo("p1", 6000, 4000, null, ",\"premium\":true")
                + "," + photo("p2", 6000, 4000, null, ",\"plus\":true")
                + "," + photo("tall", 4000, 6000, null, "")
                + "," + photo("sq", 1000, 1100, null, "")
                + "," + photo("b2", 3000, 2000, null, ",\"premium\":false")
                + ",{\"id\":\"elsewhere\",\"width\":6000,\"height\":4000,\"urls\":{\"raw\":\"https://plus.unsplash.com/x\"},\"user\":{\"name\":\"X\"}}"
                + ",{\"id\":\"noname\",\"width\":6000,\"height\":4000,\"urls\":{\"raw\":\"https://images.unsplash.com/x\"},\"user\":{\"name\":\" \"}}"
                + ",{\"id\":\"nosize\",\"urls\":{\"raw\":\"https://images.unsplash.com/x\"},\"user\":{\"name\":\"X\"}}"
                + ",{\"width\":6000,\"height\":4000,\"urls\":{\"raw\":\"https://images.unsplash.com/x\"},\"user\":{\"name\":\"X\"}}"
                + ",\"junk\"]";
        List<GalleryArt> l = Unsplash.parse(json, W, H, API);
        assertWithMessage("free landscape photos with a photographer only").that(ids(l)).containsExactly("a1", "b2").inOrder();
        GalleryArt a = l.get(0);
        assertThat(a.source).isEqualTo("unsplash");
        assertThat(a.place).isEqualTo("Lake Bled, Slovenia");
        assertThat(a.author).isEqualTo("Ann Lee");
        assertThat(a.licence).isEmpty();
        assertWithMessage("hotlinked, sized to cover the screen with the drift").that(a.url)
                .isEqualTo("https://images.unsplash.com/photo-a1?ixid=abc&w=2074&fit=max&fm=jpg&q=80");
        assertThat(a.track).isEqualTo("https://api.unsplash.com/photos/a1/download?ixid=abc");
        assertThat(l.get(1).place).isEmpty();
        assertWithMessage("a 1.2 wide photo is still a landscape").that(ids(Unsplash.parse("[" + photo("r", 1200, 1000, null, "") + "]", W, H, API)))
                .containsExactly("r");
        assertWithMessage("a single object (no count) is not read").that(Unsplash.parse(photo("x", 6000, 4000, null, ""), W, H, API)).isEmpty();
        assertThat(Unsplash.parse("not json", W, H, API)).isEmpty();
        assertThat(Unsplash.parse(null, W, H, API)).isEmpty();
    }

    // ------------------------------------------------------------------ Commons
    static String file(String title, int w, int h, String mime, String objectName, String artist, String licence) {
        return "{\"title\":\"" + title + "\",\"imageinfo\":[{\"width\":" + w + ",\"height\":" + h + ",\"mime\":\"" + mime + "\","
                + "\"thumburl\":\"https://thumb.wikimedia.org/x/1920px-" + title.hashCode() + ".jpg\",\"extmetadata\":{"
                + (objectName == null ? "" : "\"ObjectName\":{\"value\":\"" + objectName + "\"},")
                + (artist == null ? "" : "\"Artist\":{\"value\":\"" + artist + "\"},")
                + "\"LicenseShortName\":{\"value\":\"" + licence + "\"}}}]}";
    }

    static String page(String... files) {
        return "{\"batchcomplete\":true,\"query\":{\"pages\":[" + String.join(",", files) + "]}}";
    }

    @Test
    void commonsRequest() {
        String u = Commons.listUrl("Featured pictures of lakes", "2015-03-04T05:06:07Z", "ru");
        assertThat(u).startsWith("https://commons.wikimedia.org/w/api.php?action=query&format=json&formatversion=2&generator=categorymembers");
        assertThat(u).contains("&gcmtitle=Category%3AFeatured+pictures+of+lakes&gcmtype=file&gcmlimit=50&gcmsort=timestamp&gcmdir=newer");
        assertThat(u).contains("&gcmstart=2015-03-04T05%3A06%3A07Z&prop=imageinfo&iiprop=url%7Csize%7Cmime%7Cextmetadata&iiurlwidth=1920");
        assertThat(u).endsWith("&iiextmetadatafilter=ObjectName%7CArtist%7CLicenseShortName&iiextmetadatalanguage=ru");
        assertThat(Commons.start(new Random(1), Commons.FIRST_MS)).isEqualTo("2005-01-01T00:00:00Z");
        long now = 1796212800000L;                                     // 2026-12-02
        for (int i = 0; i < 50; i++) {
            String s = Commons.start(new Random(i), now);
            assertWithMessage("a start in Commons' years: " + s).that(s.compareTo("2005-01-01T00:00:00Z") >= 0 && s.compareTo("2026-12-02T00:00:01Z") < 0).isTrue();
        }
        assertWithMessage("another day, another stretch").that(Commons.start(new Random(1), now)).isNotEqualTo(Commons.start(new Random(2), now));
        assertWithMessage("no time before the first").that(Commons.start(new Random(3), 0)).isEqualTo("2005-01-01T00:00:00Z");
    }

    @Test
    void commonsStartIsUtcOnAnyHost() {
        // the API reads gcmstart as UTC: the start must not follow the host's zone (a UTC host alone cannot tell)
        TimeZone was = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"));   // UTC+14
            assertThat(Commons.start(new Random(1), Commons.FIRST_MS)).isEqualTo("2005-01-01T00:00:00Z");
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            assertThat(Commons.start(new Random(1), Commons.FIRST_MS)).isEqualTo("2005-01-01T00:00:00Z");
        } finally {
            TimeZone.setDefault(was);
        }
    }

    @Test
    void commonsParse() {
        String json = page(
                file("File:Moraine Lake 17092005.jpg", 2048, 1536, "image/jpeg", "Moraine Lake 17092005",
                        "<a href=\\\"//commons.wikimedia.org/wiki/User:Gorgo\\\">Gorgo</a>", "Public domain"),
                file("File:Small.jpg", 1600, 1000, "image/jpeg", "Small", "A", "CC BY 4.0"),
                file("File:Pano.jpg", 8000, 2000, "image/jpeg", "Pano", "A", "CC BY 4.0"),
                file("File:Tall.jpg", 2000, 3000, "image/jpeg", "Tall", "A", "CC BY 4.0"),
                file("File:Square.jpg", 2000, 1600, "image/jpeg", "Square", "A", "CC BY 4.0"),
                file("File:Drawing.png", 4000, 2500, "image/png", "Drawing", "A", "CC BY 4.0"),
                file("File:Nobody.jpg", 4000, 2500, "image/jpeg", "Nobody", null, "CC BY 4.0"),
                file("File:Nc.jpg", 4000, 2500, "image/jpeg", "Nc", "A", "CC BY-NC 4.0"),
                file("File:Lake Bohinj.jpg", 4000, 2500, "image/jpeg", null, "Diego &amp; Co", "CC BY-SA 4.0"),
                file("File:Wide 2_4.jpg", 2400, 1000, "image/jpeg", "Wide", "A", "CC0"),
                "{\"title\":\"File:NoInfo.jpg\"}", "{\"title\":\"File:EmptyInfo.jpg\",\"imageinfo\":[]}", "7");
        List<GalleryArt> l = Commons.parse(json);
        assertWithMessage("free JPEG landscapes 1920+ wide with an author").that(ids(l))
                .containsExactly("File:Moraine Lake 17092005.jpg", "File:Lake Bohinj.jpg", "File:Wide 2_4.jpg").inOrder();
        GalleryArt a = l.get(0);
        assertThat(a.source).isEqualTo("commons");
        assertThat(a.place).isEqualTo("Moraine Lake");
        assertThat(a.author).isEqualTo("Gorgo");
        assertThat(a.licence).isEqualTo("Public domain");
        assertThat(a.url).startsWith("https://thumb.wikimedia.org/x/1920px-");
        assertThat(a.track).isNull();
        assertWithMessage("no title: the file name").that(l.get(1).place).isEqualTo("Lake Bohinj");
        assertWithMessage("entities read").that(l.get(1).author).isEqualTo("Diego & Co");
        assertThat(Commons.parse("{}")).isEmpty();
        assertThat(Commons.parse("[]")).isEmpty();
        assertThat(Commons.parse("{\"query\":{}}")).isEmpty();
        assertThat(Commons.parse(null)).isEmpty();
        assertWithMessage("a copy not on https is left out").that(Commons.parse(page(file("File:A.jpg", 4000, 2500, "image/jpeg", "A b c", "A", "CC0")
                .replace("https://thumb", "http://thumb")))).isEmpty();
        assertWithMessage("a 1.3 wide photo is in").that(Commons.parse(page(file("File:R.jpg", 2600, 2000, "image/jpeg", "Rrr", "A", "CC0")))).hasSize(1);
        assertWithMessage("exactly 1920 wide is in").that(Commons.parse(page(file("File:R.jpg", 1920, 1080, "image/jpeg", "Rrr", "A", "CC0")))).hasSize(1);
        String longAuthor = "Photographer with a very long name and a studio and a website and more words here";
        assertWithMessage("a long author is cut").that(Commons.parse(page(file("File:R.jpg", 1920, 1080, "image/jpeg", "Rrr", longAuthor, "CC0"))).get(0).author)
                .isEqualTo("Photographer with a very long name and a studio and a\u2026");
    }

    @Test
    void commonsLicence() {
        for (String ok : new String[] {"Public domain", "public domain", "PD-self", "CC0", "cc0 1.0", "CC BY 4.0", "CC BY-SA 3.0",
                "CC BY-SA 2.5 es", "CC-BY-SA", "CC BY"}) {
            assertWithMessage(ok).that(Commons.freeLicence(ok)).isTrue();
        }
        for (String no : new String[] {"CC BY-NC 4.0", "CC BY-ND 4.0", "CC BY-NC-SA", "cc by nd", "GFDL", "", "All rights reserved", "CC0x"}) {
            assertWithMessage(no).that(Commons.freeLicence(no)).isFalse();
        }
        assertThat(Commons.freeLicence(null)).isFalse();
        assertThat(Commons.licenceText("Public domain", "PD")).isEqualTo("PD");
        assertThat(Commons.licenceText(" public domain ", "PD")).isEqualTo("PD");
        assertThat(Commons.licenceText("PD-old", "PD")).isEqualTo("PD");
        assertThat(Commons.licenceText(" CC BY-SA 4.0 ", "PD")).isEqualTo("CC BY-SA 4.0");
        assertThat(Commons.licenceText(null, "PD")).isEmpty();
    }

    @Test
    void commonsPlace() {
        assertThat(Commons.place("Moraine Lake 17092005", "x")).isEqualTo("Moraine Lake");
        assertThat(Commons.place("1 lake louise pano 2019", "x")).isEqualTo("Lake Louise");
        assertThat(Commons.place("2011-08-01 10-31-42 Switzerland Segl-Maria", "x")).isEqualTo("Switzerland Segl-Maria");
        assertThat(Commons.place("01 Calanche Piana", "x")).isEqualTo("Calanche Piana");
        assertThat(Commons.place("2011 Dubrownik, Widok na morze (01)", "x")).isEqualTo("Dubrownik, Widok na morze");
        assertThat(Commons.place("Machu Picchu - Juin .edit3", "x")).isEqualTo("Machu Picchu");
        assertThat(Commons.place("Bled 9840 169crop", "x")).isEqualTo("Bled");
        assertThat(Commons.place("Oeschinensee edited cropped retouched2", "x")).isEqualTo("Oeschinensee");
        assertWithMessage("a place of two parts keeps both").that(Commons.place("Lake Louise - Banff National Park", "x"))
                .isEqualTo("Lake Louise - Banff National Park");
        assertThat(Commons.place("IMG_1234", "x")).isEmpty();
        assertThat(Commons.place("DSC 0042 HDR", "x")).isEmpty();
        assertThat(Commons.place("Lake Tahoe.jpg", "x")).isEqualTo("Lake Tahoe");
        assertThat(Commons.place("Lago_di_Braies", "x")).isEqualTo("Lago di Braies");
        assertWithMessage("no title: the file name").that(Commons.place(null, "File:Lago di Braies 2.jpg")).isEqualTo("Lago di Braies");
        assertThat(Commons.place("", "File:Bled.JPEG")).isEqualTo("Bled");
        assertThat(Commons.place(null, null)).isEmpty();
        assertWithMessage("two letters are no place").that(Commons.place("Ab 12", "x")).isEmpty();
        assertThat(Commons.place("Abc", "x")).isEqualTo("Abc");
        assertWithMessage("a mixed case name keeps its case").that(Commons.place("McKinley from the north", "x")).isEqualTo("McKinley from the north");
        assertThat(Commons.place("<b>Lake</b> &amp; hills", "x")).isEqualTo("Lake & hills");
        assertThat(Commons.place("<b>lake</b> &amp; hills", "x")).isEqualTo("Lake & Hills");
        String longTitle = "Agios Nikolaos Metoxi Batopediou Porto Lagos Vistonida Lake Rhodope Greece";
        assertWithMessage("a long title is cut at a word").that(Commons.place(longTitle, "x"))
                .isEqualTo("Agios Nikolaos Metoxi Batopediou Porto Lagos Vistonida Lake\u2026");
        assertThat(Commons.cut("abcdefghij", 10)).isEqualTo("abcdefghij");
        assertWithMessage("one long word is cut in it").that(Commons.cut("abcdefghijk", 10)).isEqualTo("abcdefghij\u2026");
        assertWithMessage("a cut never ends in a comma").that(Commons.cut("aaaa bbbb, cccc dddd", 11)).isEqualTo("aaaa bbbb\u2026");
        assertThat(Commons.author("<a href=\"//commons.wikimedia.org/wiki/User:Simisa\">Hansueli Krapf</a> <div style=\"display:table\">"
                + "<span><img src=\"x\"></span>&nbsp;This file was uploaded with <a href=\"y\">Commonist</a>.</div>")).isEqualTo("Hansueli Krapf");
        assertThat(Commons.author("Ann<br>Studio")).isEqualTo("Ann");
        assertWithMessage("a user number in brackets goes").that(Commons.author("<a>Martin St-Amant</a> ( S23678 )")).isEqualTo("Martin St-Amant");
        assertWithMessage("brackets without a number stay").that(Commons.author("Ann (Studio)")).isEqualTo("Ann (Studio)");
        assertThat(Commons.author("<b>Ann</b> <P>x</P>")).isEqualTo("Ann");
        assertWithMessage("a tag that only starts like a box stays").that(Commons.author("<pre>Ann</pre> <brand>Bee</brand>")).isEqualTo("Ann Bee");
        assertThat(Commons.author(null)).isEmpty();
        assertThat(Commons.licence("CC BY-SA 3.0 at")).isEqualTo("CC BY-SA 3.0 AT");
        assertThat(Commons.licence("CC BY-SA 2.5 deu")).isEqualTo("CC BY-SA 2.5 DEU");
        assertThat(Commons.licence(" CC BY 4.0 ")).isEqualTo("CC BY 4.0");
        assertThat(Commons.licence("Public domain")).isEqualTo("Public domain");
        assertWithMessage("one letter is no country").that(Commons.licence("CC0 x")).isEqualTo("CC0 x");
        assertThat(Commons.licence(null)).isEmpty();
        assertThat(Commons.plain(null)).isEmpty();
        assertThat(Commons.plain(" a&nbsp;&quot;b&quot; &#39;c&#39; &lt;d&gt;\n e ")).isEqualTo("a \"b\" 'c' <d> e");
    }

    // ------------------------------------------------------------------ config
    @Test
    void config() {
        GalleryConfig none = GalleryConfig.parse(null);
        assertWithMessage("no file: Commons only").that(none.unsplash()).isFalse();
        assertThat(none.api).isEqualTo(API);
        assertThat(none.topics).isEqualTo(Unsplash.NATURE);
        assertThat(none.key).isEmpty();
        GalleryConfig c = GalleryConfig.parse("# Lumen OS\naccess_key = abc123 \ntopics=6sMVjTLSkeQ,bo8jQKTaE0Y\nnoise\n");
        assertThat(c.unsplash()).isTrue();
        assertThat(c.key).isEqualTo("abc123");
        assertThat(c.topics).isEqualTo("6sMVjTLSkeQ,bo8jQKTaE0Y");
        assertWithMessage("a commented key is no key").that(GalleryConfig.parse("#access_key=abc\n").unsplash()).isFalse();
        GalleryConfig proxy = GalleryConfig.parse("api=https://lumen.example/unsplash");
        assertWithMessage("our own proxy holds the key").that(proxy.unsplash()).isTrue();
        assertThat(proxy.api).isEqualTo("https://lumen.example/unsplash/");
        assertThat(GalleryConfig.parse("api=https://lumen.example/u/").api).isEqualTo("https://lumen.example/u/");
        assertWithMessage("clear text is refused").that(GalleryConfig.parse("api=http://lumen.example/").api).isEqualTo(API);
        assertWithMessage("odd topics are refused").that(GalleryConfig.parse("topics=a&b=c").topics).isEqualTo(Unsplash.NATURE);
    }

    // ------------------------------------------------------------------ index and store
    @Test
    void indexWithCaption(@TempDir File dir) throws IOException {
        String f = PhotoIndex.fileFor("commons", "File:A.jpg");
        List<PhotoIndex.Entry> l = PhotoIndex.parse("commons\tFile:A.jpg\t" + f + "\t5\tLake A\tAnn\tCC0\n"
                + "commons\tFile:B.jpg\t" + f + "\t5\tonly\tsix\n");
        assertWithMessage("seven fields read, six refused").that(l).hasSize(1);
        assertThat(l.get(0).place).isEqualTo("Lake A");
        assertThat(l.get(0).author).isEqualTo("Ann");
        assertThat(l.get(0).licence).isEqualTo("CC0");
        assertThat(PhotoIndex.parse(PhotoIndex.format(l))).isEqualTo(l);
        PhotoIndex.Entry tab = new PhotoIndex.Entry("commons", "x", f, 1, "a\tb", "c\nd", "e\rf");
        PhotoIndex.Entry back = PhotoIndex.parse(PhotoIndex.format(Arrays.asList(tab))).get(0);
        assertWithMessage("a tab or newline in a caption cannot break a line").that(back.place + "|" + back.author + "|" + back.licence)
                .isEqualTo("a b|c d|e f");
        assertThat(new PhotoIndex.Entry("u", "i", f, 1, null, null, null).place).isEmpty();
        assertThat(new PhotoIndex.Entry("u", "i", f, 1, "p", "a", "l")).isNotEqualTo(new PhotoIndex.Entry("u", "i", f, 1, "p", "a", "x"));
        assertThat(new PhotoIndex.Entry("u", "i", f, 1, "p", "a", "l")).isNotEqualTo(new PhotoIndex.Entry("u", "i", f, 1, "p", "x", "l"));
        assertThat(new PhotoIndex.Entry("u", "i", f, 1, "p", "a", "l")).isNotEqualTo(new PhotoIndex.Entry("u", "i", f, 1, "x", "a", "l"));
        assertThat(new PhotoIndex.Entry("u", "i", f, 1, "p", "a", "l").hashCode())
                .isEqualTo(new PhotoIndex.Entry("u", "i", f, 1, "p", "a", "l").hashCode());

        PhotoStore s = new PhotoStore(dir, 10, 1000);
        for (int i = 0; i < 5; i++) s.save("commons", "f" + i, i, "place " + i, "author " + i, "CC0", in("x" + i));
        assertThat(s.list().get(0).place).isEqualTo("place 0");
        Files.delete(s.file(s.list().get(1)).toPath());                 // a copy that went
        s.dropOldest(2);
        assertWithMessage("the two oldest present go; one without its copy goes on the way").that(idsOf(s.list()))
                .containsExactly("f3", "f4").inOrder();
        assertThat(dir.list((d, n) -> n.endsWith(".jpg"))).hasLength(2);
        PhotoStore again = new PhotoStore(dir, 10, 1000);
        assertWithMessage("the index on disk says the same").that(idsOf(again.list())).containsExactly("f3", "f4").inOrder();
        assertThat(again.list().get(1).author).isEqualTo("author 4");
        s.dropOldest(0);
        assertThat(s.count()).isEqualTo(2);
        s.dropOldest(9);
        assertThat(s.count()).isEqualTo(0);
    }

    // ------------------------------------------------------------------ the refresh against a scripted Unsplash and Commons
    /** Answers by the start of the address; photos by any https address; records every call with its headers. */
    static class Fake implements Http {
        final Map<String, List<Reply>> replies = new HashMap<>();
        final List<String> asked = new ArrayList<>(), headers = new ArrayList<>(), opened = new ArrayList<>();
        final List<String> broken = new ArrayList<>();
        boolean down;

        Fake on(String prefix, int code, String body) {
            replies.computeIfAbsent(prefix, k -> new ArrayList<>()).add(new Reply(code, body));
            return this;
        }

        @Override
        public Reply get(String url, String... h) throws IOException {
            if (down) throw new IOException("down");
            asked.add(url);
            headers.add(String.join(" ", h));
            for (Map.Entry<String, List<Reply>> e : replies.entrySet()) {
                if (url.startsWith(e.getKey())) {
                    List<Reply> l = e.getValue();
                    return l.size() > 1 ? l.remove(0) : l.get(0);
                }
            }
            return new Reply(404, "");
        }

        @Override
        public InputStream open(String url, String... h) throws IOException {
            if (down) throw new IOException("down");
            opened.add(url);
            for (String b : broken) if (url.contains(b)) throw new IOException("HTTP 500");
            return new ByteArrayInputStream(("jpeg of " + url).getBytes(StandardCharsets.UTF_8));
        }
    }

    static final class Mem implements GalleryRefresh.Memory {
        long last;

        @Override
        public long lastDone() {
            return last;
        }

        @Override
        public void done(long when) {
            last = when;
        }
    }

    static String unsplashPage(String prefix, int n) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < n; i++) b.append(i == 0 ? "" : ",").append(photo(prefix + i, 6000, 4000, null, ""));
        return b.append("]").toString();
    }

    static String commonsPage(String prefix, int n) {
        String[] f = new String[n];
        for (int i = 0; i < n; i++) f[i] = file("File:" + prefix + i + ".jpg", 4000, 2500, "image/jpeg", "Lake " + prefix + i, "A", "CC BY 4.0");
        return page(f);
    }

    static final long NOW = 1796212800000L, HOUR = 3600_000L;
    static final String RANDOM = API + "photos/random", COMMONS = Commons.API;

    GalleryRefresh refresh(Fake http, String conf, PhotoStore store, Mem mem, long now) {
        return new GalleryRefresh(http, GalleryConfig.parse(conf), store, mem, () -> now, new Random(7), W, H, "en");
    }

    @Test
    void firstFillFromUnsplash(@TempDir File dir) {
        Fake http = new Fake().on(RANDOM, 200, unsplashPage("a", 30)).on(RANDOM, 200, unsplashPage("b", 30))
                .on(RANDOM, 200, unsplashPage("c", 30)).on(RANDOM, 200, unsplashPage("d", 30))
                .on(API + "photos/", 200, "{\"url\":\"x\"}");
        PhotoStore store = new PhotoStore(dir, GalleryRefresh.KEEP + GalleryRefresh.DAILY, 1 << 20);
        Mem mem = new Mem();
        GalleryRefresh g = refresh(http, "access_key=K", store, mem, NOW);
        assertThat(g.run(() -> false)).isEqualTo(GalleryRefresh.Result.DONE);
        assertThat(g.source()).isEqualTo("unsplash");
        assertWithMessage("a first fill keeps 100").that(store.count()).isEqualTo(100);
        assertThat(g.saved()).isEqualTo(100);
        List<String> randoms = new ArrayList<>();
        for (String u : http.asked) if (u.startsWith(RANDOM)) randoms.add(u.substring(u.indexOf("&count=")));
        assertWithMessage("four calls of at most 30").that(randoms).containsExactly("&count=30", "&count=30", "&count=30", "&count=10").inOrder();
        assertWithMessage("every kept photo counts one download").that(g.tracked()).isEqualTo(100);
        assertThat(http.asked).contains("https://api.unsplash.com/photos/a0/download?ixid=abc");
        assertWithMessage("the key on every API call").that(http.headers.get(0)).isEqualTo("Authorization Client-ID K Accept-Version v1");
        assertWithMessage("the key never goes with a photo").that(http.opened.get(0)).startsWith("https://images.unsplash.com/photo-a0?");
        assertThat(mem.last).isEqualTo(NOW);
        PhotoIndex.Entry e = store.list().get(0);
        assertThat(e.source + " " + e.id + " " + e.author + " " + e.taken).isEqualTo("unsplash a0 Ann Lee " + NOW);
        assertWithMessage("Commons is not asked").that(String.join(" ", http.asked)).doesNotContain("wikimedia");
    }

    @Test
    void notDueThenDailyTurn(@TempDir File dir) throws IOException {
        PhotoStore store = new PhotoStore(dir, GalleryRefresh.KEEP + GalleryRefresh.DAILY, 1 << 20);
        for (int i = 0; i < 100; i++) store.save("unsplash", "old" + i, 1, "", "A", "", in("o" + i));
        Mem mem = new Mem();
        mem.last = NOW - 19 * HOUR;
        Fake http = new Fake().on(RANDOM, 200, unsplashPage("n", 30));
        assertWithMessage("a day not over: nothing asked").that(refresh(http, "access_key=K", store, mem, NOW).run(() -> false))
                .isEqualTo(GalleryRefresh.Result.FRESH);
        assertThat(http.asked).isEmpty();
        mem.last = NOW + HOUR;                                          // a clock that went back: due
        GalleryRefresh g = refresh(http, "access_key=K", store, mem, NOW);
        assertThat(g.run(() -> false)).isEqualTo(GalleryRefresh.Result.DONE);
        assertWithMessage("a daily turn asks 20").that(http.asked.get(0)).endsWith("&count=20");
        assertThat(g.saved()).isEqualTo(20);
        assertWithMessage("100 stay").that(store.count()).isEqualTo(100);
        List<String> ids = idsOf(store.list());
        assertWithMessage("the 20 oldest went").that(ids).doesNotContain("old19");
        assertThat(ids).contains("old20");
        assertThat(ids.get(99)).isEqualTo("n19");
        mem.last = NOW - 20 * HOUR;
        Fake http2 = new Fake().on(RANDOM, 200, unsplashPage("m", 30));
        assertWithMessage("20 hours on: due").that(refresh(http2, "access_key=K", store, mem, NOW).run(() -> false))
                .isEqualTo(GalleryRefresh.Result.DONE);
    }

    @Test
    void refusedKeyFallsBackToCommons(@TempDir File dir) {
        Fake http = new Fake().on(RANDOM, 401, "{\"errors\":[\"OAuth error: The access token is invalid\"]}")
                .on(COMMONS, 200, commonsPage("c", 50)).on(COMMONS, 200, commonsPage("d", 50)).on(COMMONS, 200, commonsPage("e", 50));
        PhotoStore store = new PhotoStore(dir, 120, 1 << 20);
        GalleryRefresh g = refresh(http, "access_key=WRONG", store, new Mem(), NOW);
        assertThat(g.run(() -> false)).isEqualTo(GalleryRefresh.Result.DONE);
        assertThat(g.source()).isEqualTo("commons");
        assertThat(store.count()).isEqualTo(100);
        assertWithMessage("one refused Unsplash call, then Commons").that(http.asked.get(0)).startsWith(RANDOM);
        assertThat(http.asked.get(1)).startsWith(COMMONS);
        assertWithMessage("no download count for Commons").that(g.tracked()).isEqualTo(0);
        assertThat(http.headers.get(1)).isEmpty();
        PhotoIndex.Entry e = store.list().get(0);
        assertThat(e.source).isEqualTo("commons");
        assertThat(e.licence).isEqualTo("CC BY 4.0");
        assertThat(e.place).startsWith("Lake ");
        assertWithMessage("two Commons calls of 50 for 100").that(http.asked).hasSize(3);
    }

    /** "No contact with Lumen servers" is on, and the build asks a Lumen server for Unsplash: the Gallery has photos all the same. */
    @Test
    void anAddressThatMayNotBeAskedFallsBackToCommons(@TempDir File dir) {
        UrlHttp gate = new UrlHttp(u -> false);
        Fake http = new Fake() {
            @Override
            public Reply get(String url, String... h) throws IOException { return url.startsWith("https://photos.lumen-os.net/") ? gate.get(url, h) : super.get(url, h); }
        };
        http.on(COMMONS, 200, commonsPage("c", 50));
        PhotoStore store = new PhotoStore(dir, 120, 1 << 20);
        GalleryRefresh g = refresh(http, "api=https://photos.lumen-os.net/unsplash/", store, new Mem(), NOW);
        assertThat(g.run(() -> false)).isEqualTo(GalleryRefresh.Result.DONE);
        assertThat(g.source()).isEqualTo("commons");
        assertThat(store.count()).isEqualTo(50);
        for (String u : http.asked) assertThat(u).startsWith(COMMONS);
    }

    @Test
    void hourlyLimitKeepsWhatCame(@TempDir File dir) {
        Fake http = new Fake().on(RANDOM, 200, unsplashPage("a", 30)).on(RANDOM, 403, "Rate Limit Exceeded")
                .on(API + "photos/", 200, "{}");
        PhotoStore store = new PhotoStore(dir, 120, 1 << 20);
        GalleryRefresh g = refresh(http, "access_key=K", store, new Mem(), NOW);
        assertThat(g.run(() -> false)).isEqualTo(GalleryRefresh.Result.DONE);
        assertWithMessage("the 30 that came are kept, Commons not asked").that(store.count()).isEqualTo(30);
        assertThat(g.source()).isEqualTo("unsplash");
    }

    @Test
    void noKeyAsksCommonsOnly(@TempDir File dir) {
        Fake http = new Fake().on(COMMONS, 200, commonsPage("c", 50));
        PhotoStore store = new PhotoStore(dir, 120, 1 << 20);
        GalleryRefresh g = refresh(http, null, store, new Mem(), NOW);
        assertThat(g.run(() -> false)).isEqualTo(GalleryRefresh.Result.DONE);
        assertWithMessage("the same 50 each call: eight calls, 50 kept").that(store.count()).isEqualTo(50);
        assertThat(http.asked).hasSize(GalleryRefresh.COMMONS_CALLS);
        for (String u : http.asked) assertThat(u).startsWith(COMMONS);
        assertThat(http.asked.get(0)).contains("iiextmetadatalanguage=en");
    }

    @Test
    void nothingNewStopsAsking(@TempDir File dir) {
        Fake http = new Fake().on(RANDOM, 200, unsplashPage("a", 5)).on(COMMONS, 500, "");
        PhotoStore store = new PhotoStore(dir, 120, 1 << 20);
        GalleryRefresh g = refresh(http, "access_key=K", store, new Mem(), NOW);
        assertThat(g.run(() -> false)).isEqualTo(GalleryRefresh.Result.DONE);
        int randoms = 0;
        for (String u : http.asked) if (u.startsWith(RANDOM)) randoms++;
        assertWithMessage("the same five again: no third call").that(randoms).isEqualTo(2);
        assertThat(store.count()).isEqualTo(5);
    }

    @Test
    void failures(@TempDir File dir) {
        Fake down = new Fake();
        down.down = true;
        Mem mem = new Mem();
        assertWithMessage("no network").that(refresh(down, "access_key=K", new PhotoStore(dir, 120, 1 << 20), mem, NOW).run(() -> false))
                .isEqualTo(GalleryRefresh.Result.NETWORK);
        assertWithMessage("no network: not done").that(mem.last).isEqualTo(0L);
        Fake bad = new Fake().on(RANDOM, 500, "").on(COMMONS, 503, "");
        assertWithMessage("both refuse").that(refresh(bad, "access_key=K", new PhotoStore(dir, 120, 1 << 20), mem, NOW).run(() -> false))
                .isEqualTo(GalleryRefresh.Result.FAILED);
        Fake empty = new Fake().on(COMMONS, 200, page());
        assertWithMessage("nothing to show").that(refresh(empty, null, new PhotoStore(dir, 120, 1 << 20), mem, NOW).run(() -> false))
                .isEqualTo(GalleryRefresh.Result.FAILED);
        Fake photos = new Fake().on(COMMONS, 200, commonsPage("p", 3));
        photos.broken.add("1920px-");
        assertWithMessage("every photo failed: try again later").that(refresh(photos, null, new PhotoStore(dir, 120, 1 << 20), mem, NOW).run(() -> false))
                .isEqualTo(GalleryRefresh.Result.NETWORK);
        assertThat(mem.last).isEqualTo(0L);
    }

    @Test
    void oneBrokenPhotoAndStop(@TempDir File dir) {
        Fake http = new Fake().on(RANDOM, 200, unsplashPage("a", 3)).on(API + "photos/", 500, "");
        http.broken.add("photo-a1?");
        PhotoStore store = new PhotoStore(dir, 120, 1 << 20);
        GalleryRefresh g = refresh(http, "access_key=K", store, new Mem(), NOW);
        assertThat(g.run(() -> false)).isEqualTo(GalleryRefresh.Result.DONE);
        assertWithMessage("the others go on").that(idsOf(store.list())).containsExactly("a0", "a2").inOrder();
        assertWithMessage("a failed download count keeps the photo").that(g.tracked()).isEqualTo(0);
        Fake http2 = new Fake().on(RANDOM, 200, unsplashPage("s", 3));
        PhotoStore store2 = new PhotoStore(new File(dir, "two"), 120, 1 << 20);
        int[] calls = {0};
        GalleryRefresh g2 = refresh(http2, "access_key=K", store2, new Mem(), NOW);
        assertWithMessage("stopped before any photo").that(g2.run(() -> calls[0]++ > 0)).isEqualTo(GalleryRefresh.Result.FAILED);
        assertThat(store2.count()).isEqualTo(0);
    }

    // ------------------------------------------------------------------ helpers
    static List<String> ids(List<GalleryArt> l) {
        List<String> out = new ArrayList<>();
        for (GalleryArt a : l) out.add(a.id);
        return out;
    }

    static List<String> idsOf(List<PhotoIndex.Entry> l) {
        List<String> out = new ArrayList<>();
        for (PhotoIndex.Entry e : l) out.add(e.id);
        return out;
    }

    static InputStream in(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }
}
