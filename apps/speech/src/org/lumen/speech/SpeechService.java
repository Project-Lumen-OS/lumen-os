// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import android.Manifest;
import android.app.ActivityManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.ContextParams;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.speech.RecognitionService;
import android.speech.RecognitionSupport;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Android's door to the recogniser of Lumen. A turn has two threads: one reads the microphone from the first moment, the other one brings the engine
 * into memory, if it is not there, and hears what has come meanwhile. So the first words are not lost, their text only comes later. The
 * engine stays for a while after a turn. No word that was said is stored or written into the log.
 */
public final class SpeechService extends RecognitionService {
    private static final String TAG = "LumenSpeech";
    /** Without a word from the caller a silence of this length ends the turn. */
    private static final int SILENCE_MS = 1_500;
    /** The longest turn, in tenths of a second. */
    private static final int LONGEST = 600;
    /** The engine stays so long after the last turn, shorter where the memory is small. */
    private static final long KEEP_MS = 5 * 60_000L, KEEP_SMALL_MS = 60_000L;
    private static final long SMALL_MEMORY = 2L << 30;
    private static final float[] END = new float[0];

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Everything that touches the engine. */
    private final ExecutorService hearing = Executors.newSingleThreadExecutor(r -> new Thread(r, "speech-engine"));
    private final Runnable letGo = () -> hearing.execute(this::close);
    private Packs packs;
    /** Only on {@link #hearing}. */
    private Engine engine;
    /** The turn that runs. Main thread. */
    private Session session;

    @Override public void onCreate() {
        super.onCreate();
        packs = new Packs(root(this), new Net(this));
    }

    static File root(Context c) { return new File(c.getFilesDir(), "languages"); }

    static boolean mayListen(Context c) { return c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }

    @Override public void onDestroy() {
        if (session != null) session.cancelled = true;
        main.removeCallbacks(letGo);
        letGo.run();
        hearing.shutdown();
        super.onDestroy();
    }

    @Override public void onTrimMemory(int level) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW && session == null) letGo.run();
        super.onTrimMemory(level);
    }

    private void close() {
        if (engine != null) engine.close();
        engine = null;
    }

    private long keep() {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(m);
        return m.totalMem < SMALL_MEMORY ? KEEP_SMALL_MS : KEEP_MS;
    }

    // ------------------------------------------------------------------ RecognitionService, main thread

    @Override protected void onStartListening(Intent asked, Callback caller) {
        if (session != null) session.cancelled = true;
        Language l = Language.of(asked.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE));
        int error = l == null ? SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED : !packs.ready(l.pack) ? SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                : !mayListen(this) ? SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS : 0;
        if (error != 0) {
            Log.i(TAG, "no turn: error " + error);
            tell(() -> caller.error(error));
            return;
        }
        main.removeCallbacks(letGo);
        session = new Session(l, asked, caller);
        session.start();
    }

    @Override protected void onStopListening(Callback caller) { if (session != null) session.stopped = true; }

    @Override protected void onCancel(Callback caller) {
        if (session != null) session.cancelled = true;
        over(session);
    }

    /** Which languages are here: the asked one is named as it was asked for, so whoever compares the names finds it. */
    @Override public void onCheckRecognitionSupport(Intent asked, SupportCallback caller) {
        RecognitionSupport.Builder b = new RecognitionSupport.Builder();
        String tag = asked.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE);
        for (Language l : Language.values()) {
            String name = l == Language.of(tag) && tag != null ? tag : l.code;
            if (packs.ready(l.pack) && mayListen(this)) b.addInstalledOnDeviceLanguage(name);
            else b.addSupportedOnDeviceLanguage(name);
        }
        caller.onSupportResult(b.build());
    }

    /** The turn {@code s} has ended: the engine stays a little longer. */
    private void over(Session s) {
        if (s == null || session != s) return;
        session = null;
        main.removeCallbacks(letGo);
        main.postDelayed(letGo, keep());
    }

    private interface Call { void run() throws RemoteException; }

    private static void tell(Call c) {
        try {
            c.run();
        } catch (RemoteException e) {
            Log.i(TAG, "the caller is gone");
        }
    }

    // ------------------------------------------------------------------ one turn

    private final class Session implements Turn.Listener {
        private final Language language;
        private final Callback caller;
        private final int silence;
        private final boolean partials;
        private final String hints;
        private final Context asked;
        private final BlockingQueue<float[]> sound = new ArrayBlockingQueue<>(LONGEST + 1);
        volatile boolean stopped, cancelled;

        Session(Language language, Intent i, Callback caller) {
            this.language = language;
            this.caller = caller;
            silence = i.getIntExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS);
            partials = i.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            hints = Hints.of(i.getStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS), language);
            asked = createContext(new ContextParams.Builder().setNextAttributionSource(caller.getCallingAttributionSource()).build());
        }

        void start() {
            new Thread(this::listen, "speech-microphone").start();
            hearing.execute(this::hear);
        }

        private void listen() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
            try (Microphone m = new Microphone(asked)) {
                if (!cancelled) tell(() -> caller.readyForSpeech(new Bundle()));
                for (int n = 0; n < LONGEST && !stopped && !cancelled; n++) {
                    float[] s = m.read();
                    if (s == null) break;
                    sound.add(s);
                }
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "microphone: " + e);
                fail(SpeechRecognizer.ERROR_AUDIO);
            } finally {
                sound.add(END);
            }
        }

        private void hear() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY);
            try {
                if (engine == null || engine.language != language) {
                    close();
                    long t = System.nanoTime();
                    engine = new Engine(language, packs.directory(language.pack));
                    Log.i(TAG, "engine " + language.code + " in " + (System.nanoTime() - t) / 1_000_000 + " ms");
                }
                if (!cancelled) turn();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "turn: " + e);
                close();
                fail(SpeechRecognizer.ERROR_CLIENT);
            } finally {
                stopped = true;
                main.post(() -> over(this));
            }
        }

        private void turn() throws InterruptedException {
            try (Engine.Hearing h = engine.new Hearing(hints)) {
                Turn t = new Turn(h, language.capitals, silence, this);
                for (float[] s; (s = sound.take()) != END && !cancelled; ) if (!t.sound(s)) break;
                stopped = true;
                if (cancelled) return;
                tell(caller::endOfSpeech);
                String said = t.end();
                if (cancelled) return;
                Log.i(TAG, "heard " + said.length() + " letters");
                if (said.isEmpty()) tell(() -> caller.error(SpeechRecognizer.ERROR_NO_MATCH));
                else tell(() -> caller.results(words(said)));
            }
        }

        private void fail(int error) {
            if (cancelled) return;
            cancelled = true;
            tell(() -> caller.error(error));
        }

        private Bundle words(String said) {
            Bundle b = new Bundle();
            b.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, new ArrayList<>(List.of(said)));
            return b;
        }

        @Override public void onLevel(float db) { if (!cancelled) tell(() -> caller.rmsChanged(db)); }

        @Override public void onSpeech() { if (!cancelled) tell(caller::beginningOfSpeech); }

        @Override public void onPartial(String text) { if (partials && !cancelled) tell(() -> caller.partialResults(words(text))); }
    }
}
