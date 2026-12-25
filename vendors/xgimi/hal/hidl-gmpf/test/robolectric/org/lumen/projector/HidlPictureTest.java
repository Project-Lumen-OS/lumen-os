// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.panel.FamilyColorSpace;
import org.lumen.projector.panel.GmpfFeatures;
import org.lumen.projector.panel.HidlRows;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.picture.PictureModes;
import org.lumen.wallcolor.WallColorStep;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;

/**
 * The picture mode and the colour temperature of the HIDL gmpf projectors: what the menu says for an answer of the vendor,
 * and what the vendor is sent for a choice. The Z9X and an RS 20, whose tree has no Standard and a third colour temperature.
 * And the professional settings: what a step of a slider costs, and the colour space for Lumen Core.
 */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlPictureTest extends GmpfSession {
    private static final String Z9X = "devices/g0082/hal", RS20 = "vendors/xgimi/lines/rs20/hal";
    private static final String MODE = "666", LUMENS_MODE = "175";

    private GmpfFeatures menu;

    @Before public void process() { ShadowProcess.setPid(4321); }

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        startProcess();
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    private void on(String data) {
        PictureModes.load(() -> Files.newInputStream(Path.of(System.getProperty("lumen.gsi"), data, "picture_modes.tsv")));
        boot();
        Vendor.ANSWERS.put("667", 1);
        menu = HidlRows.menu(app);
    }

    private String shown(FeatureId f, String getter, int answer) {
        Vendor.ANSWERS.put(getter, answer);
        MenuState[] out = new MenuState[1];
        menu.read(s -> out[0] = s);
        settle();
        return out[0].get(f);
    }

    /** The kind of the answer, null for a value that the adapter does not know. */
    private ResultKind set(FeatureId f, String value) {
        Result[] out = new Result[1];
        Vendor.calls();
        menu.set(f, value, r -> out[0] = r);
        settle();
        return out[0].kind;
    }

    @Test public void eachModelNamesTheModesOfItsOwnTree() {
        on(Z9X);
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 1)).isEqualTo("standard");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 4)).isEqualTo("game");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 7)).isEqualTo("other");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 0)).isEqualTo("");
        on(RS20);
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 1)).isEqualTo("other");
        assertThat(shown(FeatureId.PICTURE_COLOR_TEMP, LUMENS_MODE, 0)).isEqualTo("color_temp_2");
    }

    @Test public void aChoiceIsSentWithTheValueOfTheModel() {
        on(Z9X);
        assertThat(set(FeatureId.PICTURE_MODE, "color_accuracy")).isEqualTo(ResultKind.DONE);
        assertThat(order()).contains("667(0, 29)");
        assertThat(set(FeatureId.PICTURE_COLOR_TEMP, "color_temp_1")).isEqualTo(ResultKind.DONE);
        assertThat(order()).contains("174(17)");
        on(RS20);
        assertThat(set(FeatureId.PICTURE_COLOR_TEMP, "color_temp_2")).isEqualTo(ResultKind.DONE);
        assertThat(order()).contains("174(0)");
    }

    @Test public void whatTheModelDoesNotHaveIsNeverSent() {
        on(RS20);
        for (String token : new String[] {"standard", "game", "other"}) {
            assertThat(set(FeatureId.PICTURE_MODE, token)).isEqualTo(ResultKind.FAILED);
            assertThat(order().stream().noneMatch(c -> c.startsWith("667("))).isTrue();
        }
    }

    // ------------------------------------------------------------------ the professional settings

    /** The Z9X in Standard with SDR, everything read once. */
    private void professional() {
        on(Z9X);
        Vendor.second = true;
        Vendor.ANSWERS.put(MODE, 1);
        Vendor.ANSWERS.put("620", 0);
        Vendor.STRUCTS.put("g2 281", new int[] {5, 41, 42, 43});
        Vendor.BYTES.put("g2 324", new byte[] {61, 62, 63, 64, 65, 66, 67});
        Vendor.otherwise = 1;
        shown(FeatureId.PICTURE_NOISE, "670", 1);
        order();
    }

    /** What Lumen Core gets on its own thread. */
    private static <T> T core(Callable<T> what) throws Exception {
        FutureTask<T> t = new FutureTask<>(what);
        new Thread(t, "core").start();
        return t.get(10, TimeUnit.SECONDS);
    }

    @Test public void aStepOfASliderReadsNothingButItsOwnValue() {
        professional();
        assertThat(set(FeatureId.PICTURE_WB2_RED_GAIN, "55")).isEqualTo(ResultKind.DONE);
        assertThat(order()).containsExactly("683(0, 55)", "682(0)").inOrder();
        assertThat(set(FeatureId.PICTURE_CC_HUE, "55")).isEqualTo(ResultKind.DONE);
        assertThat(order()).containsExactly("g2 324(0, 0)", "g2 325(0, 0, buffer)", "g2 324(0, 0)").inOrder();
        run(6_000);
        set(FeatureId.PICTURE_WB2_RED_GAIN, "56");
        assertThat(order()).containsAtLeast("683(0, 56)", MODE + "(0)", "682(0)").inOrder();
    }

    @Test public void theOtherColoursOfASliderGoOutAsTheVendorHasThem() {
        professional();
        set(FeatureId.PICTURE_WB11_GREEN, "55");
        assertThat(FakeHwParcel.sent.fields(4)).isEqualTo(new int[] {5, 41, 55, 43});
        assertThat(set(FeatureId.PICTURE_CC_COLOR, "blue")).isEqualTo(ResultKind.DONE);
        assertThat(order()).isEmpty();
        set(FeatureId.PICTURE_CC_SATURATION, "55");
        assertThat(FakeHwParcel.sent.bytes()).isEqualTo(new byte[] {61, 62, 55, 64, 65, 66, 67});
    }

    /** Where nobody can open the page, its thirty values are not asked for. */
    @Test public void theClosedPageIsNotRead() {
        professional();
        assertThat(shown(FeatureId.PICTURE_NOISE, MODE, 10)).isNull();
        assertThat(order()).doesNotContain("670(0)");
        assertThat(shown(FeatureId.PICTURE_NOISE, MODE, 1)).isEqualTo("low");
    }

    @Test public void theColourSpaceOfLumenCoreHasTheRulesOfTheRow() throws Exception {
        professional();
        FamilyColorSpace core = new FamilyColorSpace();
        assertThat(core.options()).containsExactly("native", "bt2020", "adobe", "p3", "bt709").inOrder();
        Vendor.ANSWERS.put("111", 7);
        assertThat(core(core::state)).isEqualTo(new String[] {"adobe", "pm1"});
        Vendor.ANSWERS.put("g2 51", 0);
        assertThat(core(() -> core.write("p3"))).isNull();
        assertThat(order()).contains("112(2)");
        assertThat(core(() -> core.write("srgb"))).isEqualTo("value");
        Vendor.ANSWERS.put("g2 51", 1);
        assertThat(core(() -> core.write("p3"))).isEqualTo("rules_boost");
        assertThat(set(FeatureId.PICTURE_GAMUT, "p3")).isEqualTo(ResultKind.REFUSED);
        Vendor.ANSWERS.put(MODE, 25);
        assertThat(core(() -> core.write("p3"))).isEqualTo("rules_office");
        assertThat(set(FeatureId.PICTURE_GAMUT, "p3")).isEqualTo(ResultKind.REFUSED);
        assertThat(order().stream().noneMatch(c -> c.startsWith("112("))).isTrue();
    }

    // ------------------------------------------------------------------ the option Same contrast and DBLE everywhere
    private static final String BLACK = "g2 29", BLACK_ON = "g2 31(1)";

    /** The option is on, and the user has the dynamic black on. */
    private void sameContrast() {
        professional();
        for (String no : new String[] {"g2 51", "193"}) Vendor.ANSWERS.put(no, 0);                // neither Boost nor 3D
        Vendor.ANSWERS.put(BLACK, 1);
        ContrastHold.install(app);
        assertThat(ContrastHold.option(true)).isTrue();
        settle();
        order();
    }

    /** A new signal, a wake or another picture mode: the option looks whether the vendor has put another value in. */
    private List<String> looksAgain() {
        order();
        ContrastHold.trigger();
        run(2_000);
        return order();
    }

    @Test public void aDynamicBlackThatTheVendorDropsByItselfComesBack() {
        sameContrast();
        assertThat(looksAgain()).doesNotContain(BLACK_ON);
        Vendor.ANSWERS.put(BLACK, 0);
        assertThat(looksAgain()).contains(BLACK_ON);
    }

    /** The vendor drops it for each of these. Put back, it would lift the light to its maximum or take the wall colour away again. */
    @Test public void whatTheUserChangesOverTheDynamicBlackKeepsItOff() throws Exception {
        String[][] rows = {{"lamp", "5", "176(5)"}, {"picture.color_temp", "color_temp_1", "174(17)"}, {"boost", "on", "g2 52(1)"}, {"picture.gamut", "p3", "112(2)"}};
        for (String[] r : rows) {
            sameContrast();
            Vendor.during(r[2], () -> {
                Vendor.ANSWERS.put(BLACK, 0);
                if (r[0].equals("boost")) Vendor.ANSWERS.put("g2 51", 1);
            });
            set(FeatureId.known(r[0]), r[1]);
            assertWithMessage(r[0]).that(order()).contains(r[2]);
            assertWithMessage(r[0]).that(looksAgain()).doesNotContain(BLACK_ON);
        }
        FamilyColorSpace core = new FamilyColorSpace();
        sameContrast();
        Vendor.during("112(3)", () -> Vendor.ANSWERS.put(BLACK, 0));
        assertThat(core(() -> core.write("bt709"))).isNull();
        assertThat(looksAgain()).doesNotContain(BLACK_ON);
        String[] calls = {"106()", "99()", "100()"};
        WallColorStep[] steps = {WallColorStep.START, WallColorStep.USE_MATCHED, WallColorStep.USE_ORIGINAL};
        for (int i = 0; i < steps.length; i++) {
            sameContrast();
            Vendor.during(calls[i], () -> Vendor.ANSWERS.put(BLACK, 0));
            new GmpfWallColor().call(steps[i], ok -> { });
            settle();
            assertWithMessage("" + steps[i]).that(order()).contains(calls[i]);
            assertWithMessage("" + steps[i]).that(looksAgain()).doesNotContain(BLACK_ON);
        }
    }

    @After public void theOptionIsOff() { ContrastHold.install(null); }
}
