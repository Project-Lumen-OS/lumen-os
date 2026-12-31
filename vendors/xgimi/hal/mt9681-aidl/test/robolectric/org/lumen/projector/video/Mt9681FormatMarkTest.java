// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.video;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import java.time.Duration;

import org.junit.After;
import org.junit.Test;
import org.lumen.hdmi.TvEvents;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.testkit.OwnWindows;
import org.robolectric.util.ReflectionHelpers;

/** The marks of HDR10+, HDR10 and HLG on every MT9681 projector, from the vendor's TV event to the window. The tip before them: VideoCardsTest. */
public final class Mt9681FormatMarkTest extends Mt9681Evening {
    private static final String MARKS = "LumenVideoLogo";

    private static void nothingLeft() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10));
        ReflectionHelpers.setStaticField(VideoFormat.class, "sOn", null);
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
    }

    @After public void itsMarksGo() { nothingLeft(); }

    private static void event(String message) {
        VideoFormat.onTvEvent(TvEvents.HDR, message);
        settle();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
    }

    @Test public void hdr10PlusHasItsMark() {
        for (String m : MODELS) {
            on(m);
            nothingLeft();
            Mt9681VideoFormat.install(app);
            settle();
            sent();
            event("Hdrtype:1");
            assertWithMessage(m).that(OwnWindows.of(MARKS)).isNull();
            event("Hdrtype:5");
            assertWithMessage(m).that(OwnWindows.words(MARKS)).containsExactly("lumen_m_fmt_hdr10_plus");
            assertWithMessage(m + ": the vendor is told nothing").that(sent()).isEmpty();
        }
    }

    @Test public void hdr10AndHlgHaveTheirMark() {
        for (String m : MODELS) {
            on(m);
            nothingLeft();
            Mt9681VideoFormat.install(app);
            settle();
            sent();
            for (int type : new int[] {HDR10, HLG}) {
                content(type);
                event("Hdrtype:" + type);
                pass(VideoFormatRules.SETTLE_MS);
                assertWithMessage(m).that(OwnWindows.words(MARKS)).containsExactly(type == HDR10 ? "lumen_m_fmt_hdr10" : "lumen_m_fmt_hlg");
                pass(VideoFormatRules.BADGE_MS);
                assertWithMessage(m).that(OwnWindows.of(MARKS)).isNull();
            }
            assertWithMessage(m + ": the vendor is told nothing").that(sent()).isEmpty();
        }
    }
}
