// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.menu.quick.FullLayout;
import org.lumen.menu.quick.Presentation;
import org.lumen.menu.quick.QuickLayout;
import org.lumen.menu.quick.QuickLayoutJson;

/** The menus that a user arranged with a released build, read after a row in them got another id. */
final class FormerIdsTest {
    private static final String FORMER = "settings.remote_quiet";
    private static final FeatureId ROW = FeatureId.SETTINGS_REMOTE_REMINDER, KEYS = FeatureId.SETTINGS_REMOTE_KEYS, REMOTE = FeatureId.SETTINGS_REMOTE;

    @Test void theQuickMenuShowsTheRowOfTodayInItsPlace() {
        QuickLayout l = QuickLayoutJson.parse("{\"v\": 1, \"density\": \"tiles\", \"items\": [{\"id\": \"eye\", \"as\": \"wide\"}, {\"id\": \"" + FORMER
                + "\", \"as\": \"round\"}, {\"id\": \"sound\", \"as\": \"small\"}], \"seen\": [\"eye\", \"" + FORMER + "\"]}");
        assertThat(l.items.get(1).id).isEqualTo(ROW.id);
        assertThat(l.items.get(1).as).isEqualTo(Presentation.ROUND);
        assertThat(l.items).hasSize(3);
        assertThat(l.seen).containsExactly("eye", ROW.id).inOrder();
        assertThat(QuickLayoutJson.write(l)).doesNotContain(FORMER);
    }

    @Test void allSettingsKeepsItsOrderAndWhatIsHidden() {
        List<FeatureId> group = Arrays.asList(REMOTE, KEYS, ROW);
        FullLayout moved = FullLayout.parse("{\"v\": 1, \"order\": {\"general\": [\"" + FORMER + "\", \"" + KEYS.id + "\", \"" + REMOTE.id + "\"]}, \"hidden\": []}");
        assertThat(moved.arrange("general", group)).containsExactly(ROW, KEYS, REMOTE).inOrder();
        FullLayout hidden = FullLayout.parse("{\"v\": 1, \"order\": {}, \"hidden\": [\"general/" + FORMER + "\"]}");
        assertThat(hidden.arrange("general", group)).containsExactly(REMOTE, KEYS).inOrder();
        assertThat(hidden.toggle("general", ROW).shown("general", ROW)).isTrue();
        assertThat(hidden.toggle("general", ROW).isEmpty()).isTrue();
    }

    @Test void theFormerSwitchAskedTheOppositeQuestion() {
        assertThat(FormerIds.now(FORMER)).isEqualTo(ROW.id);
        assertThat(FormerIds.now(KEYS.id)).isEqualTo(KEYS.id);
        assertThat(FormerIds.turned("on")).isEqualTo("off");
        assertThat(FormerIds.turned("off")).isEqualTo("on");
        assertThat(FormerIds.turned(null)).isNull();
        FormerIds.ALL.forEach((id, f) -> {
            assertThat(f.kind).isEqualTo(FeatureKind.TOGGLE);
            assertThat(FeatureId.of(id)).isNull();                    // no row of today has it
        });
    }
}
