// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.EnumMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** The update screen in Lumen OS Live: a check and its answer for every state, never a job screen. */
public final class LiveScreenTest {
    @Test
    void everyState() {
        Map<UpdateState, LiveScreen> want = new EnumMap<>(UpdateState.class);
        want.put(UpdateState.IDLE, LiveScreen.CURRENT);
        want.put(UpdateState.CHECKING, LiveScreen.CHECKING);
        want.put(UpdateState.AVAILABLE, LiveScreen.NEWER);
        // an offer the installed system had paused or downloaded is still only news in Lumen OS Live
        want.put(UpdateState.PAUSED, LiveScreen.NEWER);
        want.put(UpdateState.DOWNLOADED, LiveScreen.NEWER);
        // only an update job reaches these; in Lumen OS Live none runs, so they show the running version
        want.put(UpdateState.DOWNLOADING, LiveScreen.CURRENT);
        want.put(UpdateState.INSTALLING, LiveScreen.CURRENT);
        want.put(UpdateState.READY, LiveScreen.CURRENT);
        want.put(UpdateState.ERROR, LiveScreen.ERROR);
        for (UpdateState s : UpdateState.values()) assertWithMessage("%s", s).that(LiveScreen.of(s)).isEqualTo(want.get(s));
    }
}
