// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.LumenTheme;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** The page of an install that has stopped, as it is drawn: whoever fills a USB stick reads there which file is missing, whole and in every language. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, application = Application.class, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class FailedPageTest {
    private static final String FILE = "lumen-play-21-arm64-v8a.apk", KEY = "a".repeat(64);          // the longest name in the list of the server
    private static final File[] RES = {new File(System.getProperty("lumen.root"), "apps/core/lumen-common-strings/res"),
            new File(System.getProperty("lumen.root"), "apps/store/res")};
    private static final PassportView.Extras NOTHING = new PassportView.Extras() {
        @Override public Bitmap art(Catalog.Art a) { return null; }

        @Override public boolean coreRows() { return false; }

        @Override public Released released(Access.Offer o) { return null; }
    };

    private final Application app = RuntimeEnvironment.getApplication();

    @Before public void names() { NamedResources.use(R.class); }

    private static Card failed(Card.Why why) throws Exception {
        Catalog.Module m = Catalog.parse("{\"format\": 4, \"serial\": 1, \"modules\": [{\"id\": \"sample\", \"package\": \"org.lumen.module.sample\", \"kind\": \"module\""
                + ", \"level\": \"optional\", \"name\": {\"en\": \"Sample\"}, \"builds\": [{\"version_code\": 1, \"version_name\": \"1.0\", \"url\": \"https://store.invalid/apk/" + FILE
                + "\", \"sha256\": \"" + KEY + "\", \"size\": 9, \"signer\": \"" + KEY + "\", \"models\": [\"*\"], \"min_os\": \"1.0.10\", \"min_os_code\": 1}]}]}", KEY).modules.get(0);
        return new Card(Access.decide(m, new Access.Unit("g0111", 1, 1), Access.ABSENT, KEY), "", Card.Op.failed(why));
    }

    private static TextView with(View v, String text) {
        if (v instanceof TextView t && t.getText().toString().equals(text)) return t;
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) {
            TextView t = with(g.getChildAt(i), text);
            if (t != null) return t;
        }
        return null;
    }

    @Test public void itNamesTheFileThatTheStickDoesNotHave() throws Exception {
        List<String> languages = AppTexts.languages(RES[1], "strings.xml");
        assertWithMessage("languages").that(languages.size()).isAtLeast(18);
        for (String language : languages) {
            NamedResources.texts(AppTexts.shown(language, RES));
            for (Card.Why why : new Card.Why[] {Card.Why.STICK, Card.Why.SPACE}) {
                Card card = failed(why);
                DetailView page = new DetailView(app, LumenTheme.DARK, "en", card, NOTHING, (a, c) -> { });
                page.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY));
                page.layout(0, 0, 1920, 1080);
                String says = DetailView.why(app, card), at = language + ": " + says;
                assertWithMessage(at).that(says.contains(FILE)).isEqualTo(why == Card.Why.STICK);
                TextView title = with(page, says);
                assertWithMessage(at).that(title).isNotNull();
                assertWithMessage(at).that(title.getLineCount()).isAtMost(2);
                assertWithMessage(at + " is cut").that(title.getLayout().getEllipsisCount(title.getLineCount() - 1)).isEqualTo(0);
                View column = (View) title.getParent().getParent(), block = (View) column.getParent();
                assertWithMessage(at + ": the steps under it").that(column.getHeight()).isAtLeast(((ViewGroup) column).getChildAt(2).getBottom());
                assertWithMessage(at + ": the facts").that(with(page, FILE) != null).isEqualTo(why == Card.Why.STICK);
                assertWithMessage(at + ": over the columns").that(block.getBottom()).isAtMost(StoreStyle.COLS_Y_FAILED);
                for (int i = page.indexOfChild(block) + 1; i < page.getChildCount(); i++) {
                    View under = page.getChildAt(i);
                    assertWithMessage(at + ": a column").that(under.getTop()).isEqualTo(StoreStyle.COLS_Y_FAILED);
                    under.measure(View.MeasureSpec.makeMeasureSpec(under.getWidth(), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
                    assertWithMessage(at + ": what stands in the column " + i).that(under.getMeasuredHeight()).isAtMost(under.getHeight());
                }
            }
        }
    }
}
