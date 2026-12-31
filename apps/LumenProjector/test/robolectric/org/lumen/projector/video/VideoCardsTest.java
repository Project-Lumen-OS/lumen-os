// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.video;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.text.Layout;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.video.VideoFormatRules.Badge;
import org.lumen.projector.video.VideoFormatRules.Format;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.OwnWindows;
import org.lumen.ui.Inter;
import org.lumen.ui.theme.Ui;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import org.w3c.dom.NodeList;

/**
 * The cards of a video format start as they are drawn (VideoCards, with Inter and the app's own texts): in every
 * language, on the 1080p and on the 4K interface, no letter leaves its card, every mark goes by itself after its three
 * seconds, HDR10+ gets its own screen tip when it follows HDR10, and its mark after that, and HDR10 and HLG have a mark at every start.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class VideoCardsTest {
    private static final File RES = new File(System.getProperty("projector.parts"), "video-format/res");
    /** The interface at 1920 x 1080 and at 3840 x 2160, both at the density of the projectors. */
    static final String[] SCREENS = {"w1280dp-h720dp-land-hdpi", "w1280dp-h720dp-land-xxhdpi"};
    static final String TIP = "LumenVideoTip", MARKS = "LumenVideoLogo";
    /** An alpha that counts as drawn, and one that only the fill of a card has (its border is thinner). */
    private static final int INK = 48, FILL = 240;

    private Application app;

    @Before public void setUp() { app = RuntimeEnvironment.getApplication(); }

    @After public void tearDown() { reset(app); }

    /** The app starts on {@code screen} in {@code language} ("" = English). */
    static Application start(String screen, String language) throws Exception {
        RuntimeEnvironment.setQualifiers((language.isEmpty() ? "en" : language) + "-" + screen);
        Application app = RuntimeEnvironment.getApplication();
        reset(app);
        app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;          // as its manifest says
        NamedResources.use(R.class);
        NamedResources.texts(texts(language));
        assertThat(app.getAssets().addAssetPath(fonts().getPath())).isGreaterThan(0);
        return app;
    }

    /** No card on screen, nothing of an earlier test kept. */
    static void reset(Application app) {
        ReflectionHelpers.callStaticMethod(VideoCards.class, "closeTip",
                ReflectionHelpers.ClassParameter.from(android.content.Context.class, app));
        VideoCards.hideBadges(app);
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(VideoFormat.class, "sOn", null);
        idle(0);
    }

    static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    // ------------------------------------------------------------------ the app's own files

    /** The languages of the cards by the name of their folder: "" is values/, "pt-rBR" values-pt-rBR/. */
    static List<String> languages() {
        List<String> out = new ArrayList<>();
        for (File d : RES.listFiles()) {
            if (new File(d, "strings_video.xml").isFile()) out.add(d.getName().replaceFirst("^values-?", ""));
        }
        out.sort(null);
        return out;
    }

    /** The texts of the cards in {@code language}, English where it has none, as Android looks them up. The formats have their names from the menu. */
    static Map<String, String> texts(String language) throws Exception {
        Map<String, String> out = new TreeMap<>();
        List<File> files = new ArrayList<>(List.of(new File(System.getProperty("projector.menu.texts")), new File(RES, "values/strings_video.xml")));
        if (!language.isEmpty()) files.add(new File(RES, "values-" + language + "/strings_video.xml"));
        for (File f : files) {
            NodeList all = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getElementsByTagName("string");
            for (int i = 0; i < all.getLength(); i++) {
                out.put(all.item(i).getAttributes().getNamedItem("name").getNodeValue(),
                        all.item(i).getTextContent().replace("\\'", "'").replace("\\\"", "\""));
            }
        }
        return out;
    }

    /** An asset path with the font of the app. */
    private static File fonts() throws Exception {
        byte[] font = Files.readAllBytes(new File(System.getProperty("projector.font")).toPath());
        File zip = File.createTempFile("fonts", ".zip");
        zip.deleteOnExit();
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(zip))) {
            ZipEntry e = new ZipEntry("assets/" + Inter.ASSET);
            CRC32 crc = new CRC32();
            crc.update(font);
            e.setMethod(ZipEntry.STORED);
            e.setSize(font.length);
            e.setCrc(crc.getValue());
            z.putNextEntry(e);
            z.write(font);
        }
        return zip;
    }

    // ------------------------------------------------------------------ what is on screen

    /** The letters of {@code card} stay on its fill, are not cut, and the card is on the screen. */
    private static void fits(String what, View card, Rect ink) {
        int w = card.getWidth(), h = card.getHeight();
        Bitmap letters = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888), fill = letters.copy(letters.getConfig(), true);
        Drawable shape = card.getBackground();
        card.setBackground(null);
        Canvas onto = new Canvas(letters);
        onto.translate(-card.getScrollX(), -card.getScrollY());                      // as the window draws it
        card.draw(onto);
        shape.setBounds(0, 0, w, h);
        shape.draw(new Canvas(fill));
        card.setBackground(shape);
        ink.set(w, h, 0, 0);
        int outside = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (Color.alpha(letters.getPixel(x, y)) < INK) continue;
                ink.union(x, y, x + 1, y + 1);
                if (Color.alpha(fill.getPixel(x, y)) < FILL) outside++;
            }
        }
        assertWithMessage(what + ": letters drawn").that(ink.width()).isGreaterThan(0);
        assertWithMessage(what + ": pixels of its letters outside of the card").that(outside).isEqualTo(0);
        for (TextView t : OwnWindows.shown(card)) {
            Layout l = t.getLayout();
            assertWithMessage(what + ": height of \"" + t.getText() + "\"").that(l.getHeight())
                    .isAtMost(t.getHeight() - t.getPaddingTop() - t.getPaddingBottom());
            for (int i = 0; i < l.getLineCount(); i++) {
                assertWithMessage(what + ": line " + i + " of \"" + t.getText() + "\"").that(l.getLineMax(i)).isAtMost(l.getWidth());
                assertWithMessage(what + ": nothing left out").that(l.getEllipsisCount(i)).isEqualTo(0);
            }
        }
        DisplayMetrics screen = card.getResources().getDisplayMetrics();
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) card.getRootView().getLayoutParams();
        assertWithMessage(what + ": on the screen").that(lp.x + card.getRootView().getWidth()).isAtMost(screen.widthPixels);
        assertWithMessage(what + ": on the screen").that(lp.y + card.getRootView().getHeight()).isAtMost(screen.heightPixels);
    }

    // ------------------------------------------------------------------ the tests

    /** A name that begins at the edge of its mark has its first letter on the round end of the capsule. */
    @Test
    public void theNameOfAMarkIsInItsMiddle() throws Exception {
        assertThat(languages().size()).isGreaterThan(16);
        for (String screen : SCREENS) {
            for (String language : languages()) {
                for (Badge b : Badge.values()) {
                    app = start(screen, language);
                    VideoCards.badge(app, b);
                    idle(100);
                    List<TextView> all = OwnWindows.shown(OwnWindows.of(MARKS));
                    assertThat(all).hasSize(1);
                    TextView mark = all.get(0);
                    String what = b + " (" + language + ", " + screen + ")";
                    assertWithMessage(what).that(mark.getLineCount()).isEqualTo(1);
                    Rect ink = new Rect();
                    fits(what, mark, ink);
                    int left = ink.left, right = mark.getWidth() - ink.right;
                    assertWithMessage(what + ": free on the left " + left + ", on the right " + right)
                            .that(Math.abs(left - right)).isAtMost(Ui.px(app, 4));
                }
            }
        }
    }

    @Test
    public void theScreenTipHoldsItsTextInEveryLanguage() throws Exception {
        for (String screen : SCREENS) {
            for (String language : languages()) {
                app = start(screen, language);
                VideoCards.tip(app, Format.IMAX_ENHANCED);                       // the longest name
                idle(100);
                View card = OwnWindows.of(TIP);
                assertThat(OwnWindows.shown(card)).hasSize(4);
                fits("screen tip (" + language + ", " + screen + ")", card, new Rect());
            }
        }
    }

    /** The words of the six tips are the same but for this one. */
    @Test
    public void theTipSaysWhichFormatItIsFor() throws Exception {
        Map<Format, String> names = Map.of(Format.HDR10, "HDR10", Format.HDR10_PLUS, "HDR10+", Format.HLG, "HLG", Format.HDR_VIVID, "HDR Vivid",
                Format.DOLBY_VISION, "Dolby Vision", Format.IMAX_ENHANCED, "IMAX Enhanced");
        app = start(SCREENS[0], "");
        for (Format f : Format.values()) {
            VideoCards.tip(app, f);
            idle(100);
            assertThat(OwnWindows.words(TIP).get(0)).isEqualTo(names.get(f));
            assertThat(OwnWindows.words(TIP).get(1)).isEqualTo("Adjust the screen");
        }
    }

    @Test
    public void everyMarkGoesByItself() throws Exception {
        for (Badge b : Badge.values()) {
            app = start(SCREENS[0], "");
            VideoCards.badge(app, b);
            idle(VideoFormatRules.BADGE_MS - 100);
            assertThat(OwnWindows.words(MARKS)).hasSize(1);
            idle(200);
            assertWithMessage(b + " after its time").that(OwnWindows.of(MARKS)).isNull();
        }
    }

    /** The sound of a film is recognised after its picture: each mark has its own three seconds. */
    @Test
    public void aSecondMarkDoesNotHoldTheFirst() throws Exception {
        app = start(SCREENS[0], "");
        VideoCards.badge(app, Badge.DOLBY_VISION);
        idle(2_000);
        VideoCards.badge(app, Badge.DOLBY_ATMOS);
        idle(500);
        assertThat(OwnWindows.words(MARKS)).containsExactly("Dolby Vision", "Dolby Atmos").inOrder();
        idle(1_000);
        assertThat(OwnWindows.words(MARKS)).containsExactly("Dolby Atmos");
        idle(2_000);
        assertThat(OwnWindows.of(MARKS)).isNull();
    }

    /** What getHdrType answers. */
    private int hdrType;

    /** The app of an X50, whose stock has a tip for every format. */
    private void anX50() throws Exception {
        app = start(SCREENS[0], "");
        VideoFormat.install(app, VideoFormatRules.Model.parse("<feature key=\"display_picture_mode_version\" value=\"3\"/>"
                + "<feature key=\"support_dolby_vision\" value=\"true\"/><feature key=\"capacity_hdr_screen\" value=\"63\"/>"),
                Runnable::run, new VideoFormat.Hal() {
                    @Override public int hdrType() { return hdrType; }
                    @Override public int dolbyDefaultMode() { return 0; }
                    @Override public void setDolbyDefaultMode(int mode) { assertThat(hdrType).isEqualTo(2); }
                    @Override public int audioOutput() { return 0; }
                    @Override public int soundProcessType() { return 0; }
                });
    }

    /** The vendor sees a signal of this type and says so. */
    private void signal(int type) {
        hdrType = type;
        VideoFormat.onTvEvent(VideoFormatRules.EVENT_HDR_TYPE, "Hdrtype:" + type);
    }

    /** It has loaded the picture of the signal, which takes a second or two. */
    private static void pictureMode() { VideoFormat.onTvEvent(VideoFormatRules.EVENT_PICTURE_MODE, "picturemode:24"); }

    /** Every tip has had its one time. */
    private void tipsAreOver() {
        for (Format f : Format.values()) app.getSharedPreferences(VideoFormat.PREFS, 0).edit().putBoolean(f.key(), true).commit();
    }

    /** "The tag for regular HDR10 content is still not populating": after the one tip nothing ever named HDR10 or HLG again. */
    @Test
    public void hdr10AndHlgHaveTheirMarkAtEveryStart() throws Exception {
        anX50();
        tipsAreOver();
        for (int film = 0; film < 2; film++) {
            for (Object[] f : new Object[][] {{1, "HDR10"}, {4, "HLG"}}) {
                signal((int) f[0]);
                idle(500);
                pictureMode();
                assertThat(OwnWindows.of(MARKS)).isNull();
                idle(600);
                assertThat(OwnWindows.words(MARKS)).containsExactly(f[1]);
                idle(VideoFormatRules.BADGE_MS);
                assertThat(OwnWindows.of(MARKS)).isNull();
                signal(0);
                idle(2_000);
                assertWithMessage("SDR after " + f[1]).that(OwnWindows.of(MARKS)).isNull();
            }
        }
    }

    @Test
    public void aFilmThatOnlyBeginsAsHdr10IsNotNamedSo() throws Exception {
        anX50();
        tipsAreOver();
        for (Object[] f : new Object[][] {{5, "HDR10+"}, {2, "Dolby Vision"}}) {
            signal(1);
            idle(800);
            signal((int) f[0]);
            for (int t = 0; t < 2_500; t += 100) {
                idle(100);
                assertThat(OwnWindows.words(MARKS)).containsExactly(f[1]);
            }
            idle(1_000);
            assertThat(OwnWindows.of(MARKS)).isNull();
        }
        signal(1);
        idle(500);
        signal(0);
        idle(2_000);
        assertWithMessage("over before it was named").that(OwnWindows.of(MARKS)).isNull();
    }

    /** The picture mode, on which the tip of HDR10 waits, comes before or after the second in which the signal settles. */
    @Test
    public void theMarkOfThePictureNeverStandsWithTheTip() throws Exception {
        for (int later : new int[] {300, 1_600}) {
            anX50();
            app.getSharedPreferences(VideoFormat.PREFS, 0).edit().clear().commit();
            signal(1);
            idle(later);
            if (later > VideoFormatRules.SETTLE_MS) assertThat(OwnWindows.words(MARKS)).containsExactly("HDR10");
            pictureMode();
            for (int t = 0; t < VideoFormatRules.TIP_MS - 100; t += 100) {
                idle(100);
                assertThat(OwnWindows.words(TIP).get(0)).isEqualTo("HDR10");
                assertWithMessage("the picture mode after " + later).that(OwnWindows.of(MARKS)).isNull();
            }
            idle(300);
            assertThat(OwnWindows.of(TIP)).isNull();
            signal(1);
            idle(1_100);
            assertWithMessage("the next film").that(OwnWindows.words(MARKS)).containsExactly("HDR10");
        }
    }

    /** A signal without a picture mode after it, so without a tip. */
    @Test
    public void aTipThatNeverCameKeepsNoMarkAway() throws Exception {
        anX50();
        signal(1);
        idle(1_100);
        assertThat(OwnWindows.of(TIP)).isNull();
        assertThat(OwnWindows.words(MARKS)).containsExactly("HDR10");
    }

    /** What the vendor sends for a film whose HDR10+ data comes a moment after its HDR10 picture: "the card of HDR10+ does not come at all". */
    @Test
    public void hdr10PlusAfterHdr10HasItsOwnTip() throws Exception {
        anX50();
        signal(1);
        pictureMode();
        idle(1_000);
        View first = OwnWindows.of(TIP);
        assertThat(OwnWindows.words(TIP).get(0)).isEqualTo("HDR10");
        signal(5);
        pictureMode();
        idle(100);
        assertThat(OwnWindows.of(TIP)).isNotSameInstanceAs(first);
        assertThat(OwnWindows.words(TIP).get(0)).isEqualTo("HDR10+");
        assertWithMessage("the tip stands where the mark would").that(OwnWindows.of(MARKS)).isNull();
        idle(VideoFormatRules.TIP_MS - 200);
        assertThat(OwnWindows.of(TIP)).isNotNull();                                  // its whole time, not the rest of HDR10's
        idle(200);
        assertThat(OwnWindows.of(TIP)).isNull();
        signal(0);
        signal(5);
        idle(100);
        assertThat(OwnWindows.of(TIP)).isNull();                                     // once for good, as stock
        assertWithMessage("the next film").that(OwnWindows.words(MARKS)).containsExactly("HDR10+");
    }
}
