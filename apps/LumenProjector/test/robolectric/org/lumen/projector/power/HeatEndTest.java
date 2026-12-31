// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManagerGlobal;

import com.google.common.collect.Range;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.ui.DialogPanel;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.TextRow;
import org.lumen.testkit.AndroidCalls;
import org.lumen.testkit.AppProcess;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** The end of a projector that is too hot: it comes in its time whatever is on the screen, whoever presses a key and whatever Android answers, and the next start says why. */
@Config(shadows = AndroidCalls.Power.class)
public final class HeatEndTest extends Projector {
    private HeatEnd end;

    @Before public void aProjectorInUse() {
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
        for (String of : new String[] {"sBusy", "sHaltInFlight"}) ReflectionHelpers.setStaticField(PowerActions.class, of, false);
        end = process("boot 1");
        AndroidCalls.reset();
    }

    @After public void theNextTestMaySleep() {
        ReflectionHelpers.setStaticField(SleepRule.class, "sEnd", null);
        StandbyState.to(StandbyState.Phase.NONE);
        cover("NONE");
        OverlayHost.get(app).dismissAll(false);
        AppProcess.quit("lumen-heat");
        AppProcess.settle();
    }

    /** What the eye protection has over the picture. */
    private static void cover(String what) {
        Class<?> covers = ReflectionHelpers.getStaticField(EyeGuard.class, "sShown").getClass();
        for (Object c : covers.getEnumConstants()) if (((Enum<?>) c).name().equals(what)) ReflectionHelpers.setStaticField(EyeGuard.class, "sShown", c);
    }

    /** The process of the app starts: of the one before is left what lies on the disk. */
    private HeatEnd process(String boot) {
        AppProcess.quit("lumen-heat");
        OverlayHost.get(app).dismissAll(false);
        org.lumen.projector.Ui.main().removeCallbacksAndMessages(null);
        ReflectionHelpers.setStaticField(SleepRule.class, "sEnd", null);
        HeatEnd e = new HeatEnd(app, boot);
        e.goOn();
        return e;
    }

    private static void go(long ms) { AppProcess.run(ms, 100); }

    /** How often Android was asked for the power off since the last look. */
    private static int asked() { return times().size(); }

    /** When it was, since {@link AndroidCalls#began}. An animation of a window makes the time of a test go a little faster than {@link #go} says. */
    private static List<Long> times() {
        List<Long> out = new ArrayList<>();
        for (String c : AndroidCalls.calls()) if (c.contains("shutdown userrequested")) out.add(Long.valueOf(c.substring(0, c.indexOf(' '))));
        return out;
    }

    /** Once, {@code ms} after {@link AndroidCalls#began}: the clock of the test goes in steps, and the curtain takes some of it. */
    private static void offAfter(long ms) {
        List<Long> times = times();
        assertThat(times).hasSize(1);
        assertThat(times.get(0)).isIn(Range.closed(ms, ms + 900));
    }

    /** Every text in a window of the app. */
    private static List<String> onScreen() {
        List<String> out = new ArrayList<>();
        for (View v : WindowManagerGlobal.getInstance().getWindowViews()) texts(v, out);
        return out;
    }

    private static void texts(View v, List<String> out) {
        if (v instanceof TextRow) out.add(String.valueOf(((TextRow) v).getText()));
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) texts(((ViewGroup) v).getChildAt(i), out);
    }

    // ------------------------------------------------------------------ the end
    @Test public void theSecondsRunAndThenItIsOff() {
        path.curtain = true;
        AndroidCalls.began();
        end.in(HeatFault.HOT, 15);
        go(500);
        assertThat(onScreen()).containsAtLeast("heat_off", "heat_off_text").inOrder();
        go(16_000);
        assertThat(did).containsAtLeast("black with the mark", "mark off").inOrder();
        offAfter(15_000);
    }

    /** The vendor says it with every round of its guard, two or three times a second. */
    @Test public void aWordThatComesAgainDoesNotBeginTheSecondsAnew() {
        AndroidCalls.began();
        for (int i = 0; i < 40; i++) {
            end.in(HeatFault.HOT, 15);
            go(400);
        }
        offAfter(15_000);
    }

    @Test public void aSecondFaultOnlyBringsTheEndNearer() {
        end.in(HeatFault.UNREAD, 30);
        go(5_000);
        assertThat(onScreen()).contains("heat_unread");
        AndroidCalls.began();
        end.in(HeatFault.FAN, 15);
        go(5_000);
        assertThat(onScreen()).containsAtLeast("heat_fan", "heat_fan_text").inOrder();
        end.in(HeatFault.HOT, 15);
        go(4_000);
        assertThat(onScreen()).contains("heat_fan");
        go(6_500);
        offAfter(15_000);
    }

    /** Android refuses the window, or the power module has not started: nobody reads a warning, and the end comes. */
    @Test public void itNeedsNoWindow() {
        shut = true;
        end.in(HeatFault.HOT, 15);
        go(15_100);
        assertThat(onScreen()).isEmpty();
        assertThat(asked()).isEqualTo(1);
        end = process("boot 2");
        ReflectionHelpers.setStaticField(PowerActions.class, "sPath", null);
        end.in(HeatFault.HOT, 15);
        go(15_100);
        assertThat(asked()).isEqualTo(1);
    }

    /**
     * The light is off: the window that waits for a key in a standby closes for another one, and takes that for the user who is back. Or somebody stands near the lens: on its cover the
     * warning would shine, and take the keys. So the end comes in its time without a word, and the word comes with the picture.
     */
    @Test public void thereIsNoWindowWithoutAPictureAndOnTheCoverForTheEyes() {
        Object[][] states = {
                {"a standby", (Runnable) () -> StandbyState.to(StandbyState.Phase.HELD), (Runnable) () -> StandbyState.to(StandbyState.Phase.NONE)},
                {"turn off screen", (Runnable) () -> path.lampOff.turnOff(ok -> { }), (Runnable) path.lampOff::turnOn},
                {"a sleep", (Runnable) () -> display(false), (Runnable) () -> display(true)},
                {"the eyes", (Runnable) () -> cover("LIGHT_DOWN"), (Runnable) () -> cover("NONE")}};
        int boot = 2;
        for (Object[] s : states) {
            end = process("boot " + boot++);
            ReflectionHelpers.setStaticField(PowerActions.class, "sBusy", false);
            did.clear();
            ((Runnable) s[1]).run();
            AndroidCalls.began();
            end.in(HeatFault.HOT, 15);
            go(16_000);
            assertWithMessage((String) s[0]).that(did).doesNotContain("window HeatNotice");
            offAfter(15_000);
            end = process("boot " + boot++);
            end.in(HeatFault.HOT, 15);
            go(5_000);
            assertWithMessage((String) s[0]).that(onScreen()).isEmpty();
            ((Runnable) s[2]).run();
            go(1_100);
            assertWithMessage((String) s[0] + " is over").that(onScreen()).contains("heat_off");
        }
    }

    /** A call of Android that does not come back holds the main thread. */
    @Test public void itNeedsNoMainThread() {
        end.in(HeatFault.HOT, 15);
        shadowOf(((SafeHandler) ReflectionHelpers.getField(end, "clock")).getLooper()).idleFor(Duration.ofMillis(24_900));
        assertThat(asked()).isEqualTo(0);
        shadowOf(((SafeHandler) ReflectionHelpers.getField(end, "clock")).getLooper()).idleFor(Duration.ofMillis(200));
        assertThat(asked()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ the keys
    @Test public void noKeyTakesTheWarningAway() {
        end.in(HeatFault.HOT, 15);
        go(500);
        View window = OverlayHost.get(app).current().rootView();
        long t = SystemClock.uptimeMillis();
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) window.dispatchKeyEvent(new KeyEvent(t, t, action, KeyEvent.KEYCODE_BACK, 0));
        go(400);
        assertThat(onScreen()).contains("heat_off");
        OverlayHost.get(app).dismissAll(false);                    // HOME
        assertThat(onScreen()).doesNotContain("heat_off");
        go(1_000);
        assertThat(onScreen()).contains("heat_off");
        go(14_000);
        assertThat(asked()).isEqualTo(1);
    }

    private void button() { ReflectionHelpers.callInstanceMethod(DialogPanel.class, OverlayHost.get(app).current(), "finish", ClassParameter.from(boolean.class, true)); }

    @Test public void theButtonDoesNotWait() {
        end.in(HeatFault.HOT, 15);
        go(1_000);
        button();
        go(200);
        assertThat(asked()).isEqualTo(1);
        go(5_000);
        assertThat(asked()).isEqualTo(0);
        assertThat(onScreen()).doesNotContain("heat_off");
    }

    /** In the stock too: with its mark of the heat every sleep is the power off. */
    @Test public void thePowerKeyIsThePowerOff() {
        end.in(HeatFault.HOT, 15);
        go(1_000);
        AndroidCalls.began();
        press(100);
        go(500);
        assertThat(did).doesNotContain("sleep: power key");
        assertThat(did).doesNotContain("window Tiles");
        offAfter(0);
    }

    /** Neither Lumen OS Live nor an update that writes keeps a hot projector on. */
    @Test public void aSleepThatLumenDidNotStartIsThePowerOffToo() {
        assertThat(SleepRule.decide(app)).isNull();
        SleepRule.woke();
        end.in(HeatFault.HOT, 15);
        go(100);
        for (int i = 0; i < 2; i++) assertThat(SleepRule.decide(app)).contains("HOT");
    }

    // ------------------------------------------------------------------ Android
    @Test public void anAndroidThatRefusesIsAskedAgain() {
        AndroidCalls.shutdownFails = true;
        end.now(HeatFault.HOT);
        go(30_100);
        assertThat(asked()).isEqualTo(4);
        AndroidCalls.shutdownFails = false;
        go(10_000);
        assertThat(asked()).isEqualTo(1);
    }

    /** A sleep that has just begun holds every other power action up. */
    @Test public void anotherActionUnderWayDoesNotSwallowTheEnd() {
        PowerActions.sleep("sleep timer");
        end.now(HeatFault.HOT);
        go(9_900);
        assertThat(asked()).isEqualTo(0);
        go(200);
        assertThat(asked()).isEqualTo(1);
    }

    // ------------------------------------------------------------------ a guard that counts by itself
    @Test public void theWarningOfAGuardIsOnlyAWindow() {
        List<String> pressed = new ArrayList<>();
        end.warn(HeatFault.FAN, 12, () -> pressed.add("button"));
        go(500);
        assertThat(onScreen()).containsAtLeast("heat_fan", "heat_fan_text").inOrder();
        end.calm();
        go(500);
        assertThat(onScreen()).isEmpty();
        go(20_000);
        assertThat(asked()).isEqualTo(0);
        assertThat(SleepRule.noMoreSleep()).isNull();
        end.warn(HeatFault.HOT, 12, () -> pressed.add("button"));
        go(500);
        button();
        assertThat(pressed).containsExactly("button");
    }

    /** Else nobody could turn the projector off in it while the warning is on. */
    @Test public void theWarningLeavesThePowerMenuAlone() {
        end.warn(HeatFault.HOT, 12, () -> { });
        go(500);
        press(100);
        go(3_000);
        assertThat(PowerKey.menuOpen()).isTrue();
        OverlayHost.get(app).dismissAll(false);
        go(1_500);
        assertThat(onScreen()).contains("heat_off");
        end.calm();
    }

    // ------------------------------------------------------------------ the app and the projector start again
    @Test public void aProcessThatDiesDoesNotGiveTheProjectorMoreTime() {
        AndroidCalls.began();
        end.in(HeatFault.HOT, 15);
        go(5_000);
        end = process("boot 1");
        go(5_000);
        assertThat(onScreen()).contains("heat_off");
        go(6_000);
        offAfter(15_000);
        end = process("boot 1");                                   // and one that dies while Android goes down
        ReflectionHelpers.setStaticField(PowerActions.class, "sBusy", false);
        go(100);
        assertThat(asked()).isEqualTo(1);
    }

    @Test public void theNextStartSaysWhy() {
        String[] words = {"heat_was_off_text", "heat_was_off_unread", "heat_was_off_fan"};
        for (HeatFault why : HeatFault.values()) {
            end = process("the boot before " + why);
            end.now(why);
            end.bootCompleted();
            go(100);
            assertWithMessage("in the same boot").that(onScreen()).doesNotContain("heat_was_off");
            end = process("the boot after " + why);
            end.bootCompleted();
            go(500);
            assertThat(onScreen()).containsAtLeast("heat_was_off", words[why.ordinal()]).inOrder();
            button();
            go(500);
            assertThat(onScreen()).isEmpty();
            end = process("the boot after " + why);
            end.bootCompleted();
            go(500);
            assertWithMessage("once").that(onScreen()).doesNotContain("heat_was_off");
        }
    }

    @Test public void theWordOfTheNextStartWaitsForAWindow() {
        end.now(HeatFault.FAN);
        go(100);
        end = process("boot 2");
        shut = true;
        end.bootCompleted();
        go(20_000);
        assertThat(onScreen()).isEmpty();
        shut = false;
        go(5_000);
        assertThat(onScreen()).contains("heat_was_off_fan");
    }

    /** Another app comes in front, as the one of the input that the projector starts with. */
    @Test public void aWordThatNobodyCouldReadComesAgain() {
        end.now(HeatFault.HOT);
        go(100);
        end = process("boot 2");
        end.bootCompleted();
        go(1_000);
        assertThat(onScreen()).contains("heat_was_off_text");
        OverlayHost.get(app).dismissAll(false);
        go(4_000);
        assertThat(onScreen()).isEmpty();
        end = process("boot 3");                                   // nor did he see it in that start
        end.bootCompleted();
        go(1_000);
        OverlayHost.get(app).dismissAll(false);
        go(5_100);
        assertThat(onScreen()).contains("heat_was_off_text");
        go(HeatWord.READ_MS + 500);
        OverlayHost.get(app).dismissAll(false);
        go(20_000);
        assertWithMessage("it was there long enough").that(onScreen()).isEmpty();
        end = process("boot 4");
        end.bootCompleted();
        go(20_000);
        assertThat(onScreen()).isEmpty();
    }

    /** It closes nothing that he has opened, and waits for the picture. */
    @Test public void theWordOfTheNextStartDisturbsNobody() {
        end.now(HeatFault.HOT);
        go(100);
        end = process("boot 2");
        DialogPanel his = new DialogPanel("his own", "text", "ok", null, null);
        his.stays(org.lumen.projector.ui.Stay.OPEN);
        OverlayHost.get(app).show(his);
        end.bootCompleted();
        go(10_000);
        assertThat(onScreen()).contains("his own");
        his.dismiss();
        cover("SILHOUETTE");
        go(10_000);
        assertThat(onScreen()).doesNotContain("heat_was_off");
        cover("NONE");
        go(5_500);
        assertThat(onScreen()).contains("heat_was_off_text");
    }

    /** The user pulled the plug or pressed the key during the warning: he knows. */
    @Test public void anEndThatDidNotComeIsNoNews() {
        end.in(HeatFault.HOT, 15);
        go(5_000);
        end = process("boot 2");
        end.bootCompleted();
        go(20_000);
        assertThat(onScreen()).isEmpty();
        assertThat(asked()).isEqualTo(0);
    }

    // ------------------------------------------------------------------ the report
    @Test public void aReportTellsWhatHappened() {
        end.in(HeatFault.HOT, 15);
        go(15_100);
        end = process("boot 2");
        end.log().now(() -> "callback registered");
        String text = end.log().text();
        assertThat(text).startsWith("callback registered\n\n");
        assertThat(text).contains("HOT: the projector turns off in 15 s");
        assertThat(text).contains("HOT: the projector turns off now");
        for (int i = 0; i < 100; i++) end.log().add("line\n" + i);
        text = end.log().text();
        assertThat(text).contains("line 99");
        assertThat(text).doesNotContain("line 59\n");
        assertThat(text.split("\n")).hasLength(42);
    }
}
