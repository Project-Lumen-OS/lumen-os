// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * HdmiFocus against the stock HDMI player: every resume requests the focus (GAIN, usage MEDIA, content MOVIE, the
 * values of xhplayer InputActivity's AudioFocusRequest), a stop abandons it once, a stop without a resume does
 * nothing.
 */
public final class HdmiFocusTest {
    @Test
    void asTheStockPlayer() {
        // stock values: AudioFocusRequest.Builder(1), AudioAttributes usage 1, content type 3
        assertWithMessage("focus gain").that(HdmiFocus.GAIN).isEqualTo(1);
        assertWithMessage("usage media").that(HdmiFocus.USAGE_MEDIA).isEqualTo(1);
        assertWithMessage("content movie").that(HdmiFocus.CONTENT_MOVIE).isEqualTo(3);

        HdmiFocus f = new HdmiFocus();
        assertWithMessage("stop before any resume").that(f.onStop()).isEqualTo(HdmiFocus.NONE);
        assertWithMessage("first resume requests").that(f.onResume()).isEqualTo(HdmiFocus.REQUEST);
        assertWithMessage("held after the request").that(f.held()).isTrue();
        assertWithMessage("a second resume requests again (stock asks on every resume)").that(f.onResume()).isEqualTo(HdmiFocus.REQUEST);
        assertWithMessage("stop abandons").that(f.onStop()).isEqualTo(HdmiFocus.ABANDON);
        assertWithMessage("not held after the stop").that(f.held()).isFalse();
        assertWithMessage("a second stop does nothing").that(f.onStop()).isEqualTo(HdmiFocus.NONE);
        // the viewer comes back (HOME, then the input again): resume, stop, resume
        assertWithMessage("back to the front requests again").that(f.onResume()).isEqualTo(HdmiFocus.REQUEST);
        assertWithMessage("leaving again abandons").that(f.onStop()).isEqualTo(HdmiFocus.ABANDON);
    }
}
