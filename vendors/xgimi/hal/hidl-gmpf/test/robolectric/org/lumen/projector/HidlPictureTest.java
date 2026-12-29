// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Known;
import org.lumen.menu.MenuState;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.hal.OwnCalls;
import org.lumen.projector.panel.FamilyColorSpace;
import org.lumen.projector.panel.GmpfFeatures;
import org.lumen.projector.panel.GmpfSignalReader;
import org.lumen.projector.panel.GmpfTables;
import org.lumen.projector.panel.HidlRows;
import org.lumen.projector.panel.MenuOnScreen;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.projector.picture.PictureModes;
import org.lumen.signal.SignalItem;
import org.lumen.signal.SignalValues;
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
    private static final String Z9X = "devices/g0082/hal", RS20 = "vendors/xgimi/lines/rs20/hal", T10 = "devices/g0070/hal";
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
        PictureModes.load(() -> Files.newInputStream(Path.of(System.getProperty("lumen.root"), data, "picture_modes.tsv")));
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
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 1)).isEqualTo("movie");
        assertThat(shown(FeatureId.PICTURE_MODE, MODE, 2)).isEqualTo("other");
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
        return t.get(60, TimeUnit.SECONDS);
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

    @After public void theOptionIsOff() {
        ContrastHold.install(null);
        OwnCalls.ofTheT10(false);
    }

    // ------------------------------------------------------------------ what comes and goes with the film
    private static final String HDR = "620", AUTO_SWITCH = "g2 279";
    private static final int SDR = 0, DOLBY = 2, SPORT = 9, IMAX = 2, VIVID = 26, FILMMAKER = 27;

    /** An RS 20 Ultra that keeps what it is sent. */
    private void film(int hdr, int mode) throws Exception { film("g0067", hdr, mode); }

    private void film(String model, int hdr, int mode) throws Exception {
        MenuOnScreen.install(app, Model.of(model).json);
        on(RS20);
        prop("ro.boot.xgimi.modelname", model.toUpperCase(Locale.ROOT));
        Vendor.second = true;
        new HidlFamily().keepsAll();
        Vendor.keeps("g2 280", AUTO_SWITCH);
        Vendor.ANSWERS.put(HDR, hdr);
        Vendor.ANSWERS.put(MODE, mode);
    }

    private MenuState now() {
        MenuState[] out = new MenuState[1];
        menu.read(s -> out[0] = s);
        settle();
        return out[0];
    }

    /** What the vendor was sent by {@code numbers}, without the reads. */
    private List<String> sent(String... numbers) {
        List<String> all = order();
        all.removeIf(c -> !List.of(numbers).contains(c.substring(0, c.indexOf('('))));
        return all;
    }

    @Test public void theDolbyScreenKeepsTheOtherOfItsTwoValues() throws Exception {
        film(DOLBY, SPORT);
        Vendor.ANSWERS.put("621", 12);
        Vendor.ANSWERS.put("622", 120);
        assertThat(now().hidden(FeatureId.PICTURE_DV_SCREEN)).isFalse();
        assertThat(now().get(FeatureId.PICTURE_DV_SCREEN_SIZE)).isEqualTo("120");
        assertThat(set(FeatureId.PICTURE_DV_SCREEN_SIZE, "88")).isEqualTo(ResultKind.DONE);
        assertThat(sent("625")).containsExactly("625(12, 88)");
        assertThat(set(FeatureId.PICTURE_DV_SCREEN_GAIN, "7")).isEqualTo(ResultKind.DONE);
        assertThat(sent("625")).containsExactly("625(7, 88)");
        assertThat(set(FeatureId.PICTURE_DV_SCREEN_SIZE, "85")).isEqualTo(ResultKind.FAILED);
        assertThat(set(FeatureId.PICTURE_DV_SCREEN_GAIN, "21")).isEqualTo(ResultKind.FAILED);
        assertThat(sent("625")).isEmpty();
    }

    @Test public void aFilmInDolbyVisionHasTwoModesOfItsOwn() throws Exception {
        FeatureId row = FeatureId.PICTURE_MODE;
        film(DOLBY, SPORT);
        Vendor.ANSWERS.put("623", 1);
        assertThat(now().get(row)).isEqualTo("dv_dark");
        assertThat(card()).isEqualTo("dv_dark");
        assertThat(set(row, "dv_bright")).isEqualTo(ResultKind.DONE);
        assertThat(sent("624", "667")).containsExactly("624(0)");
        assertThat(now().get(row)).isEqualTo("dv_bright");
        Vendor.ANSWERS.put("623", 2);
        assertWithMessage("a mode that nobody knows").that(now().get(row)).isEqualTo("other");
        assertThat(card()).isEqualTo("other");
        Vendor.ANSWERS.put(HDR, SDR);
        assertThat(now().get(row)).isEqualTo("sport");
        assertThat(card()).isEqualTo("sport");
        assertThat(set(row, "dv_dark")).isEqualTo(ResultKind.REFUSED);
        assertThat(sent("624")).isEmpty();
    }

    /** The vendor says yes and keeps the old one. */
    @Test public void aModeOfDolbyVisionThatIsNotTakenIsNotDone() throws Exception {
        film(DOLBY, SPORT);
        Vendor.keepsNothing();
        Vendor.ANSWERS.put("623", 0);
        assertThat(set(FeatureId.PICTURE_MODE, "dv_dark")).isEqualTo(ResultKind.FAILED);
        assertThat(now().get(FeatureId.PICTURE_MODE)).isEqualTo("dv_bright");
    }

    /** TV, Movie, Gorgeous and Filmmaker have the numbers of the tree of the RS 20, where 1 is no Standard. IMAX Enhanced, which it has too, is not offered. */
    @Test public void theModesForFilmsAreSentWithTheNumbersOfTheRs20() throws Exception {
        FeatureId row = FeatureId.PICTURE_MODE;
        film(SDR, SPORT);
        Vendor.keeps("667", MODE);
        String[] words = {"tv", "movie", "gorgeous", "filmmaker"};
        int[] numbers = {7, 1, 0, FILMMAKER};
        for (int i = 0; i < words.length; i++) {
            order();
            assertThat(set(row, words[i])).isEqualTo(ResultKind.DONE);
            assertThat(sent("667")).containsExactly("667(0, " + numbers[i] + ")");
            assertThat(now().get(row)).isEqualTo(words[i]);
            assertThat(card()).isEqualTo(words[i]);
        }
        order();
        for (String none : new String[] {"standard", "imax"}) assertWithMessage(none).that(set(row, none)).isEqualTo(ResultKind.FAILED);
        assertThat(sent("667")).isEmpty();
        Vendor.ANSWERS.put(MODE, IMAX);
        assertThat(now().get(row)).isEqualTo("other");
    }

    /** Four of the RS 20 have the same firmware without Dolby Vision: the two calls never go out there. */
    @Test public void aModelWithoutDolbyVisionIsNotAskedForItsModes() throws Exception {
        film("g0063", DOLBY, SPORT);
        order();
        assertThat(now().get(FeatureId.PICTURE_MODE)).isEqualTo("sport");
        assertThat(card()).isEqualTo("sport");
        assertThat(set(FeatureId.PICTURE_MODE, "dv_dark")).isEqualTo(ResultKind.FAILED);
        assertThat(sent("623", "624")).isEmpty();
    }

    /** The picture mode on the signal card. */
    private String card() {
        SignalValues[] out = new SignalValues[1];
        new GmpfSignalReader(Family.picture(app), GmpfTables::memcToken).read(List.of(SignalItem.PICTURE_MODE), 0, v -> out[0] = v);
        settle();
        return out[0].pictureMode;
    }

    @Test public void withoutDolbyVisionItsScreenIsNotThere() throws Exception {
        film(SDR, SPORT);
        order();
        assertThat(now().hidden(FeatureId.PICTURE_DV_SCREEN)).isTrue();
        assertThat(sent("621", "622")).isEmpty();
        assertThat(set(FeatureId.PICTURE_DV_SCREEN_SIZE, "88")).isEqualTo(ResultKind.REFUSED);
        assertThat(sent("625")).isEmpty();
    }

    /** Left on, it moves the next film to another mode, so it can be turned off in every mode. */
    @Test public void theAutomaticModeBelongsToItsThreeFormats() throws Exception {
        FeatureId row = FeatureId.PICTURE_AUTO_SWITCH;
        film(SDR, SPORT);
        Vendor.ANSWERS.put(AUTO_SWITCH, 0);
        assertThat(now().hidden(row)).isTrue();
        assertThat(set(row, "on")).isEqualTo(ResultKind.REFUSED);
        assertThat(sent("g2 280")).isEmpty();
        for (int mode : new int[] {IMAX, VIVID, FILMMAKER}) {
            Vendor.ANSWERS.put(MODE, mode);
            assertThat(now().hidden(row)).isFalse();
            assertThat(set(row, "on")).isEqualTo(ResultKind.DONE);
            assertThat(sent("g2 280")).containsExactly("g2 280(0, 1)");
            assertThat(set(row, "off")).isEqualTo(ResultKind.DONE);
            assertThat(sent("g2 280")).containsExactly("g2 280(0, 0)");
        }
        Vendor.ANSWERS.put(AUTO_SWITCH, 1);
        Vendor.ANSWERS.put(MODE, SPORT);
        assertThat(now().hidden(row)).isFalse();
        Vendor.ANSWERS.put(HDR, DOLBY);
        assertThat(now().hidden(row)).isTrue();
    }

    @Test public void aStyleFilterOfTheStockCanOnlyBeTakenAway() throws Exception {
        FeatureId row = FeatureId.PICTURE_STYLE_FILTER;
        film(SDR, SPORT);
        String original = "/mnt/vendor/xgimiconfig/G0067/HDR/3dlut0.cube";
        for (String none : new String[] {"", original}) {
            Vendor.OTHERS.put("g2 289", none);
            assertThat(now().hidden(row)).isTrue();
        }
        Vendor.OTHERS.put("g2 289", HidlFamily.FILTER);
        assertThat(now().hidden(row)).isFalse();
        assertThat(now().get(row)).isEqualTo("custom");
        assertThat(set(row, "custom")).isEqualTo(ResultKind.FAILED);
        Vendor.ANSWERS.put(MODE, IMAX);
        assertThat(set(row, "original")).isEqualTo(ResultKind.REFUSED);
        assertThat(sent("g2 290")).isEmpty();
        Vendor.ANSWERS.put(MODE, SPORT);
        assertThat(set(row, "original")).isEqualTo(ResultKind.DONE);
        assertThat(sent("g2 290")).containsExactly("g2 290(" + original + ")");
    }

    // ------------------------------------------------------------------ the dynamic black of the T10
    private static final FeatureId SWITCH = FeatureId.PICTURE_DYNAMIC_BLACK, STEP = FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, TUNING = FeatureId.PICTURE_BLACK_TUNING;
    private static final String LEVEL = "g2 28";

    private void t10(int type, int level) throws Exception {
        OwnCalls.ofTheT10(true);
        film(SDR, SPORT);
        PictureModes.load(() -> Files.newInputStream(Path.of(System.getProperty("lumen.root"), T10, "picture_modes.tsv")));
        Vendor.keeps("g2 31", BLACK);
        for (String write : new String[] {"g2 30", "g2 31"}) Vendor.ANSWERS.put(write, 1);       // it says yes
        Vendor.ANSWERS.put(BLACK, type);
        Vendor.ANSWERS.put(LEVEL, level);
        order();
    }

    /** The stock has one row of four steps: its Off is the switch, and a level goes out before it. */
    @Test public void theThreeLevelsStandUnderTheSwitch() throws Exception {
        t10(0, 0);
        assertThat(now().hidden(STEP)).isTrue();
        assertThat(set(STEP, "low")).isEqualTo(ResultKind.REFUSED);
        order();
        assertThat(set(SWITCH, "on")).isEqualTo(ResultKind.DONE);
        assertWithMessage("from the Off of the stock").that(sent("g2 30", "g2 31")).containsExactly("g2 30(1)", BLACK_ON).inOrder();
        String[] steps = {"low", "medium", "high"};
        for (int i = 0; i < steps.length; i++) {
            assertThat(set(STEP, steps[i])).isEqualTo(ResultKind.DONE);
            assertThat(sent("g2 30", "g2 31")).containsExactly("g2 30(" + (i + 1) + ")", BLACK_ON).inOrder();
            assertThat(now().get(STEP)).isEqualTo(steps[i]);
        }
        assertThat(set(SWITCH, "off")).isEqualTo(ResultKind.DONE);
        assertThat(sent("g2 30", "g2 31")).containsExactly("g2 31(0)");
        assertThat(set(SWITCH, "on")).isEqualTo(ResultKind.DONE);
        assertWithMessage("the level stays").that(sent("g2 30", "g2 31")).containsExactly(BLACK_ON);
        assertThat(now().get(STEP)).isEqualTo("high");
        for (String none : new String[] {"off", "on"}) assertThat(set(STEP, none)).isEqualTo(ResultKind.FAILED);
        assertThat(sent("g2 30", "g2 31")).isEmpty();
    }

    @Test public void theLevelIsTunedWhileItIsOn() throws Exception {
        t10(0, 2);
        assertThat(now().hidden(TUNING)).isTrue();
        assertThat(set(TUNING, "5")).isEqualTo(ResultKind.REFUSED);
        Vendor.ANSWERS.put(BLACK, 1);
        Vendor.OTHERS.put("g2 16", 0.01);
        assertThat(now().hidden(TUNING)).isFalse();
        assertThat(now().number(TUNING)).isEqualTo(20);
        order();
        assertThat(set(TUNING, "-40")).isEqualTo(ResultKind.DONE);
        assertThat(sent("g2 15")).containsExactly("g2 15(-0.02)");
        assertThat(set(TUNING, "41")).isEqualTo(ResultKind.FAILED);
        assertThat(sent("g2 15")).isEmpty();
        Vendor.OTHERS.put("g2 16", 0.5);
        assertWithMessage("a number that the slider does not have").that(now().known(TUNING)).isEqualTo(Known.FAILED);
    }

    /** The vendor has a level of its own for each picture. With the option on the user's comes along, not only that it is on. */
    @Test public void sameContrastKeepsTheLevel() throws Exception {
        t10(1, 3);
        for (String no : new String[] {"g2 51", "193"}) Vendor.ANSWERS.put(no, 0);
        ContrastHold.install(app);
        assertThat(ContrastHold.option(true)).isTrue();
        settle();
        Vendor.ANSWERS.put(BLACK, 0);
        Vendor.ANSWERS.put(LEVEL, 1);
        assertThat(looksAgain()).containsAtLeast(BLACK_ON, "g2 30(3)").inOrder();
        assertThat(now().get(STEP)).isEqualTo("high");
    }

    // ------------------------------------------------------------------ the screen of HDR on the T10
    private static final FeatureId PAGE = FeatureId.PICTURE_HDR, INCHES = FeatureId.PICTURE_HDR_SCREEN_SIZE, GAIN = FeatureId.PICTURE_HDR_SCREEN_GAIN;
    private static final String GET_SCREEN = "g2 1280", SET_SCREEN = "g2 1279";
    private static final int HDR10 = 1, HLG = 4, HDR10_PLUS = 5, HDR_VIVID = 6;

    private void hdrOnTheT10(int hdr, int mode) throws Exception {
        OwnCalls.ofTheT10(true);
        film("g0070", hdr, mode);
        Vendor.STRUCTS.put(GET_SCREEN, HidlFamily.hdrScreen(12, 120));
        order();
    }

    /** One choice: the vendor has it afterwards, and the struct is the one of the stock, 80 bytes with nothing else in it. */
    private void sends(FeatureId f, String v, int gain, int size) throws Exception {
        FakeHwParcel.sent = null;
        assertThat(set(f, v)).isEqualTo(ResultKind.DONE);
        assertThat(sent(SET_SCREEN)).containsExactly(SET_SCREEN + "(buffer)");
        assertThat(FakeHwParcel.sent.bytes()).hasLength(HidlFamily.SCREEN_WORDS * Integer.BYTES);
        assertThat(FakeHwParcel.sent.fields(HidlFamily.SCREEN_WORDS)).isEqualTo(HidlFamily.hdrScreen(gain, size));
    }

    @Test public void theHdrScreenKeepsTheOtherOfItsTwoValues() throws Exception {
        hdrOnTheT10(HDR10, SPORT);
        assertThat(now().hidden(PAGE)).isFalse();
        assertThat(now().get(INCHES)).isEqualTo("120");
        assertThat(now().get(GAIN)).isEqualTo("12");
        order();
        sends(INCHES, "300", 12, 300);
        sends(GAIN, "7", 7, 300);
        Vendor.effect = call -> { };
        assertWithMessage("the vendor kept its own").that(set(GAIN, "8")).isEqualTo(ResultKind.FAILED);
        order();
        for (String none : new String[] {"85", "0", "big"}) assertThat(set(INCHES, none)).isEqualTo(ResultKind.FAILED);
        for (String none : new String[] {"4", "21"}) assertThat(set(GAIN, none)).isEqualTo(ResultKind.FAILED);
        assertThat(sent(SET_SCREEN)).isEmpty();
    }

    /** capacity_hdr_screen of the T10 leaves HLG out, and Dolby Vision has a screen of its own. */
    @Test public void theHdrScreenIsThereForTheFormatsOfTheStock() throws Exception {
        for (int hdr : new int[] {HDR10, HDR10_PLUS, HDR_VIVID}) {
            hdrOnTheT10(hdr, SPORT);
            assertWithMessage("hdr " + hdr).that(now().hidden(PAGE)).isFalse();
        }
        for (int hdr : new int[] {SDR, DOLBY, HLG}) {
            hdrOnTheT10(hdr, SPORT);
            assertWithMessage("hdr " + hdr).that(now().hidden(PAGE)).isTrue();
            assertThat(set(INCHES, "90")).isEqualTo(ResultKind.REFUSED);
            assertThat(set(GAIN, "9")).isEqualTo(ResultKind.REFUSED);
            assertThat(sent(SET_SCREEN)).isEmpty();
        }
    }

    @Test public void imaxHasThreeSizesAndOneGain() throws Exception {
        hdrOnTheT10(HDR10, IMAX);
        assertThat(now().options(INCHES)).containsExactly("80", "135", "200").inOrder();
        assertThat(now().get(GAIN)).isEqualTo("10");
        order();
        assertThat(set(GAIN, "9")).isEqualTo(ResultKind.REFUSED);
        assertThat(set(INCHES, "120")).isEqualTo(ResultKind.REFUSED);
        assertThat(sent(SET_SCREEN)).isEmpty();
        sends(INCHES, "135", 12, 135);
        Vendor.ANSWERS.put(MODE, SPORT);
        assertThat(now().options(INCHES)).doesNotContain("135");
    }
}
