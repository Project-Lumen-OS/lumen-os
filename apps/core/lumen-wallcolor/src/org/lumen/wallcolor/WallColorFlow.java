// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.wallcolor;

/**
 * The stock wall colour adaptation as one state machine on the main thread (stock newsettings BrightnessViewModel
 * brightnessWallColorCalibration, SystemUI WallColorCore + OverWindowV2, FocusUIV2 screen on/off and HOME):
 * <ol>
 * <li>the menu card: Start = setAEOnOff(false), then startAutoColor(); Reset = setAutoColorDefault();</li>
 * <li>event 11001 show / show_detect: the pattern (already up: only its opacity); close: the pattern fades (100 ms
 * later when the result bar is already up);</li>
 * <li>result true code 0: the bar, focus on the matched colour; focusing a choice applies it at once (matched =
 * setAutoColorCalibration, original = setAutoColorDefault), OK closes the bar with the focused one kept;</li>
 * <li>BACK on the bar asks to keep the result (matched or original); HOME, screen off and screen on keep the matched
 * colour and close everything;</li>
 * <li>result false: the stock text of the code (code 100 closes everything); true with code 1 or 100: nothing.</li>
 * </ol>
 * The card of the stock is a dialog over its settings, which are still there when it closes. Lumen closes its menu before the card, so the
 * flow has the way back to the row: BACK, Reset and a start that came to nothing lead there.
 *
 * <p>The vendor answers a start with yes and then drops it without a word while another of its processes runs: autofocus, auto keystone, the
 * zoom, a person in the beam (libxgimi AC_SwitchColorPoint::startAutoColor, on_ac_notify). One that it does not drop shows the pattern within
 * milliseconds, before it opens the camera. So a start without the pattern after {@link #SILENCE_MS} is sent again, {@link #STARTS} in all,
 * which does no harm to one that runs: the vendor refuses the second then, and that refusal says nothing to the user. A note says that the projector works meanwhile, and when nothing came
 * the user reads that. The stock leaves him with its settings then, and Lumen left him with an empty screen.
 * No other vendor call is ever made (WallColorStep).
 */
public final class WallColorFlow {
    /** Stock WallColorCore.core close: the pattern waits 100 ms when the result window is already up. */
    public static final long CLOSE_AFTER_RESULT_MS = 100;
    /** So long a start may be without the pattern (read on a Z9X: 3 ms), and so many starts are sent. */
    static final long SILENCE_MS = 3_000;
    static final int STARTS = 5;
    /** Stock result codes: 0 matched, 1 nothing to adapt, 100 ended by standby, or in a run together with auto keystone. */
    static final int CODE_MATCHED = 0, CODE_NOT_NEEDED = 1, CODE_MUTEX = 100;

    /** Posts work to the main thread later. */
    public interface Delay {
        void post(Runnable r, long ms);
    }

    private final WallColorHal hal;
    private final WallColorView view;
    private final Delay delay;
    private boolean intro, waiting, pattern, result, saveAsk, screenOn = true;
    /** The start that the user asked for last, by its number: the silence of an earlier one says nothing. */
    private int asked;
    /** The menu with the row that opened the card, null when there is none to go back to. */
    private Runnable menu;

    public WallColorFlow(WallColorHal hal, WallColorView view, Delay delay) {
        this.hal = hal;
        this.view = view;
        this.delay = delay;
    }

    /** The menu row: the card with Start and Reset. {@code menu} shows that row again. */
    public void open(Runnable menu) {
        heard();                                // whoever opens the card again does not wait for the start before
        this.menu = menu;
        intro = true;
        view.showIntro();
    }

    /** Start on the card: auto exposure off, then the vendor's start (stock order, the AE answer is not judged). */
    public void start() {
        closeIntro();
        int mine = ++asked;
        waiting = true;
        view.showWaiting();
        hal.call(WallColorStep.AE_OFF, aeOk -> { });     // the adapters send one call after the other, so nobody waits for this answer
        send(mine, STARTS);
    }

    /** One start of the {@code left} that the press number {@code mine} has. */
    private void send(int mine, int left) {
        if (!waiting || mine != asked) return;
        delay.post(() -> {
            if (!waiting || mine != asked) return;
            if (left > 1) send(mine, left - 1);
            else fail(WallColorMessage.NO_ANSWER);
        }, SILENCE_MS);
        hal.call(WallColorStep.START, started -> {
            if (!started && left == STARTS && waiting && mine == asked) fail(WallColorMessage.NOT_STARTED);
        });
    }

    /** The start came to nothing: the user reads why, over the row that he came from. */
    private void fail(WallColorMessage why) {
        boolean before = waiting;             // once the pattern was there, the menu is long gone, as in the stock
        heard();
        if (before) toMenu();
        view.toast(why);                        // a window too on some projectors: the later one lies above
    }

    /** The vendor has answered, or nobody waits for it any more. */
    private void heard() {
        if (!waiting) return;
        waiting = false;
        view.hideWaiting();
    }

    private void toMenu() {
        Runnable to = menu;
        menu = null;
        if (to != null) to.run();
    }

    /** Reset on the card: back to the original colour. */
    public void reset() {
        closeIntro();
        hal.call(WallColorStep.USE_ORIGINAL, ok -> { });
        toMenu();
    }

    /** BACK on the card. */
    public void back() {
        closeIntro();
        toMenu();
    }

    public void onEvent(WallColorEvent e) {
        if (e == null) return;
        switch (e.cmd) {
            case WallColorEvent.SHOW:
            case WallColorEvent.SHOW_DETECT:
                heard();
                view.closeSystemDialogs();
                if (pattern) {
                    view.patternAlpha(e.alpha());
                } else {
                    pattern = true;
                    view.showPattern(e.alpha());
                }
                return;
            case WallColorEvent.CLOSE:
                if (!pattern) return;
                pattern = false;
                if (result || saveAsk) delay.post(() -> view.closePattern(true), CLOSE_AFTER_RESULT_MS);
                else view.closePattern(true);
                return;
            case WallColorEvent.RESULT:
                onResult(e);
                return;
            default:
        }
    }

    private void onResult(WallColorEvent e) {
        if (!e.status) {
            if (e.code != CODE_MUTEX) {
                fail(WallColorMessage.failure(e.code));
                return;
            }
            cancelAll();
            if (waiting) fail(WallColorMessage.NOT_STARTED);
            return;
        }
        if (e.code == CODE_NOT_NEEDED || e.code == CODE_MUTEX) {
            if (waiting) fail(WallColorMessage.NOT_STARTED);
            return;
        }
        if (e.code != CODE_MATCHED) {
            fail(WallColorMessage.OUT_OF_RANGE);
            return;
        }
        heard();
        view.closeSystemDialogs();
        if (!screenOn || result) return;
        result = true;
        view.showResult();
    }

    /** The matched colour got the focus on the bar (also when the bar opens). */
    public void focusMatched() {
        if (result) hal.call(WallColorStep.USE_MATCHED, ok -> { });
    }

    /** The original colour got the focus on the bar. */
    public void focusOriginal() {
        if (result) hal.call(WallColorStep.USE_ORIGINAL, ok -> { });
    }

    /** OK on the bar: it closes, the focused colour stays. */
    public void choose() {
        closeResult();
    }

    /** BACK on the bar: the save question. */
    public void backOnResult() {
        if (!result || saveAsk) return;
        saveAsk = true;
        view.showSaveAsk();
    }

    /** The answer of the save question: true = matched colour, false = original. */
    public void save(boolean matched) {
        closeResult();
        hal.call(matched ? WallColorStep.USE_MATCHED : WallColorStep.USE_ORIGINAL, ok -> { });
    }

    /** BACK on the save question: back to the bar. */
    public void backOnSaveAsk() {
        if (!saveAsk) return;
        saveAsk = false;
        view.hideSaveAsk();
    }

    /** HOME closes the card, and while the bar or the question is up the matched colour stays (stock dialogCancel(homekey)). */
    public void home() {
        menu = null;
        heard();                                // no pattern over what the user goes to
        closeIntro();
        if (!result && !saveAsk) return;
        closeResult();
        hal.call(WallColorStep.USE_MATCHED, ok -> { });
    }

    /** Screen off (standby): everything closes (stock strScreenOff), the bar never opens while it is off. */
    public void screenOff() {
        screenOn = false;
        menu = null;
        heard();
        cancelAll();
    }

    public void screenOn() {
        screenOn = true;
        cancelAll();
    }

    /** Stock cancelMutex: the pattern at once, the bar; an open save question keeps the matched colour. */
    private void cancelAll() {
        if (pattern) {
            pattern = false;
            view.closePattern(false);
        }
        boolean asked = saveAsk;
        closeResult();
        if (asked) hal.call(WallColorStep.USE_MATCHED, ok -> { });
    }

    private void closeIntro() {
        if (!intro) return;
        intro = false;
        view.hideIntro();
    }

    private void closeResult() {
        if (saveAsk) {
            saveAsk = false;
            view.hideSaveAsk();
        }
        if (result) {
            result = false;
            view.hideResult();
        }
    }
}
