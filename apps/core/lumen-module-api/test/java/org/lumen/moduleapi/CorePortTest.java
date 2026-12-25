// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import static com.google.common.truth.Truth.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** CorePort: how a module reads an answer of Core, also one that is not there or has something else under the key. */
public final class CorePortTest {
    private static Map<String, Object> answer(Object value) {
        Map<String, Object> r = new HashMap<>();
        r.put("k", value);
        r.put(CoreProtocol.KEY_OK, value);
        return r;
    }

    @Test
    public void onlyTrueIsTrue() {
        assertThat(CorePort.ok(answer(true))).isTrue();
        assertThat(CorePort.b(answer(true), "k")).isTrue();
        for (Object no : new Object[] {false, "true", 1, null}) {
            assertThat(CorePort.ok(answer(no))).isFalse();
            assertThat(CorePort.b(answer(no), "k")).isFalse();
        }
        assertThat(CorePort.ok(null)).isFalse();
        assertThat(CorePort.b(null, "k")).isFalse();
    }

    @Test
    public void numbers() {
        assertThat(CorePort.i(answer(7), "k", -1)).isEqualTo(7);
        assertThat(CorePort.i(answer(7L), "k", -1)).isEqualTo(7);
        assertThat(CorePort.i(answer("7"), "k", -1)).isEqualTo(-1);
        assertThat(CorePort.i(answer(7), "other", -1)).isEqualTo(-1);
        assertThat(CorePort.i(null, "k", -1)).isEqualTo(-1);
    }
}
