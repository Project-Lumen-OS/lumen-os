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
import java.util.function.Consumer;

/**
 * The voice assistant: it listens while the mic key is held and shows it on the screen.
 * "Louder" and its like are done before the key goes up ({@link Commands#settled}), everything else after it, by the final text.
 * Hold the remote's mic key ({@link MicKey}): the Siri-like glass capsule (OrbView) drops over
 * whatever is on screen, the words appear as they are recognised ({@link SpeechTurn}); release: the projector carries out the
 * command itself (Commands, AppMatcher and ProjectorDeeds: apps, volume, playback, inputs, light, modes, timer, focus, time, search),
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
    private static final Runnable HIDE = Assistant::hide, OFFER = Assistant::offer;
    /** Nothing was said for so long after the key went down: an example shows what can be. Another one each time. */
    private static final long OFFER_MS = 2_500;
    private static int sOffered;
    /** Counts the presses of the key. */
    private static volatile int sPress;
    /** Lumen Home answers for the child lock, so the main thread does not wait for it. The weather may take long, and nothing shall wait behind it. */
    static Executor door = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-voice-door")),
            sky = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-voice-weather"));

    private Assistant() {}

    /** The start of the projector app: who carries out the projector's own commands, and the assistant's rows of the menu. */
    public static void install(Context c, VoiceHost host) {
        sApp = c.getApplicationContext();
        sTurn = SystemRecognizer.turn(sApp, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM, Commands.hints(), LISTENER);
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

    static String text(int res, Object... args) { return L(sApp).getString(res, args); }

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
        sPress++;
        Speaker.stop();
        Speaker.prepare(sApp);
        Ui.main().removeCallbacks(HIDE);
        showCapsule();
        if (sWave != null) sWave.setMode(OrbView.LISTEN);
        setText(text(R.string.lumen_voice_listening), true);
        sDownAt = SystemClock.uptimeMillis();
        Chime.play(Chime.START);
        sHeard = null;
        Ui.main().removeCallbacks(OFFER);
        Ui.main().postDelayed(OFFER, OFFER_MS);
        sTurn.start(language(sApp).toLanguageTag(), true);
        return true;
    }

    /** The last press. What another app answers belongs to the press that asked: by then the capsule may listen to the {@link #next} one. */
    static int press() { return sPress; }

    /** The key was pressed again after {@code press}. */
    static boolean next(int press) { return press != sPress; }

    private static void offer() {
        String language = language(sApp).getLanguage();
        if (sHeard != null || !sTurn.active()) return;
        List<String> all = new ArrayList<>(Commands.examples(language));
        all.removeIf(e -> lacks(sApp, Commands.parse(e)));
        if (all.isEmpty()) return;
        String e = all.get(sOffered++ % all.size());
        setText("ru".equals(language) ? "\u00ab" + e + "\u00bb" : "\u201c" + e + "\u201d", true);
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

        @Override public void onPartial(String text) {
            setText(text, false);
            if (sWave != null) sWave.setKnown(Commands.known(text));
        }

        @Override public long settled(String text) { return Commands.settled(text); }

        @Override public boolean unfinished(String text) { return Commands.unfinished(text); }

        @Override public void onText(String text) {
            if (sHost.covered(sApp)) hideNow();                       // the eye protection came while the user spoke
            else handle(text);
        }

        @Override public void onEnd(SpeechTurn.End why) {
            switch (why) {
                case SILENCE -> reply(text(R.string.lumen_voice_not_heard), false, 1800);
                case NETWORK -> reply(text(R.string.lumen_voice_no_network), false, 1800);
                case LANGUAGE -> {
                    if (sTurn.getPack()) hideNow();                   // the recogniser asks about the download itself
                    else reply(text(R.string.lumen_voice_downloading), false, 3500);
                }
                default -> reply(text(R.string.lumen_voice_failed), false, 1800);
            }
        }
    };

    // ================================================================== what was said
    static void handle(String said) {
        Context c = sApp;
        Chime.play(Chime.DONE);
        setText(capital(said), false);
        Commands.Cmd cmd = Commands.parse(said, name -> AppMatcher.match(name, apps(c)) != null);
        Log.i(TAG, "command " + cmd.kind);                            // never the words: a problem report carries the log
        Locale loc = language(c);
        try {
            switch (lacks(c, cmd) ? CommandKind.UNKNOWN : cmd.kind) {
                case OPEN_APP -> {
                    AppMatcher.App a = AppMatcher.match(cmd.arg, apps(c));
                    Intent start = a == null ? null : launcher(c, a.pkg);
                    if (start != null) open(c, a.pkg, start, text(R.string.lumen_voice_opening, a.label), loc);
                    else ProjectorDeeds.device(c, cmd.arg, () -> search(c, cmd.arg, loc));
                }
                case VOLUME_UP -> volume(am -> steps(am, AudioManager.ADJUST_RAISE, cmd.n));
                case VOLUME_DOWN -> volume(am -> steps(am, AudioManager.ADJUST_LOWER, cmd.n));
                case VOLUME_SET -> volume(am -> am.setStreamVolume(AudioManager.STREAM_MUSIC,
                        Math.round(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * cmd.n / 100f), AudioManager.FLAG_SHOW_UI));
                case MUTE -> mute(AudioManager.ADJUST_MUTE, R.string.lumen_voice_muted);
                case UNMUTE -> mute(AudioManager.ADJUST_UNMUTE, R.string.lumen_voice_unmuted);
                case PAUSE -> media(KeyEvent.KEYCODE_MEDIA_PAUSE, R.string.lumen_voice_paused);
                case PLAY -> media(KeyEvent.KEYCODE_MEDIA_PLAY, R.string.lumen_voice_playing);
                case NEXT -> media(KeyEvent.KEYCODE_MEDIA_NEXT, R.string.lumen_voice_next);
                case PREVIOUS -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS, R.string.lumen_voice_previous);
                case HOME -> {
                    c.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    hideSoon(600);
                }
                case SETTINGS, SECTION -> { hideNow(); sHost.openMenu(c, cmd.arg); }                 // SETTINGS names no place
                case AUTOFOCUS -> { show(text(R.string.lumen_voice_focus)); sHost.autofocus(c); }
                case KEYSTONE -> { show(text(R.string.lumen_voice_keystone)); sHost.keystone(c); }
                case TIME -> answer(text(R.string.lumen_voice_time, DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date())), loc);
                case DATE -> answer(capital(DateFormat.getDateInstance(DateFormat.FULL, loc).format(new Date())), loc);
                case WEATHER -> ProjectorDeeds.weather(c, loc, () -> search(c, said, loc));
                case HELP -> reply(text(R.string.lumen_voice_examples), true, 7000);
                case PLAYING -> {
                    String title = Playback.title(c);
                    if (title != null) reply(title, true, 5000);
                    else show(text(Playback.visible(c) ? R.string.lumen_voice_nothing_plays : R.string.lumen_voice_not_now));
                }
                case FORWARD, BACK -> ProjectorDeeds.jump(c, cmd.kind == CommandKind.BACK ? -cmd.n : cmd.n, loc);
                case INPUT -> ProjectorDeeds.input(c, cmd.n);
                case LIGHT_UP, LIGHT_DOWN, LIGHT_SET, CHOICE, EYE_ON -> ProjectorDeeds.change(c, cmd);
                case EYE_OFF -> reply(text(R.string.lumen_voice_eye_menu), true, 3500);
                case TIMER, TIMER_OFF, TIMER_LEFT -> ProjectorDeeds.timer(c, cmd);
                case SCREEN -> screen(c, cmd.row);
                case SLEEP -> { hideNow(); sHost.sleep(c); }
                case YOUTUBE -> youtube(c, cmd.arg, loc);
                case SEARCH -> search(c, cmd.arg, loc);
                default -> search(c, said, loc);
            }
        } catch (Throwable t) {
            Log.w(TAG, "do " + cmd.kind + ": " + t);
            reply(text(R.string.lumen_voice_failed), false, 1800);
        }
    }

    /** This projector has nothing that the command could change or open. */
    private static boolean lacks(Context c, Commands.Cmd cmd) {
        FeatureId row = needs(cmd);
        return row != null && !sHost.has(c, row);
    }

    /** The row of the menu that this command stands for, null for one that every projector knows. */
    private static FeatureId needs(Commands.Cmd cmd) {
        return switch (cmd.kind) {
            case AUTOFOCUS -> FeatureId.FOCUS_AF_NOW;
            case KEYSTONE -> FeatureId.KEYSTONE_AK_NOW;
            case SECTION -> Commands.SEC_INPUT.equals(cmd.arg) || Commands.SEC_BLUETOOTH.equals(cmd.arg) ? FeatureId.of(cmd.arg) : null;
            case INPUT -> FeatureId.of(Commands.SEC_INPUT);
            case EYE_OFF -> FeatureId.EYE;
            case TIMER, TIMER_OFF, TIMER_LEFT -> FeatureId.SETTINGS_SLEEP_TIMER;
            case SCREEN -> cmd.row;
            default -> MenuOrders.row(cmd);
        };
    }

    /** Opens the screen behind a row of the menu. */
    static void screen(Context c, FeatureId row) {
        hideNow();
        if (!sHost.values(c).open(row, () -> { })) Ui.toast(c, R.string.lumen_voice_not_now);
    }

    private static AudioManager audio() { return sApp.getSystemService(AudioManager.class); }

    /** Changes the volume and says what it is now. */
    private static void volume(Consumer<AudioManager> change) {
        AudioManager am = audio();
        change.accept(am);
        int max = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        show(text(R.string.lumen_voice_volume, Math.round(100f * am.getStreamVolume(AudioManager.STREAM_MUSIC) / max)));   // theme: percent of the volume
    }

    private static void steps(AudioManager am, int direction, int n) {
        for (int k = 1; k <= n; k++) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, k == n ? AudioManager.FLAG_SHOW_UI : 0);
    }

    private static void mute(int how, int says) {
        audio().adjustStreamVolume(AudioManager.STREAM_MUSIC, how, AudioManager.FLAG_SHOW_UI);
        show(text(says));
    }

    private static void media(int key, int says) {
        press(key);
        show(text(says));
    }

    /** A media key, to whatever plays. */
    static void press(int key) {
        AudioManager am = audio();
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, key, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, key, 0));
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
        int press = press();
        door.execute(() -> {
            Door answer = ParentalClient.door(c, pkg, i);
            Ui.main().post(() -> { if (!next(press)) open(c, answer, i, opening, loc); });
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
    static void answer(String text, Locale loc) {
        reply(text, true, 1800 + 45L * text.length());
        Speaker.speak(sApp, text, loc);
    }

    static void show(String text) {
        reply(text, true, 1500);
    }

    static void reply(String text, boolean done, long hideAfterMs) {
        if (sRoot == null) return;
        if (sWave != null) sWave.setReply(done && sHeard != null ? sHeard : "", text);
        hideSoon(hideAfterMs);
    }

    static void hideSoon(long ms) {
        Ui.main().removeCallbacks(HIDE);
        Ui.main().postDelayed(HIDE, ms);
    }

    static void hideNow() {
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
