// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.os.SystemClock;
import android.speech.tts.TextToSpeech;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * The assistant's voice: Gemini only speaks, the commands stay on the projector. Only the
 * reply text the projector already chose ("Opening YouTube", "It is 2:20") is spoken:
 * <ul>
 * <li>with the user's Gemini API key (Projector settings > Assistant): Gemini's speech model, a natural voice. The
 *     audio (24 kHz 16-bit mono PCM) is cached by text and voice, so a phrase said before plays at once and needs
 *     no network; nothing but the reply text is sent;</li>
 * <li>otherwise, or when Gemini fails (no network, region, quota): the device's own text-to-speech engine.</li>
 * </ul>
 * Never throws. speak() from the main thread; the work runs on its own thread.
 */
public final class Speaker {
    private static final String TAG = "LumenVoice";
    static final String PREFS = "assistant";
    static final String K_KEY = "gemini_key";
    static final String K_VOICE = "gemini_voice";
    static final String K_SPEAK = "speak_replies";
    private static final String MODEL = "gemini-2.5-flash-preview-tts";
    public static final String DEFAULT_VOICE = "Kore";
    private static final int RATE = 24_000;
    private static final int TIMEOUT_MS = 10_000;
    /** A failed Gemini call is not retried for this long (region / quota / network): the device voice speaks. */
    private static final long BACKOFF_MS = 10 * 60_000L;
    /** elapsedRealtime, which no network sets and which goes on in a sleep; 0 = not blocked. */
    private static volatile long sGeminiBlockedUntil;
    private static volatile String sLastError;

    private static TextToSpeech sTts;
    private static boolean sTtsReady;
    /** The engine did not start or takes nothing any more: the next reply gets a new one. */
    private static boolean sTtsBroken;
    private static final OneTrack REPLY = new OneTrack(TAG, AudioAttributes.USAGE_ASSISTANT, AudioAttributes.CONTENT_TYPE_SPEECH, RATE);
    private static final Object LOCK = new Object();
    /** Counts what is to be said and what was stopped, under LOCK. A voice that comes from the network after the next press of the mic says nothing: the mic would hear it. */
    private static int sTurn;

    private Speaker() {}

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String key(Context c) {
        String k = prefs(c).getString(K_KEY, "");
        return k == null ? "" : k.trim();
    }

    public static void setKey(Context c, String k) {
        prefs(c).edit().putString(K_KEY, k == null ? "" : k.trim()).apply();
        sGeminiBlockedUntil = 0;
        sLastError = null;
    }

    public static boolean speakReplies(Context c) {
        return prefs(c).getBoolean(K_SPEAK, true);
    }

    public static void setSpeakReplies(Context c, boolean on) {
        prefs(c).edit().putBoolean(K_SPEAK, on).apply();
    }

    /** Why the last Gemini call failed ("region", "quota", "bad key", "network", ...), or null. */
    public static String lastError() {
        return sLastError;
    }

    /** Warms the device engine so the first fallback reply is not late. Main thread. */
    public static void prepare(Context c) {
        synchronized (LOCK) {
            if (sTts != null && !sTtsBroken) return;
            if (sTts != null) sTts.shutdown();
            sTts = null;
            sTtsReady = sTtsBroken = false;
            try {
                sTts = new TextToSpeech(c.getApplicationContext(), status -> {              // may come before the constructor is over
                    synchronized (LOCK) {
                        sTtsReady = status == TextToSpeech.SUCCESS;
                        sTtsBroken = !sTtsReady;
                    }
                    Log.i(TAG, "device voice " + (status == TextToSpeech.SUCCESS ? "ready" : "failed " + status));
                });
            } catch (Throwable t) {
                Log.w(TAG, "tts: " + t);
            }
        }
    }

    /** Stops whatever is being said (a new mic press). Any thread. */
    public static void stop() {
        synchronized (LOCK) {
            sTurn++;
            REPLY.drop();
            if (sTts != null) sTts.stop();                      // an engine that is gone answers with an error, it does not throw
        }
    }

    /** Says {@code text} in {@code locale} (the recognition language). */
    public static void speak(Context ctx, String text, Locale locale) {
        if (text == null || text.trim().isEmpty() || !speakReplies(ctx)) return;
        final Context c = ctx.getApplicationContext();
        prepare(c);
        final int turn;
        synchronized (LOCK) { turn = ++sTurn; }
        new Thread(() -> {
            byte[] pcm = null;
            String key = key(c);
            if (!key.isEmpty() && SystemClock.elapsedRealtime() >= sGeminiBlockedUntil) pcm = gemini(c, key, text);
            if (pcm != null && pcm.length > 0) play(pcm, turn);
            else device(text, locale, turn);
        }, "lumen-voice").start();
    }

    // ------------------------------------------------------------------ Gemini
    /** The phrase in the voice of the user's choice, null when it cannot be had. */
    private static byte[] gemini(Context c, String key, String text) {
        String voice = prefs(c).getString(K_VOICE, DEFAULT_VOICE);
        File cache = new File(c.getCacheDir(), "voice/" + sha(voice + "\n" + text) + ".pcm");
        if (cache.length() > 0) {
            try { return Files.readAllBytes(cache.toPath()); } catch (IOException e) { Log.w(TAG, "cached phrase: " + e); }     // asked again
        }
        byte[] pcm = ask(key, voice, text);
        if (pcm != null) keep(cache, pcm);
        return pcm;
    }

    private static byte[] ask(String key, String voice, String text) {
        HttpURLConnection con = null;
        try {
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject().put("parts",
                            new JSONArray().put(new JSONObject().put("text", text)))))
                    .put("generationConfig", new JSONObject()
                            .put("responseModalities", new JSONArray().put("AUDIO"))
                            .put("speechConfig", new JSONObject().put("voiceConfig", new JSONObject()
                                    .put("prebuiltVoiceConfig", new JSONObject().put("voiceName", voice)))));
            con = (HttpURLConnection) new URL("https://generativelanguage.googleapis.com/v1beta/models/" + MODEL
                    + ":generateContent").openConnection();
            con.setConnectTimeout(TIMEOUT_MS);
            con.setReadTimeout(TIMEOUT_MS);
            con.setRequestMethod("POST");
            con.setDoOutput(true);
            con.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            con.setRequestProperty("x-goog-api-key", key);
            try (OutputStream o = con.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            int code = con.getResponseCode();
            String s;
            try (InputStream in = code >= 400 ? con.getErrorStream() : con.getInputStream()) {
                s = in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            if (code >= 400) {
                refused(code, s);
                return null;
            }
            JSONObject part = new JSONObject(s).getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                    .getJSONArray("parts").getJSONObject(0);
            byte[] pcm = Base64.decode(part.getJSONObject("inlineData").getString("data"), Base64.DEFAULT);
            sLastError = null;
            Log.i(TAG, "gemini voice " + voice + ": " + pcm.length + " bytes");
            return pcm;
        } catch (Throwable t) {
            sLastError = "network";
            sGeminiBlockedUntil = SystemClock.elapsedRealtime() + 60_000L;
            Log.w(TAG, "gemini: " + t);
            return null;
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static void refused(int code, String answer) {
        String msg = answer;
        try { msg = new JSONObject(answer).getJSONObject("error").optString("message", answer); } catch (JSONException e) { /* no JSON: the text itself is the message */ }
        String low = msg.toLowerCase(Locale.ROOT);
        sLastError = code == 429 ? "quota" : low.contains("location") ? "region" : low.contains("api key") ? "bad key" : "HTTP " + code;
        sGeminiBlockedUntil = SystemClock.elapsedRealtime() + BACKOFF_MS;
        Log.w(TAG, "gemini " + code + " (" + sLastError + "): " + msg);
    }

    private static void keep(File cache, byte[] pcm) {
        File half = new File(cache.getPath() + ".half");             // must not be the phrase from then on
        try {
            Files.createDirectories(cache.getParentFile().toPath());
            Files.write(half.toPath(), pcm);
            if (!half.renameTo(cache)) half.delete();
        } catch (IOException e) {
            Log.w(TAG, "phrase not cached: " + e);
        }
    }

    private static void play(byte[] pcm, int turn) {
        synchronized (LOCK) {
            if (turn == sTurn) REPLY.play(pcm);
        }
    }

    // ------------------------------------------------------------------ the device's own voice
    private static void device(String text, Locale locale, int turn) {
        synchronized (LOCK) {
            if (turn != sTurn) return;
            if (sTts == null || !sTtsReady) { Log.i(TAG, "no device voice: not said"); return; }
            try {
                if (locale != null) {
                    sTts.setLanguage(locale);
                    android.speech.tts.Voice v = bestVoice(locale);
                    if (v != null) sTts.setVoice(v);
                }
                sTts.setSpeechRate(1.0f);
                sTts.setPitch(1.0f);
                sTtsBroken = sTts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lumen") != TextToSpeech.SUCCESS;
                if (sTtsBroken) Log.w(TAG, "device voice: not said, a new engine next time");
            } catch (RuntimeException t) {
                sTtsBroken = true;
                Log.w(TAG, "device voice: " + t);
            }
        }
    }

    /**
     * The most natural installed voice of the language: the highest quality first, then one that needs no network
     * (the reply must not wait), then a stable name order so the same voice speaks every time.
     */
    private static android.speech.tts.Voice bestVoice(Locale locale) {
        android.speech.tts.Voice best = null;
        try {
            for (android.speech.tts.Voice v : sTts.getVoices()) {
                if (v.getLocale() == null || !v.getLocale().getLanguage().equals(locale.getLanguage())) continue;
                if (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                if (best == null || score(v) > score(best) || (score(v) == score(best) && v.getName().compareTo(best.getName()) < 0)) best = v;
            }
        } catch (Throwable t) {
            Log.w(TAG, "voices: " + t);
        }
        if (best != null) Log.i(TAG, "device voice " + best.getName());
        return best;
    }

    private static int score(android.speech.tts.Voice v) {
        return v.getQuality() * 2 + (v.isNetworkConnectionRequired() ? 0 : 1);
    }

    /** A file name of a phrase. */
    private static String sha(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d, 0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);                      // every Android has it
        }
    }
}
