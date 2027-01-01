// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.model;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;
import org.lumen.projector.picture.PictureModes;

/** What the MT9681 projectors take from the tables of their model, and what is left when a table does not know the model. */
public final class ModelMenuTest {
    private static final String MODES = "picture.mode\tai\t10\tnode\npicture.mode\tmovie\t1\tnode\npicture.color_temp\tstandard\t0\tnode\npicture.color_temp\twarm\t17\tnode\n";
    /** Two models of one image. */
    private static final String ROWS = "# a comment\n"
            + "G0001 G0002\trows\tzoom.move\n"
            + "G0001 G0002\ttraits\tdolby_modes original_frame\n"
            + "G0002\tabsent\tkeystone.manual\n"
            + "G0001 G0002\tpicture.gamut\tnative p3\n"
            + "G0001 G0002\tpicture.3d\toff sbs\n"
            + "G0001\tlight\tlamp boost picture.iris picture.dynamic_black\n"
            + "G0001\tpicture.iris\tf2 f5_5 f7 dynamic\n"
            + "G0001\tiris_f2_modes\t5 40\n"
            + "G0001\tlumens_mode.0\t10 9\n"
            + "G0001\tlumens_mode.16\t1\n";

    @AfterEach
    void nothingLoaded() { ModelMenu.use(Map.of()); }

    private static void load(String rows) throws IOException {
        ModelMenu.load(name -> new ByteArrayInputStream((name.equals(ModelMenu.ROWS) ? rows : MODES).getBytes(StandardCharsets.UTF_8)));
    }

    private static Map<String, ModelMenu> parse(String rows) { return ModelMenu.parse(rows, PictureModes.parse(MODES)); }

    /** The network API steps the motors that the screens of the model move, the shift in small steps too. */
    @Test
    void theMotorsAreThoseOfTheScreens() throws IOException {
        load(ROWS.replace("absent\tkeystone.manual", "absent\tkeystone.manual zoom"));
        assertThat(ModelMenu.of("G0001").lensMotors()).containsExactly("focus", "zoom", "shift", "shift_fine").inOrder();
        assertThat(ModelMenu.of("G0002").lensMotors()).containsExactly("focus");
    }

    @Test
    void aModelReadsItsOwnRows() throws IOException {
        load(ROWS);
        ModelMenu m = ModelMenu.of("G0002");
        assertThat(m.has(FeatureId.ZOOM_MOVE)).isTrue();
        assertThat(m.has(FeatureId.PICTURE_MEMC)).isTrue();
        assertThat(m.has(FeatureId.SETTINGS_SERIAL)).isFalse();
        assertThat(m.absent()).containsExactly(FeatureId.KEYSTONE_MANUAL);
        assertThat(ModelMenu.lacks("G0002", FeatureId.KEYSTONE_MANUAL)).isTrue();
        assertThat(ModelMenu.lacks("G0001", FeatureId.KEYSTONE_MANUAL)).isFalse();
        assertThat(m.dolbyModes).isTrue();
        assertThat(m.originalFrame()).isTrue();
        assertThat(m.afTips()).isFalse();
        assertThat(m.aiContrastInHdr()).isFalse();
        assertThat(m.threeD).containsExactly("off", "sbs").inOrder();
        assertThat(m.gamut("p3")).isTrue();
        assertThat(m.gamut("adobe")).isFalse();
        assertThat(ModelMenu.of(" G0002\n")).isSameInstanceAs(m);
    }

    @Test
    void aValueOfTheVendorHasTheNameOfThisTree() throws IOException {
        load(ROWS);
        ModelMenu m = ModelMenu.of("G0001");
        assertThat(m.pictureTokens()).containsExactly("ai", "movie").inOrder();
        assertThat(m.pictureId("ai")).isEqualTo(10);
        assertThat(m.pictureToken(1)).isEqualTo("movie");
        assertThat(m.pictureToken(29)).isNull();
        assertThat(m.pictureId("movie")).isEqualTo(1);
        assertThat(m.pictureId("office")).isEqualTo(-1);
        assertThat(m.offered(10)).isTrue();
        assertThat(m.offered(5)).isFalse();
        assertThat(m.colorTempToken(17)).isEqualTo("warm");
        assertThat(m.colorTempWire("balanced")).isNull();
        assertThat(m.colorTempToken(-1)).isNull();
    }

    @Test
    void theLightIsThatOfTheModel() throws IOException {
        load(ROWS);
        StockLight l = StockLight.of("G0001");
        assertThat(l.rows()).containsExactly(FeatureId.LAMP, FeatureId.BOOST, FeatureId.PICTURE_IRIS, FeatureId.PICTURE_DYNAMIC_BLACK).inOrder();
        assertThat(StockLight.boost("G0001")).isTrue();
        assertThat(StockLight.has("G0001", FeatureId.PICTURE_BLACK_TUNING)).isFalse();
        assertThat(l.irisTokens()).containsExactly("f2", "f5_5", "f7", "dynamic").inOrder();
        assertThat(l.irisOnlyF2(40)).isTrue();
        assertThat(l.irisOnlyF2(10)).isFalse();
        assertThat(l.narrowLight()).isTrue();
        assertThat(l.lumensMode(9)).isEqualTo(0);
        assertThat(l.lumensMode(1)).isEqualTo(16);
        assertThat(l.lumensMode(5)).isEqualTo(-1);
    }

    /** A model that nobody has read must not get the light of its sister: the vendor would take values that were never checked there. */
    @Test
    void aModelWithoutLightRowsHasNoLight() throws IOException {
        load(ROWS);
        for (String code : new String[] {"G0002", "G0003", "g0001", "G00011", "", null}) {
            assertThat(StockLight.of(code)).isNull();
            assertThat(StockLight.boost(code)).isFalse();
            assertThat(StockLight.has(code, FeatureId.LAMP)).isFalse();
        }
    }

    /** A step of the fans is only safe where the vendor goes back to Auto by itself, and each firmware has its own vendor. */
    @Test
    void theStepsOfTheFansAreForTheFirmwaresThatWereRead() throws IOException {
        assertThat(ModelMenu.fanSteps("G0001", "v1.3.38")).isFalse();
        load(ROWS + "G0001\tfan_steps\tv1.2.64 v1.3.38\n");
        for (String fw : new String[] {"v1.2.64", "v1.3.38", " v1.3.38\n"}) assertThat(ModelMenu.fanSteps("G0001", fw)).isTrue();
        for (String fw : new String[] {"v1.2.66", "v1.3.3", "1.3.38", "", null}) assertThat(ModelMenu.fanSteps("G0001", fw)).isFalse();
        for (String other : new String[] {"G0002", "G0003", "", null}) assertThat(ModelMenu.fanSteps(other, "v1.3.38")).isFalse();
    }

    /** To take the glasses costs the remote for some seconds and puts a program into the chip, so a model has them only with its own row. */
    @Test
    void theGlassesAreForTheModelThatWasCalibrated() throws IOException {
        assertThat(ModelMenu.glassesShift("G0001")).isNull();
        for (int us : new int[] {-5500, 0, 1, 8000, -8000}) {
            load(ROWS + "G0001\tglasses_shift\t" + us + "\n");
            assertThat(ModelMenu.glassesShift("G0001")).isEqualTo(us);
            assertThat(ModelMenu.glassesShift(" G0001\n")).isEqualTo(us);
            for (String other : new String[] {"G0002", "G0003", "", null}) assertThat(ModelMenu.glassesShift(other)).isNull();
        }
    }

    /** Held against a vendor that switches DBLE off in Dolby Vision, it would be written at every film. */
    @Test
    void dbleIsHeldInEveryFormatOnlyWhereSomebodyHasReadTheVendor() throws IOException {
        load(ROWS.replace("G0001 G0002\ttraits\tdolby_modes original_frame", "G0001\ttraits\tdble_every_format\nG0002\ttraits\tdolby_modes"));
        assertThat(ModelMenu.dbleInEveryFormat("G0001")).isTrue();
        for (String other : new String[] {"G0002", "G0003", "", null}) assertThat(ModelMenu.dbleInEveryFormat(other)).isFalse();
    }

    @Test
    void anUnknownModelReadsAsTheFirstOfTheImage() throws IOException {
        load(ROWS);
        for (String code : new String[] {"G0003", "g0001", "", null}) {
            assertThat(ModelMenu.of(code)).isSameInstanceAs(ModelMenu.of("G0001"));
            assertThat(ModelMenu.known(code)).isNull();
            assertThat(ModelMenu.threeD(code)).isEmpty();
        }
    }

    @Test
    void withoutItsTablesTheAppOffersNothing() {
        assertThrows(FileNotFoundException.class, () -> ModelMenu.load(name -> { throw new FileNotFoundException(name); }));
        ModelMenu m = ModelMenu.of("G0001");
        assertThat(m.extras()).isEmpty();
        assertThat(m.pictureTokens()).isEmpty();
        assertThat(m.colorTemp("standard")).isFalse();
        assertThat(m.dolbyModes).isFalse();
        assertThat(StockLight.of("G0001")).isNull();
    }

    @Test
    void aBrokenTableIsRefusedAndTheOneBeforeStays() throws IOException {
        load(ROWS);
        ModelMenu before = ModelMenu.of("G0001");
        assertThrows(IllegalArgumentException.class, () -> load("G0001\tlight\tlamp\tboost\n"));
        assertThat(ModelMenu.of("G0001")).isSameInstanceAs(before);
    }

    @Test
    void aRowThatTheAppDoesNotUnderstandIsRefused() {
        for (String bad : new String[] {
                "G0001\tlight", "G0001\tcolour\tred", "G0001\trows\tzoom.nowhere", "G0001\tabsent\t", "G0001\ttraits\timax",
                "G0001\ttraits\tfan_steps", "G0001\tfan_steps\t1.3.38", "G0001\tfan_steps\tv1.3.x",
                "G0001\tglasses_shift\t", "G0001\tglasses_shift\t8001", "G0001\tglasses_shift\t-8001", "G0001\tglasses_shift\t-5500 -5000", "G0001\tglasses_shift\t-5.5",
                "G0001\tglasses_shift\t-0", "G0001\tglasses_shift\t+100", "G0001\tglasses_shift\t-99999999999",
                "G0001\tpicture.gamut\tp4", "G0001\tpicture.3d\tsbs sbs", "G0001\tlight\tzoom", "G0001\tpicture.iris\tf2",
                "G0001\tlight\tpicture.iris", "G0001\tlight\tboost", "G0001\tlight\tpicture.black_tuning",
                "G0001\tlight\tlamp picture.iris\nG0001\tpicture.iris\tf9",
                "G0001\trows\tzoom.move\nG0001 G0002\trows\tzoom.move", "G0001\tproven\tlamp",
                "G0001\tlight\tlamp picture.iris\nG0001\tpicture.iris\tf2 f5_5 f7\nG0001\tlumens_mode.0\t10\nG0001\tlumens_mode.1\t10",
                "G0001\tlight\tlamp picture.iris\nG0001\tpicture.iris\tf2 f5\nG0001\tlumens_mode.0\t10",
                "G0001\tlight\tlamp\nG0001\tiris_f2_modes\toffice"}) {
            assertThrows(IllegalArgumentException.class, () -> parse(bad), bad);
        }
    }

    /** The motors and the corners stay untouched until the tables say that somebody has read their calls in the stock of this very model. */
    @Test
    void whatNobodyHasProvenIsRefusedOnTheWire() throws IOException {
        String[] moves = {"zoomControl", "setTiltShiftMove", "setProjectorPutMode", "setAutoReverse", "setCorrectKeystoneFullPiont", "correctKeystoneReset"};
        for (String call : moves) assertThat(ModelMenu.refusesCall("G0001", call)).isTrue();                 // no tables yet
        load("G0001 G0002\ttraits\tdolby_modes\nG0001\tproven\tzoom projection.mode projection.rear keystone.manual keystone.restore\n");
        for (String call : moves) {
            assertThat(ModelMenu.refusesCall("G0001", call)).isFalse();
            assertThat(ModelMenu.refusesCall(" G0001 ", call)).isFalse();
            for (String other : new String[] {"G0002", "G0003", "", null}) assertThat(ModelMenu.refusesCall(other, call)).isTrue();
        }
        assertThat(ModelMenu.refusesCall("G0002", "setPictureMode")).isFalse();
        load("G0001\tproven\tzoom\n");
        assertThat(ModelMenu.refusesCall("G0001", "zoomControl")).isFalse();
        assertThat(ModelMenu.refusesCall("G0001", "correctKeystoneReset")).isTrue();
    }
}
