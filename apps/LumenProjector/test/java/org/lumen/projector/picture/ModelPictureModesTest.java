// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.aipq.DolbyMode;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;

/**
 * The picture modes of every projector of the gmpf families against its own menu. An option without a value could not be
 * chosen, a value of another tree would be kept by the vendor in the user's stock settings.
 */
public final class ModelPictureModesTest {
    private static final List<FeatureId> LISTS = List.of(FeatureId.PICTURE_MODE, FeatureId.PICTURE_CUSTOM_BASE, FeatureId.PICTURE_COLOR_TEMP);

    private static PictureModes of(String model) { return ModelTables.modes(ModelTables.gmpfModels().get(model)); }

    @Test
    void everyModelHasATableWithExactlyTheOptionsOfItsMenu() {
        Map<String, String> models = ModelTables.gmpfModels();
        assertThat(models.keySet()).containsAtLeast("g0058", "g0063", "g0070", "g0082", "g0113", "g0130", "g0147");
        for (Map.Entry<String, String> m : models.entrySet()) {
            assertWithMessage(m.getKey() + " ships " + PictureModes.ASSET).that(m.getValue()).isNotNull();
            MenuProfile menu = ModelTables.menu(m.getKey());
            PictureModes modes = ModelTables.modes(m.getValue());
            for (FeatureId f : LISTS) {
                List<String> options = new ArrayList<>(menu.has(f) ? menu.options(f) : List.of());
                options.removeIf(o -> DolbyMode.mode(o) >= 0);                    // these two are no value of setPictureMode
                assertWithMessage(m.getKey() + " " + f + " in " + m.getValue()).that(modes.tokens(f)).containsExactlyElementsIn(options).inOrder();
            }
            assertWithMessage(m.getKey() + ": the game picture is the vendor's own").that(modes.mode(4)).isNull();
        }
    }

    @Test
    void theModelWithoutAnImageAgreesWithItsMenuToo() {
        PictureModes modes = ModelTables.modes("devices/g0092/hal/picture_modes.tsv");
        for (FeatureId f : LISTS) assertThat(modes.tokens(f)).containsExactlyElementsIn(ModelTables.menu("g0092").options(f)).inOrder();
        assertWithMessage("1 is Movie on this tree").that(modes.mode(1)).isNull();
    }

    @Test
    void oneValueHasTheNameThatTheTreeOfTheModelGivesIt() {
        assertThat(of("g0082").mode(1)).isEqualTo("standard");
        assertThat(of("g0130").mode(1)).isEqualTo("standard");
        assertThat(of("g0147").mode(1)).isEqualTo("movie");
        assertWithMessage("the sister of the G0147 has Standard there").that(of("g0113").mode(1)).isEqualTo("standard");
        assertThat(of("g0058").mode(1)).isEqualTo("movie");
        for (String rs20 : List.of("g0063", "g0086", "g0070")) {
            assertWithMessage(rs20 + " has no Standard").that(of(rs20).wire(FeatureId.PICTURE_MODE, "standard")).isNull();
            assertThat(of(rs20).mode(1)).isEqualTo("movie");
            assertThat(of(rs20).mode(7)).isEqualTo("tv");
            assertThat(of(rs20).mode(0)).isEqualTo("gorgeous");
            assertThat(of(rs20).mode(27)).isEqualTo("filmmaker");
            for (int left : new int[] {2, 38, 39}) assertWithMessage(rs20 + ": " + left + " is never sent").that(of(rs20).mode(left)).isNull();
        }
    }

    @Test
    void dynamicsAndBalanceOfTheZ6XProAreSentWithTheirOwnValues() {
        assertThat(of("g0147").wire(FeatureId.PICTURE_MODE, "bright")).isEqualTo(28);
        assertThat(of("g0147").mode(28)).isEqualTo("bright");
        assertThat(of("g0147").wire(FeatureId.PICTURE_COLOR_TEMP, "balanced")).isEqualTo(17);
        assertThat(of("g0147").wire(FeatureId.PICTURE_COLOR_TEMP, "movie")).isEqualTo(16);
    }

    @Test
    void theZ6xOfTheFifthGenerationHasTheLightModesOfItsOwnTree() {
        assertThat(of("g0113").wires(FeatureId.PICTURE_COLOR_TEMP)).asList().containsExactly(9, 24);
        assertThat(of("g0113").wire(FeatureId.PICTURE_COLOR_TEMP, "soft")).isEqualTo(9);
        assertThat(of("g0113").wire(FeatureId.PICTURE_COLOR_TEMP, "d65")).isEqualTo(24);
        assertWithMessage("HDR Vivid is not in its tree").that(of("g0113").mode(26)).isNull();
    }
}
