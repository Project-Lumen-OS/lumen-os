// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;

import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.R;
import org.lumen.qr.QrView;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.page.PillButton;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The card of "Support the project": a phone gets to the right page, and OK takes the card away. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class SupportActivityTest {
    @Before
    public void texts() { NamedResources.use(R.class); }

    private static <T extends View> List<T> all(View v, Class<T> kind) {
        List<T> out = new ArrayList<>();
        if (kind.isInstance(v)) out.add(kind.cast(v));
        if (v instanceof ViewGroup g) for (int i = 0; i < g.getChildCount(); i++) out.addAll(all(g.getChildAt(i), kind));
        return out;
    }

    @Test
    public void theCodeIsThePageInTheLanguageOfTheUser() {
        assertThat(SupportActivity.address("ru")).isEqualTo("https://lumen-os.net/#donate");
        assertThat(SupportActivity.address("uk")).isEqualTo("https://lumen-os.net/#donate");
        assertThat(SupportActivity.address("de")).isEqualTo("https://lumen-os.net/en/#donate");
    }

    @Test
    public void okOnTheCardTakesItAway() {
        SupportActivity card = Robolectric.buildActivity(SupportActivity.class).setup().get();
        View root = card.getWindow().getDecorView();
        List<QrView> codes = all(root, QrView.class);
        assertThat(codes).hasSize(1);
        assertThat(codes.get(0).getContentDescription().toString()).isEqualTo("https://lumen-os.net/en/#donate");
        List<PillButton> buttons = all(root, PillButton.class);
        assertThat(buttons).hasSize(1);
        assertThat(buttons.get(0).hasFocus()).isTrue();
        buttons.get(0).performClick();
        assertThat(card.isFinishing()).isTrue();
    }
}
