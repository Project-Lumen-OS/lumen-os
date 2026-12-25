// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.search;

import android.content.Context;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.util.Log;

import org.lumen.home.App;
import org.lumen.home.Prefs;
import org.lumen.voice.SpeechTurn;
import org.lumen.voice.SystemRecognizer;

import java.util.Locale;

/**
 * The voice of the search: a turn of speaking (apps/core/lumen-voice SpeechTurn, the same as the voice assistant's), and
 * what the search remembers of its failures. Only what stays so (RECORD_AUDIO not grantable, a language that is not
 * supported even online) is remembered for 24 h, so the next mic press goes straight to the keyboard; a recogniser that
 * may not listen or does not start for {@value #SHORT_FAIL_MEMORY_MS} ms. Anything else (its process died, no network, a
 * missing language pack, no recogniser yet) counts for this press only.
 */
final class VoiceInput implements SpeechTurn.Listener {
    interface Listener {
        void onListening();

        void onRms(float rmsDb);

        void onPartial(String text);

        void onFinal(String text);

        void onFailed(boolean remembered);

        /** The language needs a pack, which was asked for; {@code question}: the recogniser asks about it on screen now. */
        void onPack(boolean question);

        void onEnd();
    }

    private static final long FAIL_MEMORY_MS = 24L * 3600_000L;
    static final long SHORT_FAIL_MEMORY_MS = 5L * 60_000L;
    private static final long NO_MEMORY = 0;
    private final Context mCtx;
    private final Listener mL;
    private final SpeechTurn mTurn;

    VoiceInput(Context c, Listener l) {
        mCtx = c;
        mL = l;
        mTurn = SystemRecognizer.turn(c, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH, this);
    }

    /** Is there a speech recogniser at all: asked at every search start. */
    static boolean available(Context c) {
        return SystemRecognizer.available(c);
    }

    static boolean recentlyFailed() {
        return System.currentTimeMillis() < App.get().prefs().lng(Prefs.K_VOICE_FAIL_UNTIL, 0);
    }

    boolean active() {
        return mTurn.active();
    }

    /** @param keyDownUptime uptime of the mic key DOWN, which ends the turn when it goes up, or 0: a silence ends it */
    void start(long keyDownUptime) {
        if (!SystemRecognizer.available(mCtx)) {
            fail("no recognizer", NO_MEMORY);                          // one that is installed later works at the next press
            return;
        }
        if (!SystemRecognizer.permission(mCtx)) {
            fail("no RECORD_AUDIO", FAIL_MEMORY_MS);
            return;
        }
        Log.i(App.TAG, "voice start dt=" + (keyDownUptime > 0 ? SystemClock.uptimeMillis() - keyDownUptime : -1));
        mTurn.start(Locale.getDefault().toLanguageTag(), keyDownUptime > 0);
    }

    /** MIC_UP: the user released the key. */
    void stop() {
        mTurn.release();
    }

    void cancel() {
        mTurn.cancel();
    }

    void destroy() {
        mTurn.close();
    }

    /** @param memoryMs how long the next mic presses skip voice (0 = this press only) */
    private void fail(String why, long memoryMs) {
        Log.w(App.TAG, "voice failed: " + why + (memoryMs > 0 ? " (voice off for " + memoryMs / 60_000 + " min)" : " (this press only)"));
        if (memoryMs > 0) App.get().prefs().putLong(Prefs.K_VOICE_FAIL_UNTIL, System.currentTimeMillis() + memoryMs);
        mL.onFailed(memoryMs > 0);
    }

    // ------------------------------------------------------------------ SpeechTurn.Listener

    @Override
    public void onListening() {
        mL.onListening();
    }

    @Override
    public void onLevel(float rmsDb) {
        mL.onRms(rmsDb);
    }

    @Override
    public void onPartial(String text) {
        mL.onPartial(text);
    }

    @Override
    public void onText(String text) {
        App.get().prefs().putLong(Prefs.K_VOICE_FAIL_UNTIL, 0);
        mL.onFinal(text);
    }

    @Override
    public void onEnd(SpeechTurn.End why) {
        switch (why) {
            case SILENCE:
                mL.onEnd();
                return;
            case LANGUAGE:
                SpeechTurn.Pack p = mTurn.pack();
                if (p == SpeechTurn.Pack.MISSING || p == SpeechTurn.Pack.PENDING) mL.onPack(mTurn.getPack());
                else fail("language", FAIL_MEMORY_MS);
                return;
            case PERMISSION:
            case START:
                fail(why.name(), SHORT_FAIL_MEMORY_MS);
                return;
            default:
                fail(why.name(), NO_MEMORY);
        }
    }
}
