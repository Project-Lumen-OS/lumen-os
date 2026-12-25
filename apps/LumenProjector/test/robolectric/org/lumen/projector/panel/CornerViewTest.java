// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;

import java.io.File;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.CornerSession;
import org.lumen.projector.geometry.Corners;
import org.lumen.projector.geometry.CornersIo;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The picture of the four corners as it is drawn, on the 1080p and on the 4K interface, in every language. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class CornerViewTest {
    private static final File PARTS = new File(System.getProperty("projector.parts"));
    private static final String[] SCREENS = {"w1280dp-h720dp-land-hdpi", "w1280dp-h720dp-land-xxhdpi"};
    private static final int W = 3840, H = 2160;

    /** A session that stands at the whole picture. */
    private static CornerSession session() {
        CornersIo io = new CornersIo() {
            @Override public boolean open(String who) { return true; }

            @Override public Corners read() {
                return new Corners(W, H, W - 1, H - 1).set(Corners.TR, W - 1, 0).set(Corners.BR, W - 1, H - 1).set(Corners.BL, 0, H - 1);
            }

            @Override public boolean check(Corners c) { return true; }

            @Override public int apply(Corners c) { return 0; }

            @Override public String reset() { return null; }

            @Override public boolean close(String who, boolean moved) { return true; }

            @Override public boolean badReply(Throwable t) { return false; }
        };
        CornerSession s = new CornerSession(new CardVendor<CornersIo>() {
            @Override public boolean ready() { return true; }

            @Override public boolean run(Job<CornersIo> job) {
                try {
                    job.run(io);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                return true;
            }
        }, new CornerSession.Card() {
            @Override public void changed() { }

            @Override public void refused(CornerSession.Why why, int rule) { throw new AssertionError(why); }

            @Override public void failed(CornerSession.Why why) { throw new AssertionError(why); }

            @Override public void resetFirst(CornerSession.Why why) { throw new AssertionError(why); }

            @Override public void limit() { }

            @Override public void reset() { }

            @Override public void saved() { }
        }, () -> 1, ms -> { }, line -> { });
        s.start();
        return s;
    }

    private static CornerView window(String screen, String language, CornerSession session) throws Exception {
        RuntimeEnvironment.setQualifiers((language.isEmpty() ? "en" : language) + "-" + screen);
        Application app = RuntimeEnvironment.getApplication();
        NamedResources.use(R.class);
        Legible.inter(new File(System.getProperty("projector.font")));
        File apps = PARTS.getParentFile().getParentFile();
        NamedResources.texts(AppTexts.shown(language, new File(apps, "core/lumen-common-strings/res"), new File(PARTS, "corners/res")));
        CornerView v = new CornerView(app, R.string.lumen_manual_keystone, session);
        int w = app.getResources().getDisplayMetrics().widthPixels, h = app.getResources().getDisplayMetrics().heightPixels;
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        return v;
    }

    private static Bitmap drawn(CornerView v) {
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        b.eraseColor(Color.MAGENTA);                                              // the film below
        v.draw(new Canvas(b));
        return b;
    }

    /** The edge of the window is the edge of the picture on the wall: a mark that began further inside would leave the film larger than the screen. */
    @Test public void theMarksBeginAtTheVeryFirstPixel() throws Exception {
        for (String screen : SCREENS) {
            CornerSession s = session();
            CornerView v = window(screen, "", s);
            for (int corner = 0; corner < 4; corner++) {
                Bitmap b = drawn(v);
                int right = b.getWidth() - 1, bottom = b.getHeight() - 1;
                int[] at = {b.getPixel(0, 0), b.getPixel(right, 0), b.getPixel(right, bottom), b.getPixel(0, bottom)};
                for (int i = 0; i < 4; i++) assertWithMessage(screen + " corner " + i).that(at[i]).isEqualTo(i == corner ? PanelTheme.ACCENT : Color.WHITE);
                int x = b.getWidth() / 3, y = b.getHeight() / 3;
                for (int edge : new int[] {b.getPixel(x, 0), b.getPixel(x, bottom), b.getPixel(0, y), b.getPixel(right, y)}) assertThat(edge).isEqualTo(Color.WHITE);
                s.nextCorner();
            }
        }
    }

    /** The grid and the chart hide the film, which may be dark at its edges; the two other views are there to see it. */
    @Test public void twoViewsHideTheFilmAndTwoShowIt() throws Exception {
        CornerView v = window(SCREENS[0], "", session());
        CornerView.Look look = CornerView.Look.GRID;
        for (boolean film : new boolean[] {false, false, true, true}) {
            v.show(look);
            assertWithMessage(look.name()).that(drawn(v).getPixel(300, 200) == Color.MAGENTA).isEqualTo(film);
            look = look.next();
        }
        assertThat(look).isEqualTo(CornerView.Look.GRID);
    }

    @Test public void theCardSaysAllItsKeysInEveryLanguage() throws Exception {
        List<String> languages = AppTexts.languages(new File(PARTS, "corners/res"), "strings_corners.xml");
        assertThat(languages).hasSize(18);
        for (String screen : SCREENS) {
            for (String language : languages) {
                CornerView v = window(screen, language, session());
                for (CornerView.Line line : v.lines()) assertWithMessage(language + " on " + screen).that(line.fit(v.inner)).isEqualTo(line.text);
            }
        }
    }
}
