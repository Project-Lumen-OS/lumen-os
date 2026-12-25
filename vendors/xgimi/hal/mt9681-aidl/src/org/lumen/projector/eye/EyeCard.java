// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.eye;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.projector.R;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.Mt9681EyeRows;
import org.lumen.projector.panel.Mt9681Features;
import org.lumen.ui.TvFocus;
import org.lumen.ui.page.Ask;

import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import static org.lumen.projector.panel.MenuTokens.EYE_FOLLOW;
import static org.lumen.projector.panel.MenuTokens.EYE_OFF;
import static org.lumen.projector.panel.MenuTokens.EYE_ON;

/**
 * The switch of the eye protection for somebody whose picture LumenEyeGuard covered ({@link EyeCover}): the state is read, then
 * the stock question of the menu row ({@link Mt9681Features#question}); a model with modes lists them first. Nothing is sent
 * before the answer, and the protection goes off only after an explicit Turn off. The calls are those of the menu row
 * ({@link Mt9681EyeRows}), also on MIRA and AURA, whose menu has no such row but whose picture can be covered too. Main thread.
 */
final class EyeCard {
    /** A vendor that has not answered by then: the card says that it waits. */
    static final long WAIT_MS = 700;

    private final Context c;
    private final Ask ask;
    private final Mt9681EyeRows eye;
    private final Executor hal, main;
    private final Consumer<String> written;
    private final Runnable close;
    private final Runnable waits = this::waiting;
    /** A call to the vendor is on its way. */
    private boolean calling;

    /** {@code written}: hears a value that the vendor took; {@code close}: takes the window away. */
    EyeCard(Ask ask, Mt9681EyeRows eye, Executor hal, Executor main, Consumer<String> written, Runnable close) {
        this.c = ask.getContext();
        this.ask = ask;
        this.eye = eye;
        this.hal = hal;
        this.main = main;
        this.written = written;
        this.close = close;
    }

    void open() {
        call(() -> {
            Boolean on = eye.switchNow();
            String value = on == null ? null : eye.valueNow(on);
            return () -> show(on, value);
        });
    }

    private interface Call { Runnable run(); }

    /** {@code job} on the HAL thread, then what it answers with here. */
    private void call(Call job) {
        calling = true;
        ask.postDelayed(waits, WAIT_MS);
        hal.execute(() -> {
            Runnable then = job.run();
            main.execute(() -> {
                calling = false;
                ask.removeCallbacks(waits);
                then.run();
            });
        });
    }

    private void waiting() { ask.progress(c.getText(R.string.lumen_eye_protection), c.getText(R.string.lumen_close), close); }

    /** {@code on}: the switch, null when the vendor did not answer; {@code value}: the row's value, null for a mode nobody knows. */
    private void show(Boolean on, String value) {
        Log.i(Unit.TAG, "eye card: " + (on == null ? "not read" : on ? "on, " + value : "off"));
        if (on == null) {
            TvFocus.toast(c, c.getString(R.string.lumen_eye_protection) + ": " + c.getString(R.string.eye_unknown), true);
            close.run();
            return;
        }
        List<String> values = eye.values();
        if (values.size() == 2) {
            pick(on, on ? EYE_OFF : EYE_ON);
            return;
        }
        CharSequence title = c.getText(R.string.lumen_eye_protection);
        CharSequence[] names = new CharSequence[values.size()];
        for (int i = 0; i < names.length; i++) names[i] = name(values.get(i));
        ask.whenClosed(() -> main.execute(() -> { if (!ask.shown() && !calling) close.run(); }));      // Close or BACK
        ask.choose(value == null ? title : title + ": " + name(value), names, c.getText(R.string.lumen_close), i -> {
            if (!values.get(i).equals(value)) pick(on, values.get(i));
        });
    }

    private CharSequence name(String value) {
        return c.getText(EYE_OFF.equals(value) ? R.string.lumen_off : EYE_ON.equals(value) ? R.string.lumen_on
                : EYE_FOLLOW.equals(value) ? R.string.lumen_m_eye_follow : R.string.lumen_m_eye_rest);
    }

    /** The question of {@code value} where stock asks one. A No to Turn on sends off once more, as stock does. */
    private void pick(boolean on, String value) {
        Confirm q = Mt9681Features.question(FeatureId.EYE, value, on, null, null);
        if (q == null) {
            write(value);
            return;
        }
        ask.question(named(q.title), named(q.message), named(q.ok), c.getText(R.string.lumen_cancel), true, yes -> {
            Log.i(Unit.TAG, "eye card: " + value + (yes ? "" : " not") + " confirmed");
            if (yes) write(value);
            else if (on) close.run();
            else write(EYE_OFF);
        });
    }

    private CharSequence named(String res) { return c.getText(c.getResources().getIdentifier(res, "string", c.getPackageName())); }

    private void write(String value) {
        call(() -> {
            boolean ok = false;
            try {
                ok = eye.write(value);
            } catch (Exception e) {
                Log.w(Unit.TAG, "eye card: " + value + ": " + e);
            }
            boolean taken = ok;
            return () -> {
                if (taken) written.accept(value);
                else TvFocus.toast(c, R.string.toast_failed, true);
                close.run();
            };
        });
    }
}
