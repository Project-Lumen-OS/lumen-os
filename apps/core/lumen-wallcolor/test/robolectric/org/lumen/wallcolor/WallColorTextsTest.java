// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.wallcolor;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.EnumMap;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** Every message of the wall colour adaptation has a text of its own. */
@RunWith(RobolectricTestRunner.class)
public final class WallColorTextsTest {
    @Test public void noTwoMessagesHaveOneText() {
        Map<WallColorMessage, Integer> texts = new EnumMap<>(WallColorMessage.class);
        for (WallColorMessage m : WallColorMessage.values()) texts.put(m, WallColorWindows.text(m));
        assertWithMessage("%s", texts).that(texts.values()).containsNoDuplicates();
    }
}
