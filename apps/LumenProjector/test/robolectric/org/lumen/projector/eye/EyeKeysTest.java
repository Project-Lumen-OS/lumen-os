// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.lumen.projector.eye.EyeKeys.Act.EAT;
import static org.lumen.projector.eye.EyeKeys.Act.PICTURE;
import static org.lumen.projector.eye.EyeKeys.Act.PICTURE_AND_OFF;

import android.view.KeyEvent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.MenuProfile;
import org.lumen.projector.eye.EyeKeys.Act;
import org.lumen.projector.eye.EyeKeys.GearOff;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The keys while the eye protection window is up: every one is eaten, and only a press made on the window does something. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class EyeKeysTest {
    private static final int GEAR = KeyEvent.KEYCODE_SETTINGS, GEAR_HOLD = KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU,
            DOWN = KeyEvent.ACTION_DOWN, UP = KeyEvent.ACTION_UP;

    private final EyeKeys keys = new EyeKeys();

    private static KeyEvent key(int code, int action, int repeat, long downTime, int flags) {
        return new KeyEvent(downTime, downTime + 10, action, code, repeat, 0, -1, 0, flags);
    }

    private Act global(GearOff off, int code, int action, int repeat, long downTime) {
        return keys.global(key(code, action, repeat, downTime, 0), off);
    }

    private Act shortGear(GearOff off) {
        assertThat(global(off, GEAR, DOWN, 0, 100)).isEqualTo(EAT);
        return global(off, GEAR, UP, 0, 100);
    }

    private Act heldGear(GearOff off) {
        assertThat(global(off, GEAR, DOWN, 0, 200)).isEqualTo(EAT);
        Act held = global(off, GEAR, DOWN, 1, 200);
        assertWithMessage("once a press").that(global(off, GEAR, DOWN, 2, 200)).isEqualTo(EAT);
        assertWithMessage("its end is no short press").that(global(off, GEAR, UP, 0, 200)).isEqualTo(EAT);
        return held;
    }

    private static GearOff of(String features, String keys) {
        MenuProfile p = MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"adapter\": \"t\", \"features\": {" + features + "},"
                + " \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"" + keys + "}, \"game_menu\": {\"enabled\": false}}");
        assertWithMessage(p.problems().toString()).that(p.ok()).isTrue();
        return GearOff.of(p);
    }

    @Test
    public void aGearPressGivesThePictureBackAndAHeldOneAlsoTurnsProtectionOff() {
        assertThat(shortGear(GearOff.HELD)).isEqualTo(PICTURE);
        assertThat(heldGear(GearOff.HELD)).isEqualTo(PICTURE_AND_OFF);
    }

    /** The stock of the Z9X HB. */
    @Test
    public void everyGearPressTurnsProtectionOffWhereTheStockDoesIt() {
        assertThat(shortGear(GearOff.PRESS)).isEqualTo(PICTURE_AND_OFF);
        assertThat(heldGear(GearOff.PRESS)).isEqualTo(PICTURE_AND_OFF);
    }

    @Test
    public void withoutASwitchInTheMenuTheGearOnlyGivesThePictureBack() {
        assertThat(shortGear(GearOff.NEVER)).isEqualTo(PICTURE);
        assertThat(heldGear(GearOff.NEVER)).isEqualTo(PICTURE);
        assertThat(global(GearOff.NEVER, GEAR_HOLD, DOWN, 0, 300)).isEqualTo(PICTURE);
    }

    /** The XGIMI remotes find a held gear by themselves and send one key for it. */
    @Test
    public void theGearHoldOfTheRemoteIsAHeldGear() {
        assertThat(global(GearOff.HELD, GEAR_HOLD, DOWN, 0, 300)).isEqualTo(PICTURE_AND_OFF);
        assertThat(global(GearOff.HELD, GEAR_HOLD, DOWN, 1, 300)).isEqualTo(EAT);
        assertThat(global(GearOff.HELD, GEAR_HOLD, UP, 0, 300)).isEqualTo(EAT);
    }

    @Test
    public void aGearPressThatBeganBeforeTheWindowIsOnlyEaten() {
        global(GearOff.HELD, GEAR, DOWN, 0, 400);
        keys.reset();
        assertThat(global(GearOff.HELD, GEAR, DOWN, 1, 400)).isEqualTo(EAT);
        assertThat(global(GearOff.HELD, GEAR, UP, 0, 400)).isEqualTo(EAT);
    }

    @Test
    public void aCanceledGearPressIsOnlyEaten() {
        global(GearOff.PRESS, GEAR, DOWN, 0, 500);
        assertThat(keys.global(key(GEAR, UP, 0, 500, KeyEvent.FLAG_CANCELED), GearOff.PRESS)).isEqualTo(EAT);
    }

    @Test
    public void noOtherGlobalKeyDoesAnything() {
        for (int code : new int[] {KeyEvent.KEYCODE_TV_INPUT, KeyEvent.KEYCODE_ASSIST, KeyEvent.KEYCODE_ALL_APPS, KeyEvent.KEYCODE_BUTTON_1}) {
            assertThat(global(GearOff.HELD, code, DOWN, 0, 600)).isEqualTo(EAT);
            assertThat(global(GearOff.HELD, code, DOWN, 1, 600)).isEqualTo(EAT);
            assertThat(global(GearOff.HELD, code, UP, 0, 600)).isEqualTo(EAT);
        }
    }

    @Test
    public void backAndOkGiveThePictureBackWhenTheyGoUp() {
        for (int code : new int[] {KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER}) {
            assertThat(keys.window(key(code, DOWN, 0, 700, 0), true)).isEqualTo(EAT);
            assertThat(keys.window(key(code, DOWN, 1, 700, 0), true)).isEqualTo(EAT);
            assertThat(keys.window(key(code, UP, 0, 700, 0), true)).isEqualTo(PICTURE);
        }
    }

    /** On the transparent layer of the cutout models the picture is still there: OK belongs to nobody. */
    @Test
    public void onlyBackWorksOnTheLayer() {
        keys.window(key(KeyEvent.KEYCODE_DPAD_CENTER, DOWN, 0, 800, 0), false);
        assertThat(keys.window(key(KeyEvent.KEYCODE_DPAD_CENTER, UP, 0, 800, 0), false)).isEqualTo(EAT);
        keys.window(key(KeyEvent.KEYCODE_BACK, DOWN, 0, 810, 0), false);
        assertThat(keys.window(key(KeyEvent.KEYCODE_BACK, UP, 0, 810, 0), false)).isEqualTo(PICTURE);
    }

    @Test
    public void aBackThatBeganElsewhereOrWasCanceledIsOnlyEaten() {
        int back = KeyEvent.KEYCODE_BACK;
        assertThat(keys.window(key(back, UP, 0, 900, 0), true)).isEqualTo(EAT);
        keys.window(key(KeyEvent.KEYCODE_ENTER, DOWN, 0, 900, 0), true);
        assertThat(keys.window(key(back, UP, 0, 900, 0), true)).isEqualTo(EAT);
        keys.window(key(back, DOWN, 0, 910, 0), true);
        assertThat(keys.window(key(back, UP, 0, 910, KeyEvent.FLAG_CANCELED), true)).isEqualTo(EAT);
        keys.window(key(back, DOWN, 0, 920, 0), true);
        keys.reset();
        assertThat(keys.window(key(back, UP, 0, 920, 0), true)).isEqualTo(EAT);
    }

    @Test
    public void theMenuProfileSaysWhatTheGearDoes() {
        String eye = "\"eye\": {\"options\": [\"off\", \"on\"], \"ordered\": true}", lamp = "\"lamp\": {\"min\": 1, \"max\": 10}";
        assertThat(of(eye, "")).isEqualTo(GearOff.HELD);
        assertThat(of(eye, ", \"eye_gear_short\": \"restore\"")).isEqualTo(GearOff.HELD);
        assertThat(of(eye, ", \"eye_gear_short\": \"restore_off\"")).isEqualTo(GearOff.PRESS);
        assertWithMessage("RS 20 and T10").that(of(lamp, "")).isEqualTo(GearOff.NEVER);
        assertWithMessage("a broken profile keeps protection on").that(GearOff.of(MenuProfile.parse("{"))).isEqualTo(GearOff.NEVER);
    }
}
