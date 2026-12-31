// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.lumen.projector.Mt9681Evening;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.signal.Rate;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalValues;

/** What the signal panel takes from the vendor of an MT9681 projector about the film of an app. */
public final class Mt9681SignalReaderTest extends Mt9681Evening {
    @Before public void projector() { on("g0111"); }

    /** The answer with the input {@code port} on screen, after {@code calls} to the vendor. */
    private static SignalValues film(int port, String... calls) {
        List<SignalValues> got = new ArrayList<>();
        FakeVendor.asked();
        new Mt9681SignalReader(Set::of).read(List.of(SignalItem.VIDEO), port, got::add);
        settle();
        assertThat(sentOf("getVideoInfo")).containsExactlyElementsIn(calls);
        assertThat(got).hasSize(1);
        return got.get(0);
    }

    private static void nothing(String what, SignalValues v) {
        assertWithMessage(what).that(List.of(v.videoWidth, v.videoHeight, v.videoRate)).containsExactly(0, 0, Rate.NONE).inOrder();
    }

    @Test public void oneCallTellsTheSizeAndTheRate() {
        FakeVendor.answersStruct("getVideoInfo", 3840, 2176, 23976, 0, 0);
        SignalValues v = film(APPS, "getVideoInfo");
        assertThat(List.of(v.videoWidth, v.videoHeight, v.videoRate)).containsExactly(3840, 2176, Rate.milli(23976)).inOrder();
        assertWithMessage("no input").that(v.width).isEqualTo(0);
    }

    @Test public void whatIsNoAnswerTellsNothing() {
        FakeVendor.answers("getVideoInfo", 0, 1, 6 * Integer.BYTES, 3840, 2176, 23976, 0, 0);
        nothing("not ok", film(APPS, "getVideoInfo"));
        FakeVendor.answers("getVideoInfo", 0, 0);
        nothing("nothing in it", film(APPS, "getVideoInfo"));
        FakeVendor.answersStruct("getVideoInfo", 3840, 2160, 6000, 1, 0);
        nothing("that is the input", film(HDMI_2));
    }
}
