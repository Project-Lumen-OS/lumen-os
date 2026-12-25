// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.google.common.truth.Truth.assertThat;

/** TvEvents: every sink hears every event in the order they were added, also after one that fails. */
public final class TvEventsTest {
    @Test
    void everySinkInOrder() {
        List<String> heard = new ArrayList<>();
        TvEvents.add((type, msg) -> heard.add("picture " + type + " " + msg));
        TvEvents.add((type, msg) -> { throw new IllegalStateException("not ready"); });
        TvEvents.add((type, msg) -> heard.add("sound " + type + " " + msg));

        TvEvents.dispatch(TvEvents.SIGNAL, "status:3");
        TvEvents.dispatch(TvEvents.PICTURE_MODE, null);

        assertThat(heard).containsExactly("picture 0 status:3", "sound 0 status:3", "picture 5 null", "sound 5 null").inOrder();
    }

    @Test
    void status() {
        assertThat(TvEvents.status("status:3")).isEqualTo(3);
        assertThat(TvEvents.status("status:1")).isEqualTo(1);
        assertThat(TvEvents.status(" status: 2 ")).isEqualTo(2);
        for (String s : new String[] {"x:0,state:0", "hdr:1", "status:", "status:on", "picturemode:3", "", null}) {
            assertThat(TvEvents.status(s)).isEqualTo(-1);
        }
    }
}
