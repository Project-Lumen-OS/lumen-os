// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.model;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.lumen.aipq.DolbyMode;
import org.lumen.hal.GmpfModel;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.projector.picture.ModelTables;
import org.lumen.projector.picture.PictureModes;
import org.lumen.projector.picture.PictureSequences;
import org.lumen.projector.picture.ProPictureSequences;

/**
 * The tables that each MT9681 projector ships against its own menu. A row that the table does not have would be drawn and then
 * refused, and one that the menu does not have could not be found.
 */
public final class StockTablesTest {
    private static final FeatureId[] LIGHT = {FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_BLACK_TUNING};

    private interface Check { void on(String model, MenuProfile menu, ModelMenu table, PictureModes modes); }

    private static void everyModel(Check check) {
        Map<String, String> rows = ModelTables.shipped(ModelMenu.ROWS), modes = ModelTables.shipped(PictureModes.ASSET);
        assertThat(rows.keySet()).containsAtLeast("g0100", "g0104", "g0109", "g0111", "g0115", "g0153", "g0155", "g0168", "g0170", "g0171", "h0062");
        rows.forEach((model, file) -> {
            MenuProfile menu = ModelTables.menu(model);
            PictureModes own = ModelTables.modes(modes.get(model));
            ModelMenu table = ModelMenu.parse(ModelTables.text(file), own).get(menu.model());
            assertWithMessage(model + ": " + menu.model() + " in " + file).that(table).isNotNull();
            check.on(model, menu, table, own);
        });
    }

    private static List<String> options(MenuProfile menu, FeatureId f) { return menu.has(f) ? menu.options(f) : List.of(); }

    private static <T> List<T> those(Collection<T> all, Predicate<T> which) {
        List<T> out = new ArrayList<>();
        for (T t : all) if (which.test(t)) out.add(t);
        return out;
    }

    @Test
    void theAdapterKnowsTheModel() {
        everyModel((model, menu, table, modes) -> assertWithMessage(model).that(GmpfModel.of(model, menu.model(), "")).isNotNull());
    }

    @Test
    void thePictureOptionsAreThoseOfTheMenu() {
        everyModel((model, menu, table, modes) -> {
            List<String> list = new ArrayList<>(table.pictureTokens());
            if (table.dolbyModes) list.addAll(List.of(DolbyMode.token(DolbyMode.BRIGHT), DolbyMode.token(DolbyMode.DARK)));
            assertWithMessage(model + " picture modes").that(options(menu, FeatureId.PICTURE_MODE)).containsExactlyElementsIn(list).inOrder();
            assertWithMessage(model + " bases").that(table.pictureTokens()).containsAtLeastElementsIn(options(menu, FeatureId.PICTURE_CUSTOM_BASE));
            assertWithMessage(model + " colour temperatures").that(options(menu, FeatureId.PICTURE_COLOR_TEMP))
                    .containsExactlyElementsIn(modes.tokens(FeatureId.PICTURE_COLOR_TEMP)).inOrder();
            for (int mode : modes.wires(FeatureId.PICTURE_COLOR_TEMP)) assertWithMessage(model + " light source mode").that(ProPictureSequences.COLOR_TEMP_MODES).contains(mode);
            assertWithMessage(model + " gamut").that(options(menu, FeatureId.PICTURE_GAMUT))
                    .containsExactlyElementsIn(those(PictureSequences.GAMUT.all(), table::gamut)).inOrder();
            assertWithMessage(model + " 3D").that(options(menu, FeatureId.PICTURE_3D)).containsExactlyElementsIn(table.threeD).inOrder();
            assertWithMessage(model + " original frame").that(options(menu, FeatureId.PICTURE_MEMC).contains("original")).isEqualTo(table.originalFrame());
        });
    }

    @Test
    void theLightRowsAreThoseOfTheMenu() {
        everyModel((model, menu, table, modes) -> {
            for (FeatureId row : LIGHT) assertWithMessage("%s: the menu has %s, and so has the row light of its stock_rows.tsv", model, row).that(menu.has(row)).isEqualTo(table.light != null && table.light.has(row));
            assertWithMessage(model + " iris").that(options(menu, FeatureId.PICTURE_IRIS)).containsExactlyElementsIn(table.light == null ? List.of() : table.light.irisTokens()).inOrder();
            assertWithMessage(model + " one iris for SDR and one for HDR").that(menu.has(FeatureId.PICTURE_IRIS_FORMAT)).isEqualTo(menu.has(FeatureId.PICTURE_IRIS));
            assertWithMessage(model + " light at f/5.5 and f/7").that(menu.has(FeatureId.PICTURE_IRIS_LIGHT)).isEqualTo(table.light != null && table.light.narrowLight());
        });
    }

    /** The line under the option says in which formats it holds DBLE. */
    @Test
    void theMenuSaysWhereDbleIsHeld() {
        everyModel((model, menu, table, modes) -> assertWithMessage(model).that(menu.dbleInEveryFormat()).isEqualTo(table.dbleInEveryFormat()));
    }

    @Test
    void aRowThatTheModelDoesNotHaveIsInNoMenu() {
        everyModel((model, menu, table, modes) -> {
            for (FeatureId row : table.absent()) assertWithMessage("%s: the menu has %s, which is absent in its stock_rows.tsv", model, row).that(menu.has(row)).isFalse();
            for (FeatureId row : ModelMenu.MOVES.keySet()) if (!table.proven().contains(row)) assertWithMessage("%s: the menu has %s, which is not proven in its stock_rows.tsv: off until its stock was read", model, row).that(menu.has(row)).isFalse();
        });
    }

    /** Its settings app and its SystemUI are builds of XGIMI's, and somebody has read both. */
    @Test
    void everythingThatMovesIsProvenOnTheDangbei() {
        everyModel((model, menu, table, modes) -> {
            if (model.equals("g0153")) assertThat(table.proven()).containsExactlyElementsIn(ModelMenu.MOVES.keySet());
        });
    }

    /** Their stock says 0 or 1 (support_pantilt_type), and an electric head is 2 or 3 there. A stand that is moved by hand gets no command, and nobody reads that it turns. */
    @Test
    void noModelTurnsByItself() {
        everyModel((model, menu, table, modes) -> assertWithMessage(model).that(table.panTilt()).isFalse());
    }

    /** The stock tree of the Dangbei has the lens shift on a page of its own, the others on the second page of the zoom. */
    @Test
    void theLensShiftHasItsOwnRowOnTheDangbeiAlone() {
        everyModel((model, menu, table, modes) -> {
            assertWithMessage(model).that(menu.has(FeatureId.ZOOM_SHIFT)).isEqualTo(model.equals("g0153"));
            assertWithMessage(model).that(table.has(FeatureId.ZOOM_SHIFT)).isEqualTo(model.equals("g0153"));
        });
    }

    @Test
    void oneValueOfTheVendorHasTheNameOfEachTree() {
        List<String> seventeen = new ArrayList<>(), twentyNine = new ArrayList<>();
        everyModel((model, menu, table, modes) -> {
            seventeen.add(model + " " + table.colorTempToken(17));
            twentyNine.add(model + " " + table.pictureToken(29));
        });
        assertThat(seventeen).containsAtLeast("g0111 null", "g0155 balanced", "g0168 balanced", "g0170 warm", "g0104 fresh", "h0062 null");
        assertThat(twentyNine).containsAtLeast("g0111 color_accuracy", "g0109 cinema", "h0062 movie");
    }
}
