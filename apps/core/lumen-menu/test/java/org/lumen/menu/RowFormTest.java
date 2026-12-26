// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/** How the row of a feature is made on a model, and what it says of the values read. */
class RowFormTest {
    private static final MenuProfile PROFILE = profile("\"eye\": {\"options\": [\"off\", \"on\"]}, \"lamp\": {\"min\": 1, \"max\": 10}, \"boost\": {\"level\": 11},"
            + " \"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.memc\": {\"options\": [\"off\", \"low\"]},"
            + " \"picture.pq\": {\"items\": [\"contrast\"], \"min\": 0, \"max\": 100}, \"picture.cc\": {}, \"picture.reset\": {}, \"picture.custom_new\": {},"
            + " \"projection.mode\": {\"options\": [\"table\", \"ceiling\"]}, \"projection.rear\": {}, \"settings.temperature\": {}, \"input\": {},"
            + " \"sound.output\": {\"options\": [\"speaker\", \"arc\"]}, \"sound.format\": {\"options\": [\"auto\", \"pcm\"]}");

    private static MenuProfile profile(String features) {
        MenuProfile p = MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {" + features
                + "}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");
        assertThat(p.problems()).isEmpty();
        return p;
    }

    @Test void everyKindOfFeatureHasItsRow() {
        Object[][] want = {{FeatureId.EYE, RowForm.SWITCH}, {FeatureId.PROJECTION_REAR, RowForm.SWITCH}, {FeatureId.PICTURE_MODE, RowForm.LIST},
                {FeatureId.PICTURE_MEMC, RowForm.STEPS}, {FeatureId.PROJECTION_MODE, RowForm.RADIOS}, {FeatureId.PICTURE_PQ, RowForm.SLIDERS},
                {FeatureId.PQ_CONTRAST, RowForm.SLIDER}, {FeatureId.PICTURE_CC, RowForm.OPENS}, {FeatureId.SOUND_OUTPUT, RowForm.OPENS},
                {FeatureId.PICTURE_RESET, RowForm.RUNS}, {FeatureId.SETTINGS_TEMPERATURE, RowForm.INFO}, {FeatureId.LAMP, RowForm.HINT},
                {FeatureId.BOOST, RowForm.HINT}, {FeatureId.INPUT, RowForm.NONE}, {FeatureId.PICTURE_CUSTOM_NEW, RowForm.NONE},
                {FeatureId.SOUND_FORMAT, RowForm.NONE}};
        for (Object[] w : want) assertWithMessage(w[0].toString()).that(RowForm.of((FeatureId) w[0], PROFILE)).isEqualTo(w[1]);
        // two modes of the eye protection stand under its switch; the format has a row of its own without a page of the outputs
        assertThat(RowForm.of(FeatureId.EYE, profile("\"eye\": {\"options\": [\"off\", \"follow\", \"rest\"]}"))).isEqualTo(RowForm.MODES);
        assertThat(RowForm.of(FeatureId.SOUND_FORMAT, profile("\"sound.format\": {\"options\": [\"auto\", \"pcm\"]}"))).isEqualTo(RowForm.STEPS);
    }

    /** What is a switch on one projector can have strengths on another, whose profile names them. */
    @Test void aSwitchWithStrengthsIsAChoice() {
        String levels = "\"options\": [\"off\", \"low\", \"high\"], \"ordered\": true";
        MenuProfile p = profile("\"picture.super_res\": {}, \"picture.ai_contrast\": {" + levels + "}");
        assertThat(p.kind(FeatureId.PICTURE_SUPER_RES)).isEqualTo(FeatureKind.TOGGLE);
        assertThat(RowForm.of(FeatureId.PICTURE_SUPER_RES, p)).isEqualTo(RowForm.SWITCH);
        assertThat(p.kind(FeatureId.PICTURE_AI_CONTRAST)).isEqualTo(FeatureKind.CHOICE);
        assertThat(p.options(FeatureId.PICTURE_AI_CONTRAST)).containsExactly("off", "low", "high").inOrder();
        assertThat(p.ordered(FeatureId.PICTURE_AI_CONTRAST)).isTrue();
        assertThat(RowForm.of(FeatureId.PICTURE_AI_CONTRAST, p)).isEqualTo(RowForm.STEPS);
        assertWithMessage("a feature that the profile does not have").that(p.kind(FeatureId.PICTURE_DYNAMIC_CONTRAST)).isEqualTo(FeatureKind.TOGGLE);
        for (String bad : new String[] {"[\"off\", \"on\"]", "[\"low\", \"medium\", \"high\"]"}) {
            assertWithMessage(bad).that(MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {\"picture.ai_contrast\": {\"options\": " + bad + "}}, \"keys\": {"
                    + "\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}").problems()).hasSize(1);
        }
    }

    private static RowLook look(FeatureId f, RowForm form, MenuState.Builder b) { return RowLook.of(f, form, b == null ? null : b.build()); }

    /** Nothing that was not read can be changed, but a page opens before its value is there. */
    @Test void aRowIsOpenOnlyWithAValue() {
        for (RowForm form : new RowForm[] {RowForm.SWITCH, RowForm.STEPS, RowForm.RADIOS, RowForm.SLIDER}) {
            for (MenuState.Builder b : new MenuState.Builder[] {null, MenuState.builder()}) {
                RowLook l = look(FeatureId.PICTURE_MEMC, form, b);
                assertWithMessage(form.name()).that(l.shown).isTrue();
                assertWithMessage(form.name()).that(l.open).isFalse();
                assertThat(l.on).isNull();
                assertThat(l.number).isNull();
            }
        }
        assertThat(look(FeatureId.PICTURE_CC, RowForm.OPENS, null).open).isTrue();
        assertThat(look(FeatureId.PICTURE_CC, RowForm.OPENS, MenuState.builder().disable(FeatureId.PICTURE_CC)).open).isFalse();
        assertThat(look(FeatureId.PICTURE_RESET, RowForm.RUNS, null).open).isTrue();
    }

    @Test void aSwitchIsOnOffOrUnknown() {
        assertThat(look(FeatureId.PROJECTION_REAR, RowForm.SWITCH, MenuState.builder().on(FeatureId.PROJECTION_REAR, true)).on).isTrue();
        assertThat(look(FeatureId.EYE, RowForm.SWITCH, MenuState.builder().put(FeatureId.EYE, "off")).on).isFalse();
        assertThat(look(FeatureId.EYE, RowForm.MODES, MenuState.builder().put(FeatureId.EYE, "rest")).on).isTrue();
        RowLook strange = look(FeatureId.EYE, RowForm.SWITCH, MenuState.builder().put(FeatureId.EYE, "7"));
        assertThat(strange.on).isNull();
        assertThat(strange.open).isFalse();
    }

    @Test void whatTheDeviceHidesOrClosesIsHiddenOrClosed() {
        RowLook l = look(FeatureId.PQ_CONTRAST, RowForm.SLIDER, MenuState.builder().put(FeatureId.PQ_CONTRAST, "40").hide(FeatureId.PQ_CONTRAST));
        assertThat(l.shown).isFalse();
        assertThat(l.number).isEqualTo(40);
        l = look(FeatureId.PQ_CONTRAST, RowForm.SLIDER, MenuState.builder().put(FeatureId.PQ_CONTRAST, "40").disable(FeatureId.PQ_CONTRAST));
        assertThat(l.shown).isTrue();
        assertThat(l.open).isFalse();
    }
}
