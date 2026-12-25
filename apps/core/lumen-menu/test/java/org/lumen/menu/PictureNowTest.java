// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;

import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** What the vendor's answer about the picture mode is called. */
class PictureNowTest {
    private static final PictureNow.Modes TABLE = Map.of(10, "ai", 1, "standard", 26, "hdr_vivid")::get;

    private static PictureNow of(Integer raw, boolean game, String dolby) { return PictureNow.of(raw, game, TABLE, Set.of(40), dolby); }

    @Test void theModelsOwnModes() {
        assertThat(of(1, false, null).kind).isEqualTo(PictureNow.Kind.STOCK);
        assertThat(of(1, false, null).token).isEqualTo("standard");
        assertThat(of(10, false, null).token).isEqualTo("ai");
        assertThat(of(17, false, null).token).isEqualTo("ai");              // a scene of the AI mode is the AI mode
        assertThat(of(17, false, null).effective()).isEqualTo(17);
    }

    @Test void theGamePictureHasANameWhateverTheVendorAnswers() {
        for (PictureNow p : new PictureNow[] {of(4, false, null), of(1, true, null), of(null, true, null), of(1, true, "dolby_dark")}) {
            assertThat(p.kind).isEqualTo(PictureNow.Kind.GAME);
            assertThat(p.token).isEqualTo("game");
            assertThat(p.effective()).isEqualTo(4);
        }
    }

    @Test void aModeOfTheUserIsOneTheListNames() {
        assertThat(of(40, false, null).kind).isEqualTo(PictureNow.Kind.USER);
        assertThat(of(40, false, null).token).isEqualTo("custom_40");
        assertThat(of(41, false, null).kind).isEqualTo(PictureNow.Kind.OTHER);
        assertThat(of(41, false, null).token).isEqualTo("other");
        assertThat(of(18, false, null).kind).isEqualTo(PictureNow.Kind.OTHER);
    }

    @Test void aSceneOfTheAiModeIsNeverAModeOfTheUser() {
        for (int scene = PictureNow.AI_ID; scene <= PictureNow.AI_LAST; scene++) {
            assertThat(of(scene, false, null).token).isEqualTo("ai");
            assertThat(PictureNow.plain(scene)).isEqualTo(PictureNow.AI_ID);
            // a model without the AI mode does not know the scene either
            assertThat(PictureNow.of(scene, false, id -> null, Set.of(scene), null).kind).isEqualTo(PictureNow.Kind.OTHER);
        }
        assertThat(PictureNow.plain(9)).isEqualTo(9);
        assertThat(PictureNow.plain(18)).isEqualTo(18);
    }

    @Test void theVendorsAnswerToANewModeIsHeldAgainstTheTable() {
        assertThat(PictureNow.free(41, TABLE)).isTrue();
        for (int id : new int[] {-1, 1, 4, 10, 16, 26}) assertThat(PictureNow.free(id, TABLE)).isFalse();
        assertThat(PictureNow.free(16, id -> null)).isFalse();
    }

    @Test void theStockListGivesTheIdsOfTheUser() {
        assertThat(CustomModes.parse("[{\"pictureName\":\"Kino\",\"value\":51},{\"pictureName\":\"Tag\",\"value\":53}]").ids()).containsExactly(51, 53);
        assertThat(CustomModes.NONE.ids()).isEmpty();
    }

    @Test void dolbyVisionAndNoAnswer() {
        assertThat(of(1, false, "dolby_dark").kind).isEqualTo(PictureNow.Kind.DOLBY);
        assertThat(of(1, false, "dolby_dark").token).isEqualTo("dolby_dark");
        assertThat(of(null, false, null).kind).isEqualTo(PictureNow.Kind.UNREAD);
        assertThat(of(null, false, null).token).isNull();
    }
}
