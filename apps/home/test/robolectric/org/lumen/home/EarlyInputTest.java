// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.media.tv.TvContract;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.home.data.Card;
import org.lumen.home.data.InputSource;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.LateTvProvider;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/** OK on an input card right after the start: Home opens it at once and does not stand still until the TV provider of Android is there. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class EarlyInputTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Test public void anInputOpensBeforeTheTvProviderIsThere() {
        LateTvProvider.install();
        for (String pkg : new String[] {InputSource.TVINPUT_PKG, "com.example.tuner"}) {
            Card k = new Card(Card.INPUT, FakePorts.id(1), "HDMI 1");
            k.pkg = pkg;
            k.intent = TvContract.buildChannelUriForPassthroughInput(k.id).toString();
            assertThat(Launch.open(app, k)).isTrue();
            Intent i = shadowOf(app).getNextStartedActivity();
            assertThat(LateTvProvider.typeOf(app, i)).isEqualTo(TvContract.Channels.CONTENT_ITEM_TYPE);
            assertThat(i.getDataString()).isEqualTo(k.intent);
            assertThat(i.getPackage()).isEqualTo(pkg.equals(InputSource.TVINPUT_PKG) ? pkg : null);
        }
    }
}
