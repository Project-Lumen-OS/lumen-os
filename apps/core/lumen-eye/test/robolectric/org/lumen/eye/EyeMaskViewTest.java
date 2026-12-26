// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.eye;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppTexts;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The eye protection window as it is drawn: in every language, on the 1080p and on the 4K interface. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34)
public final class EyeMaskViewTest {
    private static final File OWN = new File(System.getProperty("eye.res")), PROJECTOR = new File(System.getProperty("projector.res"));
    /** 1920 x 1080 and 3840 x 2160. */
    private static final String[] SCREENS = {"w1280dp-h720dp-land-hdpi", "w1280dp-h720dp-land-xxhdpi"};

    private static EyeMaskView window(String screen, String language, CharSequence text, CharSequence hint) {
        RuntimeEnvironment.setQualifiers((language.isEmpty() ? "en" : language) + "-" + screen);
        Application app = RuntimeEnvironment.getApplication();
        EyeMaskView v = new EyeMaskView(app, "Title", text, hint);
        int w = app.getResources().getDisplayMetrics().widthPixels, h = app.getResources().getDisplayMetrics().heightPixels;
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        return v;
    }

    private static List<TextView> texts(View v) {
        List<TextView> out = new ArrayList<>();
        if (v instanceof TextView) out.add((TextView) v);
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) out.addAll(texts(((ViewGroup) v).getChildAt(i)));
        return out;
    }

    private static Rect place(ViewGroup window, View v) {
        Rect r = new Rect(0, 0, v.getWidth(), v.getHeight());
        window.offsetDescendantRectToMyCoords(v, r);
        return r;
    }

    /** Every line of every text stands on the screen, and none of them on another one. */
    private static void readable(String what, EyeMaskView v) {
        Rect screen = new Rect(0, 0, v.getWidth(), v.getHeight()), last = null;
        for (TextView t : texts(v)) {
            Rect r = place(v, t);
            assertWithMessage(what + ": \"" + t.getText() + "\" is on the screen " + r).that(screen.contains(r)).isTrue();
            assertWithMessage(what + ": \"" + t.getText() + "\" has room for all its lines").that(t.getLayout().getHeight()).isAtMost(t.getHeight());
            assertWithMessage(what + ": \"" + t.getText() + "\" is not cut").that(t.getLayout().getEllipsisCount(t.getLineCount() - 1)).isEqualTo(0);
            if (last != null) assertWithMessage(what + ": \"" + t.getText() + "\" is below the text before it").that(r.top).isAtLeast(last.bottom);
            last = r;
        }
    }

    @Test
    public void everyLanguageSaysWhyThePictureIsGoneAndWhatTheKeysDo() throws Exception {
        List<String> languages = AppTexts.languages(OWN, "lumen_eye_strings.xml");
        assertThat(languages).containsExactlyElementsIn(AppTexts.languages(PROJECTOR, "strings_gmpf_base.xml"));
        for (String l : languages) {
            Map<String, String> own = AppTexts.of(OWN, "lumen_eye_strings.xml", l), app = AppTexts.of(PROJECTOR, "strings_gmpf_base.xml", l);
            for (String gear : new String[] {"eye_mask_hint_gear_held", "eye_mask_hint_gear"}) {
                for (String s : SCREENS) {
                    EyeMaskView v = window(s, l, own.get("lumen_eye_person"), app.get("eye_mask_hint") + " · " + app.get(gear));
                    assertThat(texts(v)).hasSize(3);
                    readable(l + " " + s, v);
                }
            }
        }
    }

    /** A reason of LumenEyeGuard in a long language takes more lines than the words for a person. */
    @Test
    public void aLongReasonIsNotCut() {
        String text = "Le programme de détection de personnes ne fonctionne pas. ".repeat(12).trim();
        for (String s : SCREENS) {
            EyeMaskView v = window(s, "fr", text, null);
            assertThat(texts(v).get(1).getLineCount()).isGreaterThan(3);
            readable(s, v);
        }
    }

    @Test
    public void withoutKeysThereIsNoHint() {
        assertThat(texts(window(SCREENS[0], "", "Text", null))).hasSize(2);
    }

    /** Black to the edges, the disc above the middle as on stock, on both screens. */
    @Test
    public void blackWithTheEyeOnItsDisc() {
        for (String s : SCREENS) {
            EyeMaskView v = window(s, "", "Text", "Hint");
            float k = v.getWidth() / 1920f;
            Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            assertThat(b.getPixel(0, 0)).isEqualTo(Color.BLACK);
            assertThat(b.getPixel(b.getWidth() - 1, b.getHeight() - 1)).isEqualTo(Color.BLACK);
            Rect disc = place(v, ((ViewGroup) v.getChildAt(0)).getChildAt(0));
            assertThat(disc.width()).isEqualTo(Math.round(128 * k));
            assertThat(disc.centerX()).isEqualTo(v.getWidth() / 2);
            assertThat(disc.centerY() / k).isWithin(100f).of(400f);
            int pupil = b.getPixel(disc.centerX(), Math.round(disc.centerY() + 64f * k / 24f)), rim = b.getPixel(disc.left + Math.round(8 * k), disc.centerY());
            assertThat(pupil).isEqualTo(0xFF929292);
            assertThat(rim).isEqualTo(0xFF242424);
        }
    }
}
