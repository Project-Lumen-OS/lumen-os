// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.eye.EyeMaskView;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** What the user is told, and where: a covered picture on the cover itself, a cover that failed in a dialog. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class, Stage.Clock.class})
public final class NoticeTest {
    private static final File RES = new File(System.getProperty("eyeguard.res"));
    private static final NuiState DOWN = NuiState.of("down", "stopped", true);

    private Application app;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        app.getApplicationInfo().flags |= ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_PERSISTENT;
    }

    @Test
    public void aCoveredPictureIsExplainedOnTheCoverAndNowhereElse() {
        Stage stage = new Stage(app);
        assertThat(new Cover(app).blank()).isTrue();
        Notice.show(app, GuardNotice.BLANKED_MASK, DOWN, BlankCause.NONE);
        stage.work();
        assertThat(stage.front()).isInstanceOf(CoverActivity.class);
        assertThat(stage.words()).isEqualTo("eye_blanked_mask");
        assertThat(stage.has(NoticeActivity.class)).isFalse();
        Notice.dismissBlanked();
        assertThat(stage.words()).isNull();
    }

    @Test
    public void aCoverThatFailedIsADialogWithItsButtonReady() {
        Stage stage = new Stage(app);
        for (int key : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK}) {
            Notice.show(app, GuardNotice.FAILED, DOWN, BlankCause.NONE);
            stage.work();
            assertThat(stage.front()).isInstanceOf(NoticeActivity.class);
            assertThat(stage.words()).isEqualTo("eye_failed");
            assertThat(stage.front().getCurrentFocus()).isInstanceOf(android.widget.Button.class);
            stage.front().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            stage.front().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
            stage.work();
            assertThat(stage.front()).isInstanceOf(Stage.TheApp.class);
        }
        Notice.show(app, GuardNotice.FAILED, DOWN, BlankCause.NONE);
        stage.work();
        Notice.dismissBlanked();                                               // the picture is guarded again
        stage.work();
        assertThat(stage.front()).isInstanceOf(Stage.TheApp.class);
    }

    /** Every reason has its own words in every language, and all of them can be read on both interfaces. */
    @Test
    public void everyReasonInEveryLanguage() throws Exception {
        Set<String> english = AppTexts.of(RES, "strings.xml", "").keySet();
        List<String> languages = AppTexts.languages(RES, "strings.xml");
        assertThat(languages).containsExactlyElementsIn(AppTexts.languages(new File(System.getProperty("eye.res")), "lumen_eye_strings.xml"));
        for (String language : languages) {
            Map<String, String> texts = AppTexts.of(RES, "strings.xml", language);
            assertWithMessage(language).that(texts.keySet()).isEqualTo(english);
            NamedResources.use(R.class);
            NamedResources.texts(texts);
            Set<String> all = new HashSet<>();
            for (BlankCause c : BlankCause.values()) all.add(Notice.text(app, GuardNotice.BLANKED, NuiKind.CARD, c));
            // armed and "did not confirm its start-up" have the same words
            assertWithMessage(language).that(all).hasSize(BlankCause.values().length - 1);
            for (NuiKind k : new NuiKind[] {NuiKind.MISSING, NuiKind.BAD, NuiKind.SETUP, NuiKind.DOWN, NuiKind.NOT_RUNNING}) {
                assertWithMessage(language + " " + k).that(all.add(Notice.text(app, GuardNotice.BLANKED_MASK, k, BlankCause.NONE))).isTrue();
            }
            all.add(texts.get("eye_foreign"));
            for (String screen : new String[] {"w1280dp-h720dp-land-hdpi", "w1280dp-h720dp-land-xxhdpi"}) {
                RuntimeEnvironment.setQualifiers((language.isEmpty() ? "en" : language) + "-" + screen);
                for (String text : all) {
                    assertWithMessage(language + ": " + text).that(text).doesNotContain("%1$s");
                    readable(language + " " + screen, text);
                }
            }
        }
    }

    private void readable(String what, String text) {
        int w = app.getResources().getDisplayMetrics().widthPixels, h = app.getResources().getDisplayMetrics().heightPixels;
        EyeMaskView v = new EyeMaskView(app, app.getText(R.string.eye_title), text, null);
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h);
        ViewGroup column = (ViewGroup) v.getChildAt(0);
        TextView words = (TextView) column.getChildAt(2);
        assertWithMessage(what + ": " + text).that(words.getText().toString()).isEqualTo(text);
        assertWithMessage(what + ": " + text).that(words.getLayout().getHeight()).isAtMost(words.getHeight());
        assertWithMessage(what + ": " + text).that(column.getTop()).isAtLeast(0);
        assertWithMessage(what + ": " + text).that(column.getBottom()).isLessThan(h);
        assertWithMessage(what + ": " + text).that(words.getRight()).isAtMost(column.getWidth());
    }
}
