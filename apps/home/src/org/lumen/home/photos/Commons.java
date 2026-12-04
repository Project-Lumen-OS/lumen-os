// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import org.lumen.home.model.Json;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TimeZone;

/**
 * The Gallery screensaver's source without any key: Wikimedia Commons' featured pictures of landscapes, mountains and
 * lakes (photos the Commons community chose as its finest, each under a free licence). One API call gives 50 files of
 * a category with their 1920 px copy, title, author and licence (MediaWiki API, generator=categorymembers +
 * prop=imageinfo). Only JPEG landscapes at least 1920 px wide, by a named author, under CC0, CC BY, CC BY-SA or in the
 * public domain are kept; under the photo: the place, then the author and the licence. Plain Java (host test
 * GalleryTest); {@link GalleryRefresh} runs it.
 */
final class Commons {
    private Commons() {}

    static final String SOURCE = "commons";
    static final String API = "https://commons.wikimedia.org/w/api.php";
    static final String[] CATEGORIES = {
            "Featured pictures of landscapes", "Featured pictures of mountains", "Featured pictures of lakes"};
    /** Files per call, and the copy's width: one of Wikimedia's standard thumbnail steps. */
    static final int PAGE = 50, THUMB_W = 1920;
    /** Landscape photos only, from a classic 4:3 to a wide 2.4:1 (a panorama would show a thin strip). */
    static final float MIN_RATIO = 1.3f, MAX_RATIO = 2.4f;
    /** The longest place line kept; a longer title is cut at a word. */
    static final int PLACE_MAX = 60;
    /** Commons' featured pictures start in 2005 (the earliest a random start goes to). */
    static final long FIRST_MS = 1104537600000L;      // 2005-01-01 UTC

    /** {@code PAGE} files of {@code category} added from {@code start} on, with what the screensaver shows of them. */
    static String listUrl(String category, String start, String lang) {
        return API + "?action=query&format=json&formatversion=2&generator=categorymembers&gcmtitle="
                + Unsplash.enc("Category:" + category) + "&gcmtype=file&gcmlimit=" + PAGE + "&gcmsort=timestamp&gcmdir=newer"
                + "&gcmstart=" + Unsplash.enc(start) + "&prop=imageinfo&iiprop=url%7Csize%7Cmime%7Cextmetadata&iiurlwidth="
                + THUMB_W + "&iiextmetadatafilter=" + Unsplash.enc("ObjectName|Artist|LicenseShortName")
                + "&iiextmetadatalanguage=" + Unsplash.enc(lang);
    }

    /** A random start between {@link #FIRST_MS} and {@code now} (ISO 8601, UTC): each refresh reads another stretch. */
    static String start(Random rnd, long now) {
        long span = Math.max(1, now - FIRST_MS);
        long t = FIRST_MS + (long) (rnd.nextDouble() * span);
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(t));
    }

    static List<GalleryArt> parse(String json) {
        List<GalleryArt> out = new ArrayList<>();
        Object o = Unsplash.parseJson(json);
        Map<?, ?> q = o instanceof Map ? Unsplash.map((Map<?, ?>) o, "query") : null;
        Object pages = q == null ? null : q.get("pages");
        if (!(pages instanceof List)) return out;
        for (Object x : (List<?>) pages) {
            if (!(x instanceof Map)) continue;
            Map<?, ?> page = (Map<?, ?>) x;
            Object infos = page.get("imageinfo");
            if (!(infos instanceof List) || ((List<?>) infos).isEmpty() || !(((List<?>) infos).get(0) instanceof Map)) continue;
            Map<?, ?> ii = (Map<?, ?>) ((List<?>) infos).get(0);
            String title = Json.str(page, "title", null), thumb = Json.str(ii, "thumburl", null);
            int w = (int) Json.num(ii, "width", 0), h = (int) Json.num(ii, "height", 0);
            if (title == null || thumb == null || !thumb.startsWith("https://") || !"image/jpeg".equals(Json.str(ii, "mime", null))) continue;
            if (w < THUMB_W || h <= 0 || w < h * MIN_RATIO || w > h * MAX_RATIO) continue;
            Map<?, ?> meta = Unsplash.map(ii, "extmetadata");
            String author = author(value(meta, "Artist")), licence = licence(value(meta, "LicenseShortName"));
            if (author.isEmpty() || !freeLicence(licence)) continue;
            out.add(new GalleryArt(SOURCE, title, thumb, place(value(meta, "ObjectName"), title), author, licence, null));
        }
        return out;
    }

    /** A free licence that needs only the credit shown: CC0, CC BY, CC BY-SA (any version) or the public domain. */
    static boolean freeLicence(String s) {
        String l = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        // a list of what is in, so NC and ND variants (never on Commons) are out too
        return l.equals("public domain") || l.startsWith("pd") || l.equals("cc0") || l.startsWith("cc0 ")
                || l.matches("cc[ -]by(-sa)?( [0-9.]+( [a-z]{2,3})?)?");
    }

    /** The licence as the credit line names it: the public domain in the user's words ({@code pd}), others as Commons names them. */
    static String licenceText(String licence, String pd) {
        String l = licence == null ? "" : licence.trim();
        return l.equalsIgnoreCase("public domain") || l.toLowerCase(Locale.ROOT).startsWith("pd") ? pd : l;
    }

    /**
     * The place a file shows, from its title: no file ending, no dates, numbers or camera words ("IMG", "DSC",
     * "pano"), a lower case title with capitals; empty when nothing like a name is left.
     */
    static String place(String objectName, String title) {
        String s = plain(objectName);
        if (s.isEmpty() && title != null) s = title.replaceFirst("^File:", "");
        s = s.replaceFirst("(?i)\\.(jpe?g|png|tiff?)$", "").replace('_', ' ');
        s = s.replaceAll("\\([^()]*\\d[^()]*\\)", " ");                                    // (01), (2019-05-01)
        s = s.replaceAll("\\b\\d{4}-\\d{2}-\\d{2}\\b|\\b\\d{1,2}-\\d{2}-\\d{2}\\b", " ");  // dates, times
        s = s.replaceAll("(?i)\\b(img|dsc|dscf|dscn|pano|panorama|hdr)\\b|\\.?\\b\\d*(edit|edited|crop|cropped|retouched)\\d*\\b", " ");
        s = s.replaceAll("\\b[0-9]+\\b", " ");
        s = s.replaceAll("\\s+", " ").replaceAll("^[\\s,.;:\\-]+|[\\s,.;:\\-]+$", "");
        s = s.replaceFirst("^(.{3,}) - \\S+$", "$1");                                     // "Machu Picchu - Juin"
        int letters = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) letters++;
        if (letters < 3) return "";
        if (s.equals(s.toLowerCase(Locale.ROOT))) s = capitals(s);
        return cut(s, PLACE_MAX);
    }

    /** The author as the file page names them: the text before any box the page adds (an upload tool's note). */
    static String author(String html) {
        if (html == null) return "";
        String s = plain(html.split("(?i)<(?:div|table|br|p|ul|ol|li)\\b", 2)[0]).replaceAll("\\([^()]*\\d[^()]*\\)", " ");
        return cut(s.replaceAll("\\s+", " ").trim(), PLACE_MAX);
    }

    /** The licence's short name, a country version in capitals (CC BY-SA 3.0 AT). */
    static String licence(String html) {
        String l = plain(html);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.*\\d) ([a-z]{2,3})$").matcher(l);
        return m.matches() ? m.group(1) + " " + m.group(2).toUpperCase(Locale.ROOT) : l;
    }

    /** Text from an extmetadata value: no tags, the common entities read, one line. */
    static String plain(String html) {
        if (html == null) return "";
        String s = html.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
        return s.replaceAll("\\s+", " ").trim();
    }

    static String cut(String s, int max) {
        if (s.length() <= max) return s;
        int sp = s.lastIndexOf(' ', max);
        return (sp > max / 2 ? s.substring(0, sp) : s.substring(0, max)).replaceAll("[\\s,.;:\\-]+$", "") + "\u2026";
    }

    private static String capitals(String s) {
        StringBuilder b = new StringBuilder(s.length());
        boolean start = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(start ? Character.toUpperCase(c) : c);
            start = c == ' ';
        }
        return b.toString();
    }

    private static String value(Map<?, ?> meta, String key) {
        return Json.str(Unsplash.map(meta, key), "value", null);
    }
}
