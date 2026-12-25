// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.keyboard;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.keyboard.KeyboardLanguage.ARABIC;
import static org.lumen.keyboard.KeyboardLanguage.KAZAKH;
import static org.lumen.keyboard.KeyboardLanguage.LATIN;
import static org.lumen.keyboard.KeyboardLanguage.RUSSIAN;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.graphics.Rect;
import android.os.LocaleList;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.ImageView;
import android.widget.TextView;

import com.android.inputmethod.leanback.R;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;

/** The languages of the keyboard as Android keeps them: what is on after the first start and a change of the system, and the screen for it. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "en-w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class, LanguagesTest.Keyboards.class})
public final class LanguagesTest {
    /** The keyboards that Android knows, and what it was told about the languages of ours. */
    @Implements(InputMethodManager.class)
    public static final class Keyboards {
        static InputMethodInfo ours;
        static boolean chosen;
        static Set<KeyboardLanguage> on;

        @Implementation
        protected List<InputMethodInfo> getInputMethodList() { return List.of(ours); }

        @Implementation
        protected List<InputMethodInfo> getEnabledInputMethodList() { return chosen ? List.of(ours) : List.of(); }

        /** Without a choice Android takes the language of the system, and says so only if it is asked for that. */
        @Implementation
        protected List<InputMethodSubtype> getEnabledInputMethodSubtypeList(InputMethodInfo i, boolean implicitly) {
            List<InputMethodSubtype> out = new ArrayList<>();
            for (KeyboardLanguage l : on.isEmpty() && implicitly ? EnumSet.of(LATIN) : on) out.add(ImeLanguages.subtype(ours, l));
            return out;
        }

        @Implementation
        protected void setExplicitlyEnabledInputMethodSubtypes(String id, int[] hashes) {
            assertThat(id).isEqualTo(ours.getId());
            on = EnumSet.noneOf(KeyboardLanguage.class);
            for (int h : hashes) on.add(KeyboardLanguage.ofSubtypeId(h));
        }
    }

    private final Application app = RuntimeEnvironment.getApplication();

    @Before
    public void theKeyboardOfTheImage() {
        NamedResources.use(R.class);
        ResolveInfo service = new ResolveInfo();
        service.serviceInfo = new ServiceInfo();
        service.serviceInfo.packageName = app.getPackageName();
        service.serviceInfo.name = "Keyboard";
        service.serviceInfo.applicationInfo = app.getApplicationInfo();
        List<InputMethodSubtype> subtypes = new ArrayList<>();
        for (KeyboardLanguage l : KeyboardLanguage.values())
            subtypes.add(new InputMethodSubtype.InputMethodSubtypeBuilder().setSubtypeId(l.subtypeId).setSubtypeLocale(l.subtypeLocale).build());
        Keyboards.ours = new InputMethodInfo(service, false, null, subtypes, 0, false);
        Keyboards.chosen = true;
        Keyboards.on = EnumSet.noneOf(KeyboardLanguage.class);
    }

    private void system(String... languages) {
        Locale[] l = new Locale[languages.length];
        for (int i = 0; i < l.length; i++) l[i] = new Locale(languages[i]);
        LocaleList.setDefault(new LocaleList(l));
        ImeLanguages.sync(app);
    }

    @Test
    public void theFirstStartAndANewLanguageOfTheSystem() {
        system("en");
        assertThat(Keyboards.on).containsExactly(LATIN, RUSSIAN);
        system("kk");
        assertThat(Keyboards.on).containsExactly(LATIN, RUSSIAN, KAZAKH);
        // what the user has turned off stays off
        Keyboards.on = EnumSet.of(LATIN);
        system("kk");
        assertThat(Keyboards.on).containsExactly(LATIN);
        system("ar");
        assertThat(Keyboards.on).containsExactly(LATIN, ARABIC);
    }

    @Test
    public void somebodyWithAnotherKeyboardIsLeftAlone() {
        Keyboards.chosen = false;
        system("ru");
        assertThat(Keyboards.on).isEmpty();
    }

    // ------------------------------------------------------------------ the screen
    private static ViewGroup rowOf(View v, String name) {
        if (v instanceof TextView && ((TextView) v).getText().toString().replace("\u200E", "").equals(name)) return (ViewGroup) v.getParent().getParent();
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) {
            ViewGroup r = rowOf(((ViewGroup) v).getChildAt(i), name);
            if (r != null) return r;
        }
        return null;
    }

    private static ImageView mark(ViewGroup row) {
        for (int i = 0; i < row.getChildCount(); i++) if (row.getChildAt(i) instanceof ImageView) return (ImageView) row.getChildAt(i);
        throw new AssertionError("no switch");
    }

    private static boolean says(View v, String text) {
        if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return true;
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) if (says(((ViewGroup) v).getChildAt(i), text)) return true;
        return false;
    }

    private static View open() {
        LanguagesActivity a = Robolectric.buildActivity(LanguagesActivity.class).setup().get();
        shadowOf(Looper.getMainLooper()).idle();
        return a.findViewById(android.R.id.content);
    }

    @Test
    public void okTurnsALanguageOnAndOff() {
        Keyboards.on = EnumSet.of(LATIN, RUSSIAN);
        View screen = open();
        ViewGroup arabic = rowOf(screen, "العربية"), russian = rowOf(screen, "Русский");
        assertThat(mark(arabic).getContentDescription().toString()).isEqualTo("btn_off");
        arabic.performClick();
        assertThat(Keyboards.on).containsExactly(LATIN, RUSSIAN, ARABIC);
        assertThat(mark(arabic).getContentDescription().toString()).isEqualTo("btn_on");
        arabic.performClick();
        russian.performClick();
        assertThat(Keyboards.on).containsExactly(LATIN);
        assertThat(says(screen, "lumen_languages_last")).isFalse();
        rowOf(screen, "English").performClick();
        assertWithMessage("one language stays on").that(Keyboards.on).containsExactly(LATIN);
        assertThat(says(screen, "lumen_languages_last")).isTrue();
    }

    /** In a language that is read from the right the rows stand at the right, and the switch is at their left end. */
    @Test
    public void theScreenIsMirroredInArabic() {
        for (String language : new String[] {"en", "ar"}) {
            RuntimeEnvironment.setQualifiers(language + "-w1920dp-h1080dp-mdpi");
            View screen = open();
            ViewGroup row = rowOf(screen, "Русский");
            Rect r = new Rect(0, 0, row.getWidth(), row.getHeight());
            ((ViewGroup) screen).offsetDescendantRectToMyCoords(row, r);
            boolean left = language.equals("en");
            assertWithMessage(language).that(r.left < screen.getWidth() - r.right).isEqualTo(left);
            assertWithMessage(language).that(mark(row).getLeft() > row.getWidth() / 2).isEqualTo(left);
        }
    }
}
