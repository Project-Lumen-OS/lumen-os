// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import static com.google.common.truth.Truth.assertThat;

import android.os.SystemProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** An installation is told as one that has begun and one that is done, once each, whatever the screens and the network do. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class InstallNewsTest {
    private final List<String> taken = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean network = true;

    @Before
    public void aNewLumenOsLive() { SystemProperties.set("sys.lumen.dsu.told", ""); }

    /** Each screen has its own. */
    private InstallNews screen() {
        return new InstallNews(event -> {
            if (network) taken.add(event);
            return network;
        });
    }

    private static void tell(InstallNews screen, String... events) throws Exception { screen.tell(events).join(); }

    /** The installation runs on another screen than the one that starts it, and its end asked again for what the first had told. */
    @Test
    public void twoScreensTellItOnce() throws Exception {
        tell(screen(), InstallNews.BEGUN);
        assertThat(screen().heard()).isFalse();
        tell(screen(), InstallNews.BEGUN, InstallNews.DONE);
        tell(screen(), InstallNews.BEGUN, InstallNews.DONE);
        assertThat(taken).containsExactly("live_install", "live_installed").inOrder();
        assertThat(screen().heard()).isTrue();
    }

    @Test
    public void whatNobodyHeardIsToldLater() throws Exception {
        network = false;
        tell(screen(), InstallNews.BEGUN);
        assertThat(screen().heard()).isFalse();
        network = true;
        tell(screen(), InstallNews.BEGUN, InstallNews.DONE);
        assertThat(taken).containsExactly("live_install", "live_installed").inOrder();
    }

    /** It failed, and the user tries once more: it is still the one projector that gets Lumen OS. */
    @Test
    public void aSecondTryIsNoSecondInstallation() throws Exception {
        tell(screen(), InstallNews.BEGUN);
        tell(screen(), InstallNews.BEGUN);
        assertThat(taken).containsExactly("live_install");
    }
}
