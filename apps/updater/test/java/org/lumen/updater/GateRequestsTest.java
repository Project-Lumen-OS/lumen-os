// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The updater asks the boot gate of the image through a property, and init starts what belongs to its value. A request that
 * the image does not know would wait for an answer that never comes. The answers: tools/devices/test/lumen_ota_test.sh and
 * lumen_ota_finish_test.sh.
 */
public final class GateRequestsTest {
    @Test
    void theImageKnowsEveryRequest() throws IOException {
        Map<String, String> starts = new HashMap<>();
        String trigger = "";
        for (String l : Files.readAllLines(Path.of(System.getProperty("lumen.gsi"), "release/ota/image/lumen_ota.rc"))) {
            if (l.startsWith("on ")) trigger = l.substring(3).trim();
            else if (l.trim().startsWith("start ")) starts.put(trigger, l.trim().substring(6));
        }
        assertWithMessage("a fresh look before an install").that(starts).containsEntry("property:" + Preflight.REQUEST + "=probe", "lumen_ota_decide");
        assertWithMessage("the last copy").that(starts).containsEntry("property:" + Finish.REQUEST + "=" + Finish.REQUEST_VALUE, "lumen_ota_finish");
        assertWithMessage("a newer Lumen OS Live").that(starts).containsEntry("property:" + LiveNext.REQUEST + "=" + LiveNext.REQUEST_VALUE, "lumen_ota_next");
        assertThat(Finish.ANSWER).isEqualTo("sys.lumen.ota.finish");
        assertThat(LiveNext.ANSWER).isEqualTo("sys.lumen.ota.next");
    }
}
