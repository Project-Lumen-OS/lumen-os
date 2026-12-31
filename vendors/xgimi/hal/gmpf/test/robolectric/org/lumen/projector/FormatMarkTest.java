// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmi.TvEvents;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.video.VideoFormat;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.testkit.OwnWindows;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The marks of a film on the gmpf projectors, from the vendor's TV event to the window: HDR10+ and the sound of Dolby. Their stock has no tip. HDR10 and HLG, which the vendor is asked for: LiveMenus. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class FormatMarkTest {
    static final String MARKS = "LumenVideoLogo";
    private static final String HDR10_PLUS = "lumen_m_fmt_hdr10_plus", DOLBY_AUDIO = "video_badge_dolby_audio";
    private static final int SOUND = 3;

    @Before public void aProjectorThatStarts() {
        NamedResources.use(R.class);
        Application app = RuntimeEnvironment.getApplication();
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(VideoFormat.class, "sOn", null);
        GmpfModules.videoFormat(app);
    }

    @After public void itsMarksGo() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
        ReflectionHelpers.setStaticField(VideoFormat.class, "sOn", null);
    }

    /** The vendor tells it, and the thread of the marks has heard of it. */
    private static void event(int type, String message) throws InterruptedException {
        TvEvents.dispatch(type, message);
        heard();
    }

    /** That thread has done what it was given, and what it wanted to show is there. */
    static void heard() throws InterruptedException {
        CountDownLatch heard = new CountDownLatch(1);
        Executor lane = ReflectionHelpers.getField(ReflectionHelpers.getStaticField(VideoFormat.class, "sOn"), "lane");
        lane.execute(heard::countDown);
        heard.await();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
    }

    @Test public void hdr10PlusHasItsMarkAtEveryStart() throws InterruptedException {
        for (String film : new String[] {"the first", "the second"}) {
            event(TvEvents.HDR, "Hdrtype:1");
            assertThat(OwnWindows.of(MARKS)).isNull();
            event(TvEvents.HDR, "Hdrtype:5");
            assertThat(OwnWindows.words(MARKS)).containsExactly(HDR10_PLUS);
            event(SOUND, "status:6");
            assertThat(OwnWindows.words(MARKS)).containsExactly(HDR10_PLUS, DOLBY_AUDIO).inOrder();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
            assertThat(OwnWindows.of(MARKS)).isNull();
            event(SOUND, "status:1");
            event(TvEvents.HDR, "Hdrtype:0");
            assertThat(OwnWindows.of(MARKS)).isNull();
        }
    }
}
