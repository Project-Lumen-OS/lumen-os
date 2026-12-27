// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** The format of the signal that the picture page names (stock PictureUtils.getCurrentHdrType over the vendor's getHdrType), and the kind of content that the lists of modes ask about. */
final class HdrFormatTest {
    @Test void whatTheVendorsNumbersMean() {
        // every vendor value of every model (Z9X / Play 6 IGmpf 620, HB / MT9681 projectors GmTvManager 78)
        Object[][] table = {
                {null, null, null}, {-1, null, null}, {0, HdrFormat.SDR, ContentKind.SDR}, {1, HdrFormat.HDR10, ContentKind.HDR10},
                {2, HdrFormat.DOLBY_VISION, ContentKind.DOLBY}, {3, HdrFormat.HDR, ContentKind.HDR}, {4, HdrFormat.HLG, ContentKind.HDR},
                {5, HdrFormat.HDR10_PLUS, ContentKind.HDR}, {6, HdrFormat.HDR_VIVID, ContentKind.HDR_VIVID}, {7, HdrFormat.HDR, ContentKind.HDR},
        };
        for (Object[] r : table) {
            Integer t = (Integer) r[0];
            assertWithMessage("format of " + t).that(HdrFormat.ofHdrType(t)).isEqualTo(r[1]);
            assertWithMessage("kind of " + t).that(ContentKind.of(HdrFormat.ofHdrType(t), false)).isEqualTo(r[2]);
        }
    }

    @Test void everyFormatHasItsOwnName() {
        // HDR10+ is never named HDR10 (4PDA report: HDR10+ films shown as HDR10)
        assertWithMessage("HDR10+ has its own label").that(HdrFormat.HDR10_PLUS.label.equals(HdrFormat.HDR10.label)).isFalse();
        Map<String, String> texts = Strings.of("values");
        String[] shown = {"SDR", "HDR", "HDR10", "HDR10+", "HLG", "Dolby Vision", "HDR Vivid"};
        for (HdrFormat f : HdrFormat.values()) {
            assertWithMessage("the name of " + f).that(texts.get(f.label)).isEqualTo(shown[f.ordinal()]);
        }
        // the quick menu picture tile names every HDR kind after the mode (2026-12-07), SDR stays bare
        for (HdrFormat f : HdrFormat.values()) assertWithMessage("tile names " + f).that(f.namedOnTile()).isEqualTo(f != HdrFormat.SDR);
        assertWithMessage("tile pattern: mode (format)").that(texts.get("lumen_m_mode_with_format")).isEqualTo("%1$s (%2$s)");
    }

    @Test void theFormatIsPartOfWhatWasRead() {
        MenuState st = MenuState.builder().format(HdrFormat.DOLBY_VISION).build();
        assertWithMessage("format carried").that(st.format()).isEqualTo(HdrFormat.DOLBY_VISION);
        assertWithMessage("merge keeps the format").that(st.with(MenuState.builder().build()).format()).isEqualTo(HdrFormat.DOLBY_VISION);
        assertWithMessage("merge takes a new format").that(st.with(MenuState.builder().format(HdrFormat.HLG).build()).format()).isEqualTo(HdrFormat.HLG);
        assertWithMessage("not read = null").that(MenuState.builder().build().format()).isNull();
        assertWithMessage("toString names it").that(st.toString().contains("format DOLBY_VISION")).isTrue();
    }
}
