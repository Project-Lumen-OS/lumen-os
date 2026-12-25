// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.lumen.ui.page.Ask;
import org.lumen.ui.page.AskWindow;

/**
 * What the receiver asks over any app: "X wants to show its screen" with Allow and Decline, and the PIN to type on the
 * phone. The card and its window are the shared ones ({@link AskWindow}); here are the time limits and the one answer that
 * every question gets. Main thread only.
 */
final class PromptOverlay {
    interface Answer {
        void onAnswer(boolean allow);
    }

    static final long ASK_TIMEOUT_MS = 30_000;
    static final long PIN_TIMEOUT_MS = 90_000;
    private static final String WINDOW = "LumenMiracastPrompt";

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Ask shown;
    private Answer pending;
    private String lastHow = "";

    PromptOverlay(Context ctx) {
        this.ctx = ctx;
    }

    boolean asking() {
        return pending != null;
    }

    /** How the last question ended: answered, no answer in time, replaced, card not shown (for the diagnostics). */
    String lastHow() {
        return lastHow;
    }

    void ask(String who, Answer answer) {
        hide();
        pending = answer;
        Ask card = AskWindow.card(ctx);
        card.question(ctx.getString(R.string.prompt_title, who), ctx.getText(R.string.prompt_hint), ctx.getText(R.string.prompt_allow),
                ctx.getText(R.string.prompt_decline), false, allow -> finish(allow, "answered"));
        // a card that could not be shown: answer now instead of leaving the sender waiting
        if (show(card, true)) main.postDelayed(() -> finish(false, "no answer in " + ASK_TIMEOUT_MS / 1000 + " s"), ASK_TIMEOUT_MS);
        else finish(false, "card not shown");
    }

    void showPin(String who, String pin) {
        hide();
        Ask card = AskWindow.card(ctx);
        card.code(ctx.getString(R.string.pin_title, who), pin == null ? "" : pin);
        if (show(card, false)) main.postDelayed(this::hide, PIN_TIMEOUT_MS);
    }

    void hide() {
        finish(false, "replaced");
    }

    private boolean show(Ask card, boolean keys) {
        boolean up = AskWindow.show(card, WINDOW, keys);
        shown = up ? card : null;
        return up;
    }

    /** Takes the card away and gives the open question, if there is one, its answer. */
    private void finish(boolean allow, String how) {
        main.removeCallbacksAndMessages(null);
        Ask card = shown;
        shown = null;
        if (card != null) card.hide();
        Answer a = pending;
        pending = null;
        if (a == null) return;
        lastHow = how;
        a.onAnswer(allow);
    }
}
