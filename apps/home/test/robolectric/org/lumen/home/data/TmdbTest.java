// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import static com.google.common.truth.Truth.assertWithMessage;

import org.lumen.home.img.ArtUrl;
import org.lumen.home.tmdb.TmdbArt;
import org.lumen.home.tmdb.TmdbMatch;
import org.lumen.home.tmdb.TmdbNet;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/**
 * TMDB key art for Continue watching (1.0.5): which search result is the program (title matching), and
 * when the system DNS answer is not to be trusted (DNS over HTTPS instead), with the DoH JSON parsing.
 * The three titles are the ones verified against TMDB on 2026-10-20.
 */
public final class TmdbTest {
    static TmdbMatch.Result r(String type, String title, String orig, String bd, double pop, int year) {
        return new TmdbMatch.Result(type, title, orig, bd, pop, year);
    }

    static java.io.InputStream in(String s) {
        return new java.io.ByteArrayInputStream(s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
    }

    @Test
    public void thePictureOfAProgram() {
        // ---- the query from a title
        assertWithMessage("plain title kept").that(TmdbMatch.query("Кухня")).isEqualTo("Кухня");
        assertWithMessage("episode and rip cut").that(TmdbMatch.query("Breaking Bad S01 E01 BDRip 1080p-SOFCJ")).isEqualTo("Breaking Bad");
        assertWithMessage("year cut").that(TmdbMatch.query("Gran Turismo 2023 1080p MA WEB-DL H 264-EniaHD")).isEqualTo("Gran Turismo");
        assertWithMessage("year hint").that(TmdbMatch.year("Gran Turismo 2023 1080p MA WEB-DL")).isEqualTo(2023);
        assertWithMessage("long file name")
                .that(TmdbMatch.query("Harry Potter and the Prisoner of Azkaban 2004 WEB-DL OKKO SDR 2160p-SOFCJ")).isEqualTo("Harry Potter and the Prisoner of Azkaban");
        assertWithMessage("a year that is the title stays").that(TmdbMatch.query("1917")).isEqualTo("1917");
        assertWithMessage("no year hint from the title itself").that(TmdbMatch.year("1917")).isEqualTo(0);
        assertWithMessage("episode mark").that(TmdbMatch.episodic("Breaking Bad S01 E01") && !TmdbMatch.episodic("Кухня")).isTrue();

        // ---- languages: a Russian title on an English UI is searched in Russian too (seen on the Z9X)
        assertWithMessage("en UI, Russian title").that(TmdbMatch.languages("Великолепный век", "en-US")).isEqualTo(Arrays.asList("en-US", "ru-RU"));
        assertWithMessage("ru UI").that(TmdbMatch.languages("Кухня", "ru-RU")).isEqualTo(Arrays.asList("ru-RU", "en-US"));
        assertWithMessage("Latin title").that(TmdbMatch.languages("Breaking Bad", "de-DE")).isEqualTo(Arrays.asList("de-DE", "en-US"));
        assertWithMessage("Ukrainian letters").that(TmdbMatch.languages("Слуга народу. Їжак", "en-US")).isEqualTo(Arrays.asList("en-US", "uk-UA"));
        assertWithMessage("no system language").that(TmdbMatch.languages("Кухня", "")).isEqualTo(Arrays.asList("ru-RU", "en-US"));

        // ---- picking the result
        List<TmdbMatch.Result> kitchen = Arrays.asList(
                r("movie", "Кухня в Париже", "Кухня в Париже", "/paris.jpg", 8, 2014),
                r("tv", "Кухня", "Кухня", "/nvfcOMwWJH9GGS31yNVCh1Fyfai.jpg", 30, 2012),
                r("movie", "Кухня", "The Kitchen", "/k.jpg", 5, 2019),
                r("person", "Кухня", "", "/p.jpg", 99, 0));
        TmdbMatch.Result p = TmdbMatch.pick(kitchen, "Кухня", true);
        assertWithMessage("Кухня (episode): the 2012 series").that(p.backdrop).isEqualTo("/nvfcOMwWJH9GGS31yNVCh1Fyfai.jpg");
        assertWithMessage("no hint: exact and more popular")
                .that(TmdbMatch.pick(kitchen, "Кухня", false).backdrop).isEqualTo("/nvfcOMwWJH9GGS31yNVCh1Fyfai.jpg");
        List<TmdbMatch.Result> century = Arrays.asList(
                r("tv", "Великолепный век: Империя Кёсем", "Muhteşem Yüzyıl: Kösem", "/kosem.jpg", 60, 2015),
                r("tv", "Великолепный век", "Muhteşem Yüzyıl", "/gn8k4ztPnrURIIocMOYdWCFknKJ.jpg", 40, 2011));
        assertWithMessage("exact title beats a more popular sequel")
                .that(TmdbMatch.pick(century, "Великолепный век", true).backdrop).isEqualTo("/gn8k4ztPnrURIIocMOYdWCFknKJ.jpg");
        List<TmdbMatch.Result> ny = Arrays.asList(
                r("movie", "Прошлой ночью в Нью-Йорке", "Last Night", "/pWNc9pvgMB1zKIr3XzxeBbsRCrK.jpg", 12, 2010),
                r("movie", "Last Night", "Last Night", "", 3, 1998));
        assertWithMessage("movie 2010")
                .that(TmdbMatch.pick(ny, "Прошлой ночью в Нью-Йорке", false).backdrop).isEqualTo("/pWNc9pvgMB1zKIr3XzxeBbsRCrK.jpg");
        assertWithMessage("no title match: nothing, however popular").that(TmdbMatch.pick(Collections.singletonList(r("movie", "Something else", "Other", "/x.jpg", 900, 2020)),
                "Кухня", false)).isNull();
        assertWithMessage("no backdrop: nothing")
                .that(TmdbMatch.pick(Collections.singletonList(r("tv", "Кухня", "Кухня", "", 30, 2012)), "Кухня", true)).isNull();
        List<TmdbMatch.Result> gt = Arrays.asList(r("movie", "Gran Turismo", "Gran Turismo", "/gt23.jpg", 20, 2023),
                r("movie", "Gran Turismo", "Gran Turismo", "/gt-old.jpg", 25, 1990));
        assertWithMessage("the year from the file name").that(TmdbMatch.pick(gt, "Gran Turismo 2023 1080p", false).backdrop).isEqualTo("/gt23.jpg");
        assertWithMessage("original title matches").that(TmdbMatch.pick(Collections.singletonList(r("tv", "Во все тяжкие", "Breaking Bad", "/bb.jpg", 300, 2008)),
                "Breaking Bad S01 E01 BDRip", false).backdrop).isEqualTo("/bb.jpg");
        // ---- only a confident match fills the hero (exact title, a series for an episode), else the frame stays
        List<TmdbMatch.Result> dh = Arrays.asList(
                r("tv", "Отчаянные домохозяйки", "Desperate Housewives", "/dhtv.jpg", 60, 2004),
                r("movie", "Отчаянные домохозяйки", "Desperate Housewives", "/dhmovie.jpg", 90, 2011),
                r("tv", "Отчаянные домохозяйки Беверли-Хиллз", "The Real Housewives of Beverly Hills", "/rh.jpg", 99, 2010));
        assertWithMessage("Lumen Play frame grab: the series").that(TmdbMatch.pick(dh, "Отчаянные домохозяйки", true).backdrop).isEqualTo("/dhtv.jpg");
        assertWithMessage("the original title").that(TmdbMatch.pick(dh, "Desperate Housewives", true).backdrop).isEqualTo("/dhtv.jpg");
        assertWithMessage("an episode never takes a film").that(TmdbMatch.pick(Collections.singletonList(r("movie", "Отчаянные домохозяйки", "Desperate Housewives",
                "/dhmovie.jpg", 90, 2011)), "Отчаянные домохозяйки", true)).isNull();
        assertWithMessage("a title that only contains the query is no match")
                .that(TmdbMatch.pick(Collections.singletonList(kitchen.get(0)), "Кухня", false)).isNull();
        assertWithMessage("a sequel is no match").that(TmdbMatch.pick(Collections.singletonList(century.get(0)), "Великолепный век", true)).isNull();
        // the live ru-RU answer for review's Lumen Play item (2026-11-18): the 2004 series, not its Turkish remake
        List<TmdbMatch.Result> live = Arrays.asList(
                r("tv", "Отчаянные домохозяйки", "Desperate Housewives", "/hW9NOFs8xUevb90KQYHhbifp9Po.jpg", 132.36, 2004),
                r("tv", "Отчаянные домохозяйки", "Umutsuz Ev Kadınları", "/x34lMARGN97LCDCCWt133PVG2d1.jpg", 8.80, 2011));
        assertWithMessage("live answer: Desperate Housewives 2004")
                .that(TmdbMatch.pick(live, "Отчаянные домохозяйки", true).backdrop).isEqualTo("/hW9NOFs8xUevb90KQYHhbifp9Po.jpg");

        // ---- DNS: when the system answer is not used
        assertWithMessage("no answer: DoH").that(!TmdbNet.systemUsable(Collections.emptyList())).isTrue();
        assertWithMessage("127.0.0.1 (Russian DNS block): DoH")
                .that(!TmdbNet.systemUsable(Collections.singletonList(new byte[]{127, 0, 0, 1}))).isTrue();
        assertWithMessage("0.0.0.0: DoH").that(!TmdbNet.systemUsable(Collections.singletonList(new byte[]{0, 0, 0, 0}))).isTrue();
        assertWithMessage("private: DoH").that(!TmdbNet.systemUsable(Collections.singletonList(new byte[]{(byte) 192, (byte) 168, 8, 1}))).isTrue();
        assertWithMessage("10/8: DoH").that(!TmdbNet.systemUsable(Collections.singletonList(new byte[]{10, 1, 2, 3}))).isTrue();
        assertWithMessage("any non-public: DoH")
                .that(!TmdbNet.systemUsable(Arrays.asList(new byte[]{(byte) 52, 85, 1, 1}, new byte[]{127, 0, 0, 1}))).isTrue();
        assertWithMessage("public addresses: the system DNS")
                .that(TmdbNet.systemUsable(Arrays.asList(new byte[]{(byte) 18, (byte) 244, 102, 3}, new byte[]{(byte) 52, 85, 1, 1}))).isTrue();
        byte[] v6loop = new byte[16];
        v6loop[15] = 1;
        assertWithMessage("::1 and ::").that(!TmdbNet.publicAddress(v6loop) && !TmdbNet.publicAddress(new byte[16])).isTrue();
        byte[] mapped = new byte[16];
        mapped[10] = (byte) 0xFF;
        mapped[11] = (byte) 0xFF;
        mapped[12] = 127;
        mapped[15] = 1;
        assertWithMessage("::ffff:127.0.0.1").that(TmdbNet.publicAddress(mapped)).isFalse();
        byte[] g6 = new byte[16];
        g6[0] = 0x26;
        g6[1] = 0x06;
        assertWithMessage("a global IPv6 address").that(TmdbNet.publicAddress(g6)).isTrue();
        String cf = "{\"Status\":0,\"Question\":[{\"name\":\"api.themoviedb.org\",\"type\":1}],\"Answer\":["
                + "{\"name\":\"api.themoviedb.org\",\"type\":5,\"TTL\":60,\"data\":\"x.cloudfront.net.\"},"
                + "{\"name\":\"x.cloudfront.net\",\"type\":1,\"TTL\":60,\"data\":\"18.244.102.3\"},"
                + "{\"name\":\"x.cloudfront.net\",\"type\":1,\"TTL\":60,\"data\":\"127.0.0.1\"}]}";
        assertWithMessage("DoH: A records, public only, CNAME skipped")
                .that(TmdbNet.parseDoh(cf)).isEqualTo(Collections.singletonList("18.244.102.3"));
        assertWithMessage("DoH: no answer").that(TmdbNet.parseDoh("{\"Status\":3}")).isEqualTo(Collections.emptyList());
        // Russia: TMDB's own name servers answer 127.0.0.1, Google with a client subnet the real chain
        assertWithMessage("DoH answering 127.0.0.1: none").that(TmdbNet.parseDoh("{\"Status\":0,\"Answer\":[{\"name\":\"api.themoviedb.org.\",\"type\":1,\"TTL\":60,"
                + "\"data\":\"127.0.0.1\"}]}")).isEqualTo(Collections.emptyList());
        assertWithMessage("DoH: a CNAME chain ending in an A record").that(TmdbNet.parseDoh("{\"Status\":0,\"Answer\":[{\"name\":\"image.tmdb.org.\",\"type\":5,\"TTL\":300,"
                + "\"data\":\"image.tmdb.org.cdn.cloudflare.net.\"},{\"name\":\"a.example.\",\"type\":5,\"TTL\":300,"
                + "\"data\":\"b.example.\"},{\"name\":\"b.example.\",\"type\":1,\"TTL\":30,\"data\":\"185.93.2.245\"}]}")).isEqualTo(Collections.singletonList("185.93.2.245"));
        assertWithMessage("DoH order: Google with a client subnet, then Cloudflare").that(TmdbNet.dohOrder().get(0).startsWith("https://dns.google/resolve?") && TmdbNet.dohOrder().get(0).contains("edns_client_subnet=193.0.0.0/24")
                && TmdbNet.dohOrder().get(1).startsWith("https://cloudflare-dns.com/")).isTrue();
        assertWithMessage("an edge that refuses this network (403, 451): DoH address instead").that(TmdbNet.refused(403) && TmdbNet.refused(451) && !TmdbNet.refused(404) && !TmdbNet.refused(200)
                && !TmdbNet.refused(301)).isTrue();
        assertWithMessage("only TMDB's own hosts are routed")
                .that(TmdbNet.routed("image.tmdb.org") && TmdbNet.routed("API.themoviedb.org") && !TmdbNet.routed("imagetmdb.com")).isTrue();

        // ---- the HTTP/1.1 answer of the direct connection
        try {
            TmdbNet.Response h = TmdbNet.readResponse(in("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhelloXX"), 1000);
            assertWithMessage("Content-Length body").that(h.code + " " + new String(h.body, "UTF-8")).isEqualTo("200 hello");
            h = TmdbNet.readResponse(in("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n4\r\nwiki\r\n5;x=1\r\npedia\r\n0\r\n\r\n"), 1000);
            assertWithMessage("chunked body").that(new String(h.body, "UTF-8")).isEqualTo("wikipedia");
            h = TmdbNet.readResponse(in("HTTP/1.1 301 Moved\r\nLocation: https://image.tmdb.org/x\r\n\r\n"), 1000);
            assertWithMessage("redirect: no body").that(h.code == 301 && "https://image.tmdb.org/x".equals(h.location) && h.body == null).isTrue();
            boolean big = false;
            try {
                TmdbNet.readResponse(in("HTTP/1.1 200 OK\r\nContent-Length: 5000\r\n\r\nx"), 1000);
            } catch (java.io.IOException e) {
                big = true;
            }
            assertWithMessage("over the limit: refused").that(big).isTrue();
        } catch (Exception e) {
            throw new AssertionError("http parse: " + e);
        }

        // ---- key and art
        assertWithMessage("key format").that(TmdbArt.validKey("0123456789abcdef0123456789ABCDEF") && !TmdbArt.validKey("") && !TmdbArt.validKey(null)
                && !TmdbArt.validKey("not-a-key")).isTrue();
        Card k = new Card(Card.PROGRAM, "wn:1", "Кухня");
        k.table = Card.T_WATCH_NEXT;
        k.image = "https://cdnx.svc.cdn.yandex.net/get-ott/1/2/800x450";
        assertWithMessage("Continue watching wants key art").that(TmdbArt.wants(k)).isTrue();
        String bd = "https://image.tmdb.org/t/p/w780/nvfcOMwWJH9GGS31yNVCh1Fyfai.jpg";
        assertWithMessage("backdrop at w1280").that(ArtUrl.backdrop(bd)).isEqualTo("https://image.tmdb.org/t/p/w1280/nvfcOMwWJH9GGS31yNVCh1Fyfai.jpg");
        assertWithMessage("2K hero box: w1280")
                .that(ArtUrl.backdrop(bd, 1291)).isEqualTo("https://image.tmdb.org/t/p/w1280/nvfcOMwWJH9GGS31yNVCh1Fyfai.jpg");
        assertWithMessage("4K hero box: original")
                .that(ArtUrl.backdrop(bd, 1936)).isEqualTo("https://image.tmdb.org/t/p/original/nvfcOMwWJH9GGS31yNVCh1Fyfai.jpg");
        assertWithMessage("other hosts unchanged").that(ArtUrl.backdrop("https://example.org/a.jpg", 1936)).isEqualTo("https://example.org/a.jpg");
        assertWithMessage("key art only from TMDB's host")
                .that(ArtUrl.isKeyArt(bd) && !ArtUrl.isKeyArt("https://imagetmdb.com/t/p/w1280/a.jpg")).isTrue();
    }
}
