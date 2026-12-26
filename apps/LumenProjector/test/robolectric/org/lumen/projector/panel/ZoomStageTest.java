// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.R;
import org.lumen.projector.geometry.LensSpot;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.Legible;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;

/** The words of the zoom screen on every kind of projector, on the 1080p and on the 4K interface: each language has room for them. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class ZoomStageTest {
    private static final File PARTS = new File(System.getProperty("projector.parts"));
    private static final String[] SCREENS = {"w1280dp-h720dp-land-hdpi", "w1280dp-h720dp-land-xxhdpi"};
    private static final PictureSpot MOVED = PictureSpot.of(new int[] {700, 216, 3772, 216, 3772, 1944, 700, 1944}, 3840, 2160, PictureSpot.LEFT | PictureSpot.UP);

    private static Context language(String screen, String language) throws Exception {
        RuntimeEnvironment.setQualifiers((language.isEmpty() ? "en" : language) + "-" + screen);
        Application app = RuntimeEnvironment.getApplication();
        NamedResources.use(R.class);
        Legible.inter(new File(System.getProperty("projector.font")));
        File modules = new File(PARTS.getParentFile().getParentFile(), "core");
        List<File> res = new ArrayList<>(List.of(new File(PARTS, "zoom/res")));
        for (File m : modules.listFiles()) if (new File(m, "res").isDirectory()) res.add(new File(m, "res"));
        NamedResources.texts(AppTexts.shown(language, res.toArray(new File[0])));
        return app;
    }

    /** A Z9X past its lens, an X50 whose lens moves, a Play 6 with the question of its reset, an RS30 with its longest lines. */
    private static ZoomStage[] kinds(Context c) {
        ZoomStage z9x = new ZoomStage(c, ZoomStage.Pages.TABS), x50 = new ZoomStage(c, ZoomStage.Pages.TABS), play6 = new ZoomStage(c, ZoomStage.Pages.BOTH),
                rs30 = new ZoomStage(c, ZoomStage.Pages.POSITION);
        z9x.scale(1, 13, 49, 130, 132);
        z9x.zoom(20, 49, true);
        z9x.picture(MOVED);
        x50.resetKey(KeyCap.HOLD_MENU);
        x50.scale(1, 95, 135, 207, 209);
        x50.zoom(40, 135, false);
        x50.lens(LensSpot.of("0,0.5", "0.99,0", 0, LensSpot.Motion.MOVES));
        x50.positionText(c.getString(R.string.lumen_position), c.getString(R.string.lumen_fine_steps_gear_key_normal));
        x50.page(true);
        play6.scale(0, 0, 20, 0, 0);
        play6.zoom(4, 20, true);
        play6.picture(MOVED);
        rs30.resetKey(ZoomStage.NO_KEY);
        rs30.positionText(c.getString(R.string.lumen_m_zoom_move), c.getString(R.string.lumen_m_move_hint));
        rs30.picture(MOVED);
        return new ZoomStage[] {z9x, x50, play6, rs30};
    }

    private static void lay(View v, Context c) {
        int w = c.getResources().getDisplayMetrics().widthPixels, h = c.getResources().getDisplayMetrics().heightPixels;
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
    }

    private static void assertFits(View v, String where) {
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) assertFits(((ViewGroup) v).getChildAt(i), where);
        if (!(v instanceof TextView)) return;
        TextView t = (TextView) v;
        assertWithMessage(where + ": " + t.getText()).that(t.getPaint().measureText(t.getText().toString())).isAtMost(t.getWidth() + 1f);
    }

    @Test public void everyLanguageHasRoomForItsWords() throws Exception {
        List<String> languages = AppTexts.languages(new File(PARTS, "zoom/res"), "strings_zoom.xml");
        assertWithMessage("languages").that(languages).hasSize(18);
        for (String screen : SCREENS) {
            for (String l : languages) {
                Context c = language(screen, l);
                int n = 0;
                for (ZoomStage s : kinds(c)) {
                    String where = l + " kind " + n++ + " on " + screen;
                    lay(s, c);
                    assertFits(s, where);
                    View keys = ReflectionHelpers.getField(s, "guide");
                    assertWithMessage(where + ": the keys").that(keys.getMeasuredWidth()).isLessThan(s.getWidth());
                    View last = ((ViewGroup) keys).getChildAt(((ViewGroup) keys).getChildCount() - 1);
                    assertWithMessage(where + ": the last key").that(last.getRight()).isAtMost(keys.getWidth());
                }
            }
        }
    }
}
