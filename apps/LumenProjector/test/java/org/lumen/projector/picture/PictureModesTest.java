// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;

/** The reader of a model's picture modes: what it takes, and that a broken table is never half read. */
public final class PictureModesTest {
    private static final String TABLE = "# a comment\n\npicture.mode\tai\t10\timage_mode_ai\npicture.mode\tmovie\t1\n"
            + "picture.custom_base\tmovie\t1\tnode\npicture.color_temp\tstandard\t0\tnode\npicture.color_temp\tmovie\t16\n";

    @Test
    void theRowsNameAndSendTheValuesOfTheModel() {
        PictureModes m = PictureModes.parse(TABLE);
        assertThat(m.tokens(FeatureId.PICTURE_MODE)).containsExactly("ai", "movie").inOrder();
        assertThat(m.wire(FeatureId.PICTURE_MODE, "movie")).isEqualTo(1);
        assertThat(m.mode(1)).isEqualTo("movie");
        assertThat(m.token(FeatureId.PICTURE_COLOR_TEMP, 0)).isEqualTo("standard");
        assertThat(m.wire(FeatureId.PICTURE_COLOR_TEMP, "movie")).isEqualTo(16);
        assertThat(m.wires(FeatureId.PICTURE_MODE)).asList().containsExactly(10, 1).inOrder();
    }

    /** Whoever adds a model finds the row. */
    @Test
    void theRefusalNamesTheLine() {
        assertThat(assertThrows(IllegalArgumentException.class, () -> PictureModes.parse(TABLE + "picture.mode\tai\t11\n"))).hasMessageThat()
                .isEqualTo(PictureModes.ASSET + ":8: token ai twice in picture.mode");
    }

    @Test
    void whatTheModelDoesNotHaveHasNoNameAndNoValue() {
        PictureModes m = PictureModes.parse(TABLE);
        assertThat(m.mode(28)).isNull();
        assertThat(m.wire(FeatureId.PICTURE_MODE, "standard")).isNull();
        assertThat(m.wire(FeatureId.PICTURE_MODE, null)).isNull();
        assertThat(m.token(FeatureId.PICTURE_COLOR_TEMP, null)).isNull();
        assertThat(m.tokens(FeatureId.PICTURE_MEMC)).isEmpty();
        assertThat(PictureModes.parse("").tokens(FeatureId.PICTURE_MODE)).isEmpty();
    }

    @Test
    void aBrokenRowRefusesTheWholeTable() {
        String good = "picture.mode\tai\t10\n";
        for (String bad : new String[] {"picture.memc\toff\t0\n", good + "picture.mode\tai\t11\n", good + "picture.mode\tsport\t10\n",
                "picture.mode\tai\tten\n", "picture.mode\tai\t-1\n", "picture.mode\tAi\t10\n", "picture.mode\tai\n",
                "picture.mode\tai\t10\tnode\tmore\n", good + "picture.mode\n"}) {
            assertThrows(IllegalArgumentException.class, () -> PictureModes.parse(bad), bad);
        }
    }

    @Test
    void theAppSaysThatItHasNoTableAndKeepsTheOneItHad() {
        PictureModes.load(() -> new ByteArrayInputStream(TABLE.getBytes(StandardCharsets.UTF_8)));
        assertThat(PictureModes.model().mode(1)).isEqualTo("movie");
        assertThrows(IllegalStateException.class, () -> PictureModes.load(() -> { throw new FileNotFoundException(PictureModes.ASSET); }));
        assertThrows(IllegalStateException.class, () -> PictureModes.load(() -> new ByteArrayInputStream("picture.mode\n".getBytes(StandardCharsets.UTF_8))));
        assertWithMessage("the table before stays").that(PictureModes.model().mode(1)).isEqualTo("movie");
    }
}
