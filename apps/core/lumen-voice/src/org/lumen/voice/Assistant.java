// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import android.app.SearchManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.media.tv.TvContract;
import android.net.Uri;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.lumen.menu.FeatureId;
import org.lumen.parental.Door;
import org.lumen.parental.ParentalClient;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.panel.VoiceRows;
import org.lumen.projector.ui.OverlayHost;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * The voice assistant: it listens while the mic key is held and shows it on the screen.
 * Hold the remote's mic key ({@link MicKey}): the Siri-like glass capsule (OrbView) drops over
 * whatever is on screen, the words appear as they are recognised ({@link SpeechTurn}); release: the projector carries out the
 * command itself (Commands, AppMatcher: apps, volume, playback, Home, settings pages, focus, keystone, time, search, YouTube),
 * shows what it did and says it (Speaker: Gemini's voice with the user's key, else the device voice). Anything it
 * does not know becomes a Lumen Home search. Nothing but the reply text ever leaves the projector (and only for
 * the Gemini voice); speech recognition is the device's recogniser.
 *
 * The overlay never takes key focus, so the app below keeps playing. Without a speech recogniser micDown returns
 * false and the key opens the Lumen Home search. Main thread.
 */
public final class Assistant {
    private static final String TAG = "LumenAssistant";
    static final String PREFS = "assistant";
    static final String K_LANG = "lang";
    private static final String HOME_PKG = "org.lumen.home";
    private static final String YT_PKG = "com.google.android.youtube.tv";
    /** A shorter press is a tap: nothing can be said in it. */
    private static final long TAP_MS = 400;

    private static Context sApp;
    private static SpeechTurn sTurn;
    /** Set last: with it the assistant is there. */
    private static volatile VoiceHost sHost;
    private static long sDownAt;
    private static FrameLayout sRoot;
    private static OrbView sWave;
    /** What was heard (shown small above the answer). */
    private static String sHeard;
    private static final Runnable HIDE = Assistant::hide;
    /** Lumen Home answers for the child lock, so the main thread does not wait for it. */
    static Executor door = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-voice-door"));

    private Assistant() {}

    /** The start of the projector app: who carries out the projector's own commands, and the assistant's rows of the menu. */
    public static void install(Context c, VoiceHost host) {
        sApp = c.getApplicationContext();
        sTurn = SystemRecognizer.turn(sApp, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM, LISTENER);
        sHost = host;
        VoiceRows.install(new VoiceSettings());
    }

    static VoiceHost host() { return sHost; }

    /** Resources in the speech language, so the replies match what the user speaks. */
    static Context L(Context c) {
        try {
            android.content.res.Configuration cfg = new android.content.res.Configuration(c.getResources().getConfiguration());
            cfg.setLocale(language(c));
            return c.createConfigurationContext(cfg);
        } catch (Throwable t) {
            return c;
        }
    }

    private static String text(int res, Object... args) { return L(sApp).getString(res, args); }

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The recognition language: the user's choice, else the system language. */
    static Locale language(Context c) {
        String l = prefs(c).getString(K_LANG, "");
        return l == null || l.isEmpty() ? Locale.getDefault() : Locale.forLanguageTag(l);
    }

    static void setLanguage(Context c, String tag) {
        prefs(c).edit().putString(K_LANG, tag == null ? "" : tag).apply();
    }

    // ================================================================== the mic key
    /** Mic key DOWN (display on, setup done). False: no recogniser or no permission, the caller falls back. */
    static boolean micDown() {
        if (sHost == null || !SystemRecognizer.available(sApp) || !SystemRecognizer.permission(sApp)) return false;
        Speaker.stop();
        Speaker.prepare(sApp);
        Ui.main().removeCallbacks(HIDE);
        showCapsule();
        if (sWave != null) sWave.setMode(OrbView.LISTEN);
        setText(text(R.string.lumen_voice_listening), true);
        sDownAt = SystemClock.uptimeMillis();
        Chime.play(Chime.START);
        sHeard = null;
        sTurn.start(language(sApp).toLanguageTag(), true);
        return true;
    }

    /** Mic key UP: the result follows. */
    static void micUp() {
        long held = SystemClock.uptimeMillis() - sDownAt;
        Log.i(TAG, "mic up after " + held + " ms");
        if (!sTurn.active()) return;                 // over already: its answer is on screen
        if (held < TAP_MS) {
            // a tap: nothing could be said in it; tell how to talk
            sTurn.cancel();
            reply(text(R.string.lumen_voice_hold_hint), false, 2400);
            return;
        }
        if (sWave != null) sWave.setMode(OrbView.THINK);
        sTurn.release();
    }

    private static final SpeechTurn.Listener LISTENER = new SpeechTurn.Listener() {
        @Override public void onListening() { }

        @Override public void onLevel(float rmsDb) { if (sWave != null) sWave.setLevel(rmsDb); }

        @Override public void onPartial(String text) { setText(text, false); }

        @Override public void onText(String text) {
            if (sHost.covered(sApp)) hideNow();                       // the eye protection came while the user spoke
            else handle(text);
        }

        @Override public void onEnd(SpeechTurn.End why) {
            switch (why) {
                case SILENCE: reply(text(R.string.lumen_voice_not_heard), false, 1800); break;
                case NETWORK: reply(text(R.string.lumen_voice_no_network), false, 1800); break;
                case LANGUAGE:
                    if (sTurn.getPack()) hideNow();                   // the recogniser asks about the download itself
                    else reply(text(R.string.lumen_voice_downloading), false, 3500);
                    break;
                default: reply(text(R.string.lumen_voice_failed), false, 1800); break;
            }
        }
    };

    // ================================================================== what was said
    static void handle(String said) {
        Context c = sApp;
        Chime.play(Chime.DONE);
        setText(capital(said), false);
        Commands.Cmd cmd = Commands.parse(said);
        Log.i(TAG, "command " + cmd.kind);                            // never the words: a problem report carries the log
        Locale loc = language(c);
        try {
            FeatureId row = needs(cmd);
            switch (row == null || sHost.has(c, row) ? cmd.kind : CommandKind.UNKNOWN) {
                case OPEN_APP: {
                    AppMatcher.App a = AppMatcher.match(cmd.arg, apps(c));
                    Intent start = a == null ? null : launcher(c, a.pkg);
                    if (start != null) open(c, a.pkg, start, text(R.string.lumen_voice_opening, a.label), loc);
                    else if (cmd.n == 1 || a == null) search(c, cmd.arg, loc);
                    break;
                }
                case VOLUME_UP: case VOLUME_DOWN: {
                    AudioManager am = c.getSystemService(AudioManager.class);
                    int dir = cmd.kind == CommandKind.VOLUME_UP ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
                    for (int k = 0; k < cmd.n; k++) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, k == cmd.n - 1 ? AudioManager.FLAG_SHOW_UI : 0);
                    show(text(R.string.lumen_voice_volume, percent(am)));
                    break;
                }
                case VOLUME_SET: {
                    AudioManager am = c.getSystemService(AudioManager.class);
                    int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * cmd.n / 100f), AudioManager.FLAG_SHOW_UI);
                    show(text(R.string.lumen_voice_volume, percent(am)));
                    break;
                }
                case MUTE: case UNMUTE: {
                    AudioManager am = c.getSystemService(AudioManager.class);
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, cmd.kind == CommandKind.MUTE
                            ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI);
                    show(text(cmd.kind == CommandKind.MUTE ? R.string.lumen_voice_muted : R.string.lumen_voice_unmuted));
                    break;
                }
                case PAUSE: media(c, KeyEvent.KEYCODE_MEDIA_PAUSE); show(text(R.string.lumen_voice_paused)); break;
                case PLAY: media(c, KeyEvent.KEYCODE_MEDIA_PLAY); show(text(R.string.lumen_voice_playing)); break;
                case NEXT: media(c, KeyEvent.KEYCODE_MEDIA_NEXT); show(text(R.string.lumen_voice_next)); break;
                case PREVIOUS: media(c, KeyEvent.KEYCODE_MEDIA_PREVIOUS); show(text(R.string.lumen_voice_previous)); break;
                case HOME:
                    c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    hideSoon(600);
                    break;
                case SETTINGS: hideNow(); sHost.openMenu(c, null); break;
                case SECTION: hideNow(); sHost.openMenu(c, cmd.arg); break;
                case AUTOFOCUS: show(text(R.string.lumen_voice_focus)); sHost.autofocus(c); break;
                case KEYSTONE: show(text(R.string.lumen_voice_keystone)); sHost.keystone(c); break;
                case TIME: answer(text(R.string.lumen_voice_time, DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date())), loc); break;
                case YOUTUBE: youtube(c, cmd.arg, loc); break;
                case SEARCH: search(c, cmd.arg, loc); break;
                default: search(c, said, loc); break;
            }
        } catch (Throwable t) {
            Log.w(TAG, "do " + cmd.kind + ": " + t);
            reply(text(R.string.lumen_voice_failed), false, 1800);
        }
    }

    /** The row of the menu that this command stands for, null for one that every projector knows. */
    private static FeatureId needs(Commands.Cmd cmd) {
        switch (cmd.kind) {
            case AUTOFOCUS: return FeatureId.FOCUS_AF_NOW;
            case KEYSTONE: return FeatureId.KEYSTONE_AK_NOW;
            case SECTION: return Commands.SEC_INPUT.equals(cmd.arg) ? FeatureId.of(Commands.SEC_INPUT) : null;
            default: return null;
        }
    }

    private static int percent(AudioManager am) {
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        return Math.round(100f * am.getStreamVolume(AudioManager.STREAM_MUSIC) / max);
    }

    private static void media(Context c, int code) {
        AudioManager am = c.getSystemService(AudioManager.class);
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
    }

    /** Launchable apps (TV first, then phone launchers), one per package, marked when they open TV channels. */
    static List<AppMatcher.App> apps(Context c) {
        PackageManager pm = c.getPackageManager();
        HashSet<String> tv = tvApps(pm);
        ArrayList<AppMatcher.App> out = new ArrayList<>();
        ArrayList<String> seen = new ArrayList<>();
        for (String cat : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            List<ResolveInfo> l = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0);
            for (ResolveInfo r : l) {
                String p = r.activityInfo.packageName;
                if (seen.contains(p)) continue;
                seen.add(p);
                out.add(new AppMatcher.App(p, String.valueOf(r.loadLabel(pm)), tv.contains(p)));
            }
        }
        return out;
    }

    /** Packages that open a TV channel of Android's TV list (Live Channels and IPTV apps), HDMI viewers excluded. */
    private static HashSet<String> tvApps(PackageManager pm) {
        HashSet<String> out = new HashSet<>();
        for (String type : new String[] {TvContract.Channels.CONTENT_ITEM_TYPE, TvContract.Channels.CONTENT_TYPE}) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(TvContract.Channels.CONTENT_URI, type);
                for (ResolveInfo r : pm.queryIntentActivities(i, 0)) out.add(r.activityInfo.packageName);
            } catch (Throwable t) {
                Log.w(TAG, "tv apps " + type + ": " + t);
            }
        }
        return out;
    }

    /** The TV entry of an app first, then the normal one; null when it has none. */
    private static Intent launcher(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        return i != null ? i : pm.getLaunchIntentForPackage(pkg);
    }

    /** Starts {@code i} of the app {@code pkg} once the child lock lets it, and says {@code opening} then. */
    private static void open(Context c, String pkg, Intent i, String opening, Locale loc) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        door.execute(() -> {
            Door answer = ParentalClient.door(c, pkg, i);
            Ui.main().post(() -> open(c, answer, i, opening, loc));
        });
    }

    private static void open(Context c, Door answer, Intent i, String opening, Locale loc) {
        Log.i(TAG, "the child lock says " + answer);
        if (sHost.covered(sApp) || answer == Door.ASKED) {            // the eye protection, or the password screen, which starts it
            hideNow();
            return;
        }
        if (answer == Door.UNKNOWN) {
            reply(text(R.string.lumen_try_again), false, 1800);
            return;
        }
        try {
            Ui.wakeFromDream(c);
            c.startActivity(i);
            say(opening, loc);
        } catch (RuntimeException e) {
            Log.w(TAG, "open: " + e);
            reply(text(R.string.lumen_voice_failed), false, 1800);
        }
    }

    private static void search(Context c, String q, Locale loc) {
        Intent i = new Intent(SearchManager.INTENT_ACTION_GLOBAL_SEARCH).setPackage(HOME_PKG)
                .putExtra(SearchManager.QUERY, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Ui.wakeFromDream(c);
        c.startActivity(i);
        say(text(R.string.lumen_voice_searching, q), loc);
    }

    private static void youtube(Context c, String q, Locale loc) {
        PackageManager pm = c.getPackageManager();
        Intent i = new Intent(Intent.ACTION_SEARCH).setPackage(YT_PKG).putExtra(SearchManager.QUERY, q);
        if (i.resolveActivity(pm) == null) {
            i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))).setPackage(YT_PKG);
        }
        if (i.resolveActivity(pm) == null) search(c, q, loc);
        else open(c, YT_PKG, i, text(R.string.lumen_voice_youtube, q), loc);
    }

    // ================================================================== overlay
    /**
     * A confirmation ("Opening YouTube"): shown; spoken only with the Gemini voice (the device
     * voice saying every confirmation sounded like Google Assistant), the action itself already answers.
     */
    private static void say(String text, Locale loc) {
        reply(text, true, 1400 + 45L * text.length());
        if (!Speaker.key(sApp).isEmpty()) Speaker.speak(sApp, text, loc);
    }

    /** An answer the user asked for (the time): shown and spoken with whichever voice there is. */
    private static void answer(String text, Locale loc) {
        reply(text, true, 1800 + 45L * text.length());
        Speaker.speak(sApp, text, loc);
    }

    private static void show(String text) {
        reply(text, true, 1500);
    }

    private static void reply(String text, boolean done, long hideAfterMs) {
        if (sRoot == null) return;
        if (sWave != null) sWave.setReply(done && sHeard != null ? sHeard : "", text);
        hideSoon(hideAfterMs);
    }

    private static void hideSoon(long ms) {
        Ui.main().removeCallbacks(HIDE);
        Ui.main().postDelayed(HIDE, ms);
    }

    private static void hideNow() {
        Ui.main().removeCallbacks(HIDE);
        final FrameLayout root = sRoot;
        if (root == null) return;
        sRoot = null;
        sWave = null;
        sHost.windows(sApp).removeStatic(root);
    }

    private static void hide() {
        if (sRoot == null) return;
        sTurn.cancel();
        final FrameLayout root = sRoot;
        OrbView w = sWave;
        // a capsule that the eye protection took off the screen draws no way out
        if (w != null && w.isAttachedToWindow()) w.hide(() -> { if (sRoot == root) hideNow(); });
        else hideNow();
    }

    private static void showCapsule() {
        if (sWave != null && sWave.hiding()) hideNow();               // the last answer on its way out: a capsule of its own
        if (sRoot != null) return;
        FrameLayout root = new FrameLayout(sApp);
        sWave = new OrbView(sApp, sHost.lowPower());
        root.addView(sWave, new FrameLayout.LayoutParams(-1, -1));
        // only the top of the screen (the capsule, the words, the answer): a small window is cheap to compose at 4K.
        // A passive overlay of the theme: full colour (an untrusted untouchable one is capped at 80 %, dull glass)
        WindowManager.LayoutParams lp = OverlayHost.passive(sApp, WindowManager.LayoutParams.MATCH_PARENT,
                (int) org.lumen.ui.theme.Ui.pxf(sApp, 560), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.setTitle("LumenAssistant");
        if (!sHost.windows(sApp).addStatic(root, lp)) {
            sWave = null;
            return;
        }
        sRoot = root;
    }

    private static void setText(String t, boolean dim) {
        if (!dim) sHeard = t;
        if (sWave != null) sWave.setLive(t, dim);
    }

    private static String capital(String s) {
        String t = s.trim();
        return t.isEmpty() ? t : t.substring(0, 1).toUpperCase(Locale.getDefault()) + t.substring(1);
    }
}
