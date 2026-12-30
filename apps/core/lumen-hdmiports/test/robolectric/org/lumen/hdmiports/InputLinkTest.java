// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmiports;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.app.Application;
import android.content.Intent;
import android.media.tv.TvContract;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.FakePorts;
import org.lumen.testkit.LateTvProvider;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.concurrent.CompletionException;

/** An input that somebody opens early after the start. The TV provider is not there yet, and Lumen Home stood still for seconds because it was asked. */
@RunWith(RobolectricTestRunner.class)
public final class InputLinkTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Before public void aProjectorThatHasJustStarted() { LateTvProvider.install(); }

    @Test public void nobodyWaitsForTheTvProvider() {
        Intent i = InputLink.view(FakePorts.id(1));
        assertThat(LateTvProvider.typeOf(app, i)).isEqualTo("vnd.android.cursor.item/channel");       // the one of the viewer's filter
        assertThat(i.getAction()).isEqualTo(Intent.ACTION_VIEW);
        assertThat(i.getData()).isEqualTo(TvContract.buildChannelUriForPassthroughInput(FakePorts.id(1)));
        assertThat(InputLink.view(i.getData()).filterEquals(i)).isTrue();
    }

    /** What the class is for: the same link without its type. */
    @Test public void aLinkWithoutATypeWaits() {
        Intent bare = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(FakePorts.id(1)));
        assertThat(assertThrows(CompletionException.class, () -> LateTvProvider.typeOf(app, bare))).hasMessageThat().contains("waits for the TV provider");
    }
}
