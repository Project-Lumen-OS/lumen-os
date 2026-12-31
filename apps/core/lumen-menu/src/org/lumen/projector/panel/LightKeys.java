// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;

import org.lumen.icons.IconText;
import org.lumen.menu.FeatureId;
import org.lumen.menu.IrisRule;
import org.lumen.menu.PressAgain;
import org.lumen.menu.SliderOff;
import org.lumen.projector.R;
import org.lumen.projector.ui.SliderRow;
import org.lumen.ui.theme.Theme;

/** The two ends of the light slider: a second press past the top asks for Boost, one below the lowest level puts the light out. Any other key drops the question. */
final class LightKeys {
    private static final long BOOST_PRESS_WINDOW_MS = 3_000;

    private final MenuController menu;
    private final PressAgain boostAsk = new PressAgain(BOOST_PRESS_WINDOW_MS);
    /** LEFT at the lowest brightness asks while its hint is on screen (the note's slide in and hold). */
    private final SliderOff sliderOff = new SliderOff(Theme.Motion.STOCK_NOTIFY_SLIDE + Theme.Motion.STOCK_NOTIFY_HOLD);

    LightKeys(MenuController menu) { this.menu = menu; }

    /** Every key that goes down, with the view that has the focus. */
    void heard(View focused, int key) {
        boolean lamp = menu.rows.isLamp(focused);
        int start = start(focused);
        sliderOff.key(lamp && key == start);
        boostAsk.key(!lamp ? 0 : key == start ? -1 : key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0);
    }

    /** At "Boost" a press towards the start arms, a second one within 3 s turns it off. True: the key was that. */
    boolean leavesBoost(View focused, int key, boolean first) {
        if (!menu.rows.isLamp(focused) || key != start(focused) || !menu.rows.boostOn()) return false;
        if (first) boostPress(-1);
        return true;
    }

    /** The menu closes. */
    void drop() {
        boostAsk.cancel();
        sliderOff.cancel();
    }

    /** The key towards the lowest level: the slider is mirrored with a language from right to left. */
    private static int start(View lamp) {
        return lamp instanceof SliderRow && ((SliderRow) lamp).isRtl() ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
    }

    /** Boost: two presses beyond the top level to enter, two below Boost to leave. dir +1 enter, -1 leave. */
    private void boostPress(int dir) {
        if (boostAsk.press(dir, SystemClock.uptimeMillis())) {
            menu.changes.change(FeatureId.BOOST, dir > 0 ? "on" : "off");
            return;
        }
        menu.host.note(IconText.keys(menu.app, menu.s(dir > 0 ? R.string.lumen_m_panel_boost_press_again
                : R.string.lumen_m_panel_boost_leave_press_again)));
    }

    /**
     * A light slider is pressed past its end. LEFT at the lowest level asks like Boost, then goes the way of the "Turn off
     * screen" row (the menu closes first). RIGHT at the top is the step to Boost, only where this projector reads it: never a
     * dead step, never past a device top below the profile's (f/5.5 and f/7 under Allow lowering brightness: the end there is
     * the stock light). Where the device says why the light ends there (the note of its row), RIGHT shows that.
     */
    void edge(SliderRow row, int dir) {
        switch (sliderOff.edge(menu.has(FeatureId.LAMP_OFF), row.isKnown() ? row.getValue() : null, row.getMin(), dir, 0,
                SystemClock.uptimeMillis())) {
            case HINT: menu.host.note(IconText.keys(menu.app, menu.s(R.string.lumen_m_lamp_off_press_again))); return;
            case OFF: MenuController.safe("lamp off", () -> menu.changes.action(FeatureId.LAMP_OFF)); return;
            default: break;
        }
        String why = dir > 0 && menu.now() != null ? menu.now().note(FeatureId.LAMP) : null;
        if (why != null) menu.host.note(why);
        else if (dir > 0 && menu.spec.boostLevel() > 0 && menu.has(FeatureId.BOOST) && "off".equals(menu.value(FeatureId.BOOST))
                && IrisRule.boostPastEnd(menu.now(), menu.rows.lampMin(), menu.rows.lampMax())) {
            MenuController.safe("boost", () -> boostPress(1));
        }
    }
}
