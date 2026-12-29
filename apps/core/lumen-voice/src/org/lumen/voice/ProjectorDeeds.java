// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.content.Context;
import android.icu.text.MeasureFormat;
import android.icu.util.Measure;
import android.icu.util.MeasureUnit;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.hdmiports.HdmiPort;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.menu.Answer;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ResultKind;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.SleepTimerPage;
import org.lumen.source.Opened;
import org.lumen.source.SourceKey;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * What the assistant does with the projector itself: a row of the menu, an input, the sleep timer, the film that plays, the weather. Each
 * says on the capsule what became of it, read from the projector and not from the words. Main thread; what waits for another app
 * runs on {@link Assistant#door}.
 */
final class ProjectorDeeds {
    private static final String TAG = "LumenAssistant";
    /** The name with which the viewer of the inputs is opened: it shows which input that is. */
    private static final String REASON = "voice";
    /** So long the weather is waited for: Lumen Home may ask several servers, one after the other. */
    static final long WEATHER_MS = 5_000;

    private ProjectorDeeds() {}

    /** Runs {@code then} on the main thread, unless the key was pressed again after {@code press} or the eye protection has come over the picture in between. */
    private static void later(Context c, int press, Runnable then) {
        Ui.main().post(() -> {
            if (Assistant.next(press)) return;
            if (Assistant.host().covered(c)) Assistant.hideNow();
            else then.run();
        });
    }

    // ------------------------------------------------------------------ rows of the menu

    static void change(Context c, Commands.Cmd cmd) {
        FeatureStore store = Assistant.host().values(c);
        FeatureId row = MenuOrders.row(cmd);
        int press = Assistant.press();                                 // a row changes all the same after the next one, only nothing is said of it
        store.fresh(MenuOrders.FRESH_MS, () -> {
            if (Assistant.host().covered(c)) {
                Assistant.hideNow();
                return;
            }
            String value = MenuOrders.value(cmd, store);
            if (value != null) store.set(row, value, FeatureStore.Origin.KEY, a -> { if (!Assistant.next(press)) told(c, store, a); });
            else if (!Assistant.next(press)) Assistant.show(Assistant.text(R.string.lumen_voice_not_here));
        });
    }

    private static void told(Context c, FeatureStore store, Answer a) {
        Log.i(TAG, "row " + a);
        if (a.done()) {
            Assistant.show(Assistant.text(a.feature.title) + ": " + word(store, a.feature, a.now != null ? a.now : a.value));
        } else if (a.kind == ResultKind.ASK) {                         // the menu has the question
            Assistant.hideNow();
            Assistant.host().openMenu(c, a.feature.id);
        } else {
            Assistant.reply(why(c, a.note), true, 3000);
        }
    }

    /** The name of a value: the one that the projector gives it, that of the menu, or the number itself. */
    private static String word(FeatureStore store, FeatureId row, String value) {
        String own = store.now() == null ? null : store.now().label(row, value);
        int res = row.choices.text(value);
        return own != null ? own : res != 0 ? Assistant.text(res) : value;
    }

    /** Why a row does not change now, in the words of the menu where they need nothing more. */
    private static String why(Context c, Note n) {
        if (n != null && n.text != null) return n.text.toString();
        int res = n == null || n.res == null || n.args.length > 0 ? 0 : c.getResources().getIdentifier(n.res, "string", c.getPackageName());
        return Assistant.text(res != 0 ? res : R.string.lumen_voice_not_now);
    }

    // ------------------------------------------------------------------ inputs

    static void input(Context c, int port) {
        int press = Assistant.press();
        Assistant.door.execute(() -> {
            boolean there = false;
            for (int p : SourceKey.ports(c)) there |= p == port;
            if (there) open(c, press, port);
            else later(c, press, () -> Assistant.show(Assistant.text(R.string.lumen_voice_not_here)));
        });
    }

    /** Opens the input whose device is called {@code spoken}, or runs {@code none}. */
    static void device(Context c, String spoken, Runnable none) {
        int press = Assistant.press();
        Assistant.door.execute(() -> {
            List<AppMatcher.App> named = new ArrayList<>();
            List<HdmiPort> ports = Assistant.host().has(c, FeatureId.INPUT) ? HdmiPorts.read(c) : null;
            if (ports != null) for (HdmiPort p : ports) if (p.title != null) named.add(new AppMatcher.App(Integer.toString(p.port), p.title));
            AppMatcher.App found = AppMatcher.device(spoken, named);
            if (found == null) later(c, press, none);
            else open(c, press, Integer.parseInt(found.pkg));
        });
    }

    /** The viewer names the input itself, so the capsule goes. On {@link Assistant#door}. */
    private static void open(Context c, int press, int port) {
        if (Assistant.next(press)) return;
        if (Assistant.host().covered(c)) {
            Ui.main().post(Assistant::hideNow);
            return;
        }
        SourceKey.openPort(c, port, REASON, end -> later(c, press, () -> {
            if (end == Opened.DONE || end == Opened.ASKED) Assistant.hideNow();
            else Assistant.show(Assistant.text(end == Opened.UNKNOWN ? R.string.lumen_try_again : R.string.lumen_voice_failed));
        }));
    }

    // ------------------------------------------------------------------ the sleep timer

    static void timer(Context c, Commands.Cmd cmd) {
        SleepTimerPage.Timer t = SleepTimerPage.timer();
        if (t == null) {
            Assistant.show(Assistant.text(R.string.lumen_voice_not_here));
            return;
        }
        if (cmd.kind == CommandKind.TIMER && cmd.n > SleepTimerPage.CUSTOM_MAX) {      // the page shows how long it can be
            Assistant.screen(c, FeatureId.SETTINGS_SLEEP_TIMER);
            return;
        }
        if (cmd.kind == CommandKind.TIMER) t.start(cmd.n);
        else if (cmd.kind == CommandKind.TIMER_OFF) t.stop();
        Assistant.reply(t.leftMs() > 0 ? SleepTimerPage.endsAt(Assistant.L(c), t) : Assistant.text(R.string.lumen_sleep_timer_off), true, 3000);
    }

    // ------------------------------------------------------------------ what plays, the weather

    static void jump(Context c, int seconds, Locale loc) {
        if (!Playback.visible(c)) {                                    // the app that plays goes on by its own step, and shows it
            Assistant.press(seconds < 0 ? KeyEvent.KEYCODE_MEDIA_REWIND : KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);
            Assistant.hideSoon(600);
            return;
        }
        if (!Playback.jump(c, seconds)) {
            Assistant.show(Assistant.text(R.string.lumen_voice_not_now));
            return;
        }
        int s = Math.abs(seconds);
        Measure m = s % 60 == 0 ? new Measure(s / 60, MeasureUnit.MINUTE) : new Measure(s, MeasureUnit.SECOND);
        Assistant.show((seconds < 0 ? "\u2212" : "+") + MeasureFormat.getInstance(loc, MeasureFormat.FormatWidth.SHORT).format(m));
    }

    static void weather(Context c, Locale loc, Runnable none) {
        int press = Assistant.press();
        boolean[] over = new boolean[1];                               // main thread: the first of the two has answered
        Consumer<String> tell = line -> later(c, press, () -> {
            if (over[0]) return;
            over[0] = true;
            if (line == null) none.run();
            else Assistant.answer(line, loc);
        });
        Assistant.sky.execute(() -> tell.accept(HomeWeather.now(c, loc)));
        Ui.main().postDelayed(() -> tell.accept(null), WEATHER_MS);
    }
}
