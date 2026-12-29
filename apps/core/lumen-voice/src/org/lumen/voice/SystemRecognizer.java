// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognitionService;
import android.speech.RecognitionSupport;
import android.speech.RecognitionSupportCallback;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * The speech recogniser of the projector under a {@link SpeechTurn}: which one, the microphone permission of this app,
 * Android's calls and what they answer. It listens only between {@link #listen} and the end of the turn, and no line of
 * the log has the words that were said. Main thread.
 */
public final class SystemRecognizer implements SpeechTurn.Recognizer, RecognitionListener {
    private static final String TAG = "LumenSpeech";

    private final Context app;
    /** RecognizerIntent.LANGUAGE_MODEL_*: commands are free speech, a search is a web search. */
    private final String model;
    /** Words that are likely, for a recogniser that is better with them. */
    private final ArrayList<String> hints;
    private SpeechTurn turn;
    private SpeechRecognizer rec;
    /** The recogniser {@link #rec} is bound to. */
    private ComponentName bound;

    private SystemRecognizer(Context c, String model, List<String> hints) {
        this.hints = new ArrayList<>(hints);
        app = c.getApplicationContext();
        this.model = model;
    }

    /** A turn over the recogniser of this projector. */
    public static SpeechTurn turn(Context c, String model, SpeechTurn.Listener listener) { return turn(c, model, List.of(), listener); }

    /** The same with words that are likely to be said. Only the recogniser of Lumen gets them: another one hears as it always did. */
    static SpeechTurn turn(Context c, String model, List<String> hints, SpeechTurn.Listener listener) {
        SystemRecognizer r = new SystemRecognizer(c, model, hints);
        r.turn = new SpeechTurn(r, new MainClock(), listener);
        return r.turn;
    }

    /**
     * There is a speech recogniser (Lumen OS without Google has none until the user installs one). A cheap query, asked
     * at every press, so one that is installed later works at once.
     */
    public static boolean available(Context c) { return choice(c) != null; }

    /** RECORD_AUDIO, which the recogniser asks of its caller; this app grants it to itself (GRANT_RUNTIME_PERMISSIONS). */
    public static boolean permission(Context c) {
        if (granted(c)) return true;
        try {
            c.getPackageManager().grantRuntimePermission(c.getPackageName(), Manifest.permission.RECORD_AUDIO, Process.myUserHandle());
            Log.i(TAG, "RECORD_AUDIO granted to ourselves");
        } catch (Throwable t) {
            Log.w(TAG, "RECORD_AUDIO: " + t);
        }
        return granted(c);
    }

    private static boolean granted(Context c) {
        return c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    /** The recogniser to use now ({@link SpeechTurn#recognizer}), null without one. */
    private static ComponentName choice(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            String s = Settings.Secure.getString(c.getContentResolver(), "voice_recognition_service");
            ComponentName named = s == null ? null : ComponentName.unflattenFromString(s);
            List<String> there = new ArrayList<>();
            if (named != null && exists(pm, named)) there.add(named.flattenToString());
            for (ResolveInfo r : pm.queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0)) {
                there.add(new ComponentName(r.serviceInfo.packageName, r.serviceInfo.name).flattenToString());
            }
            String use = SpeechTurn.recognizer(named == null ? null : named.flattenToString(), there);
            if (use == null) return null;
            ComponentName service = ComponentName.unflattenFromString(use);
            if (!service.equals(named)) name(c, named, service);
            return service;
        } catch (RuntimeException e) {
            Log.w(TAG, "recogniser: " + e);
            return null;
        }
    }

    /**
     * The keyboard and other apps ask Android for the recogniser that this setting names, and on an image without Google it is empty. So the one of Lumen
     * is named there, and it leaves the place to another one that somebody installs. What names anything else is not ours to change.
     */
    private static void name(Context c, ComponentName named, ComponentName use) {
        boolean ours = named == null ? use.flattenToString().startsWith(SpeechTurn.OWN) : named.flattenToString().startsWith(SpeechTurn.OWN);
        if (!ours || c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) return;
        Settings.Secure.putString(c.getContentResolver(), "voice_recognition_service", use.flattenToString());
        Log.i(TAG, "recogniser of the system: " + use.flattenToShortString());
    }

    private static boolean exists(PackageManager pm, ComponentName service) {
        try {
            pm.getServiceInfo(service, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ SpeechTurn.Recognizer

    private SpeechRecognizer open() {
        ComponentName use = choice(app);
        if (use == null) throw new IllegalStateException("no speech recogniser");
        if (rec != null && !use.equals(bound)) close();
        if (rec == null) {
            rec = SpeechRecognizer.createSpeechRecognizer(app, use);
            rec.setRecognitionListener(this);
            bound = use;
        }
        return rec;
    }

    @Override public void listen(String language, boolean offline, int silenceMs) {
        boolean used = rec != null;
        SpeechRecognizer r = open();
        if (used) r.cancel();
        r.startListening(intent(language, offline).putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, silenceMs));
        Log.i(TAG, "listening (" + language + (offline ? "" : ", online") + ") through " + bound.flattenToShortString());
    }

    private Intent intent(String language, boolean offline) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, model)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offline)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.getPackageName())
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        if (!hints.isEmpty() && own()) i.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, hints);
        return i;
    }

    @Override public void stop() {
        try {
            if (rec != null) rec.stopListening();
        } catch (RuntimeException e) {
            Log.w(TAG, "stop: " + e);
        }
    }

    @Override public void cancel() {
        try {
            if (rec != null) rec.cancel();
        } catch (RuntimeException e) {
            Log.w(TAG, "cancel: " + e);
        }
    }

    private boolean own() { return bound != null && bound.flattenToString().startsWith(SpeechTurn.OWN); }

    @Override public long answerMs() { return own() ? SpeechTurn.OWN_ANSWER_MS : SpeechTurn.ANSWER_MS; }

    @Override public void close() {
        SpeechRecognizer r = rec;
        rec = null;
        bound = null;
        try {
            if (r != null) r.destroy();
        } catch (RuntimeException e) {
            Log.w(TAG, "close: " + e);
        }
    }

    @Override public void askPack(String language) {
        try {
            open().checkRecognitionSupport(intent(language, true), app.getMainExecutor(), new RecognitionSupportCallback() {
                @Override public void onSupportResult(RecognitionSupport s) {
                    SpeechTurn.Pack p = SpeechTurn.pack(language, s.getInstalledOnDeviceLanguages(), s.getPendingOnDeviceLanguages(),
                            s.getOnlineLanguages(), s.getSupportedOnDeviceLanguages());
                    Log.i(TAG, "language pack " + language + ": " + p);
                    turn.pack(language, p);
                }

                @Override public void onError(int error) {
                    Log.i(TAG, "language pack " + language + ": error " + error);
                    turn.pack(language, SpeechTurn.Pack.UNKNOWN);
                }
            });
        } catch (RuntimeException e) {
            Log.w(TAG, "language pack: " + e);
            turn.pack(language, SpeechTurn.Pack.UNKNOWN);
        }
    }

    /**
     * Google's recogniser has a screen that asks before the download (DOWNLOAD_LANGUAGE); its own triggerModelDownload
     * opens the same screen from the background, which Android blocks, so it is opened here.
     */
    @Override public boolean getPack(String language) {
        try {
            SpeechRecognizer r = open();
            Intent ask = new Intent("com.google.recognition.action.DOWNLOAD_LANGUAGE").setPackage(bound.getPackageName())
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (ask.resolveActivity(app.getPackageManager()) != null) {
                app.startActivity(ask);
                Log.i(TAG, "language pack " + language + ": its screen is open");
                return true;
            }
            r.triggerModelDownload(intent(language, true));
            Log.i(TAG, "language pack " + language + ": download asked for");
        } catch (RuntimeException e) {
            Log.w(TAG, "language pack: " + e);
        }
        return false;
    }

    // ------------------------------------------------------------------ RecognitionListener

    @Override public void onReadyForSpeech(Bundle params) { }

    @Override public void onBeginningOfSpeech() { }

    @Override public void onRmsChanged(float rmsDb) { turn.level(rmsDb); }

    @Override public void onBufferReceived(byte[] buffer) { }

    @Override public void onEndOfSpeech() { }

    @Override public void onEvent(int type, Bundle params) { }

    @Override public void onPartialResults(Bundle b) { turn.partial(text(b)); }

    @Override public void onResults(Bundle b) {
        String said = text(b);
        Log.i(TAG, "heard " + (said == null ? 0 : said.length()) + " letters");
        turn.heard(said);
    }

    @Override public void onError(int error) {
        SpeechTurn.End why = end(error);
        Log.i(TAG, "error " + error + " " + why);
        turn.failed(why);
    }

    private static String text(Bundle b) {
        if (b == null) return null;
        List<String> results = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        List<Object> rest = new ArrayList<>();
        if (SpeechTurn.text(results, rest) == null) {                 // only then: a value of the vendor's own class cannot be read
            for (String k : b.keySet()) {
                try {
                    rest.add(b.get(k));
                } catch (RuntimeException e) {
                    Log.d(TAG, "answer " + k + ": " + e);
                }
            }
        }
        return SpeechTurn.text(results, rest);
    }

    private static SpeechTurn.End end(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH: case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: return SpeechTurn.End.SILENCE;
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE: case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED: return SpeechTurn.End.LANGUAGE;
            case SpeechRecognizer.ERROR_NETWORK: case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: case SpeechRecognizer.ERROR_SERVER: return SpeechTurn.End.NETWORK;
            case SpeechRecognizer.ERROR_SERVER_DISCONNECTED: case SpeechRecognizer.ERROR_CLIENT: return SpeechTurn.End.GONE;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: return SpeechTurn.End.PERMISSION;
            default: return SpeechTurn.End.OTHER;
        }
    }

    /** The main thread; an error in a turn is logged, never the end of the process. */
    private static final class MainClock implements SpeechTurn.Clock {
        private final Handler main = new Handler(Looper.getMainLooper());

        @Override public long now() { return SystemClock.uptimeMillis(); }

        @Override public void after(long ms, Runnable r) { main.postDelayed(guard(r), r, ms); }

        @Override public void drop(Runnable r) { main.removeCallbacksAndMessages(r); }

        private static Runnable guard(Runnable r) {
            return () -> {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    Log.e(TAG, "turn", e);
                }
            };
        }
    }
}
