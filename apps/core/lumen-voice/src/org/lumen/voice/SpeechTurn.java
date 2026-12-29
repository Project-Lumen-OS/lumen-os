// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import java.util.List;

/**
 * One turn of speaking to the projector, from the key going down to the text: the rules that everything in Lumen that
 * listens shares (the assistant of the projector app, the search of Lumen Home). Plain Java over a {@link Recognizer}.
 * <ul>
 * <li>The key ends the turn, not silence: a recogniser that gives up while the key is held listens again, and what it had heard until
 *     then is the beginning of the sentence.</li>
 * <li>Offline first, then once online: a language without an offline pack may have an online model.</li>
 * <li>A recogniser without the pack of a language says "nothing heard" at once (Google's, ru-RU):
 *     it is asked which packs it has, and the turn ends with {@link End#LANGUAGE} instead.</li>
 * <li>What counts is the final text: the last word often comes only after the key has gone up. Without one it is the last words shown while
 *     speaking, unless they may go on ({@link Listener#unfinished}).</li>
 * <li>Only words that nothing can follow ({@link Listener#settled}) end the turn when they stand still, also while the key is held.</li>
 * <li>A turn ends once: with {@link Listener#onText} or {@link Listener#onEnd}, or without a word after {@link #cancel}.</li>
 * </ul>
 * One thread for everything (Android: the main one).
 */
public final class SpeechTurn {
    /** Why a turn gave no text. */
    public enum End {
        /** Nothing was said, or nothing was understood. */
        SILENCE,
        /** The recogniser cannot hear this language now ({@link #pack} says whether a pack can change that). */
        LANGUAGE,
        NETWORK,
        /** The recogniser's process went away; the next turn gets a new one. */
        GONE,
        /** The recogniser itself may not listen. */
        PERMISSION,
        /** Listening could not start. */
        START,
        OTHER
    }

    /** The offline pack of the turn's language, as the recogniser tells it. */
    public enum Pack {
        UNKNOWN,
        /** There, or not needed: the language has an online model. */
        READY,
        /** On its way. */
        PENDING,
        /** Not there, and the recogniser offers it. */
        MISSING,
        /** The recogniser does not name this language. It may hear it all the same (zh-CN is cmn-Hans-CN to Google). */
        UNLISTED
    }

    public interface Listener {
        /** The microphone is on. */
        void onListening();

        void onLevel(float rmsDb);

        /** The words so far, while speaking. */
        void onPartial(String text);

        /** What was said, never empty. The turn is over. */
        void onText(String text);

        /** The turn is over without a text. */
        void onEnd(End why);

        /** How long {@code text} has to stand still until nothing more is waited for; below 0: until the key goes up and the recogniser is done. */
        default long settled(String text) { return -1; }

        /** {@code text}, which was shown while speaking, may lack its end: it is no answer when the final text does not come. */
        default boolean unfinished(String text) { return false; }
    }

    /** The device's recogniser ({@link SystemRecognizer}). It answers through {@link #level}, {@link #partial}, {@link #heard} and {@link #failed}. */
    public interface Recognizer {
        /** Starts to listen; {@code silenceMs}: how long a silence ends the speech. A RuntimeException: it cannot. */
        void listen(String language, boolean offline, int silenceMs);

        /** Enough: the answer to what was said so far. */
        void stop();

        void cancel();

        /** Lets go of the recogniser; the next {@link #listen} takes a new one. */
        void close();

        /** How long the final text may take after the key went up. */
        default long answerMs() { return ANSWER_MS; }

        /** Asks which packs there are: {@link SpeechTurn#pack(String, Pack)}, always. */
        void askPack(String language);

        /** Gets the pack; true when the recogniser's own question about it is on screen now. */
        boolean getPack(String language);
    }

    public interface Clock {
        long now();

        void after(long ms, Runnable r);

        void drop(Runnable r);
    }

    /**
     * Push to talk: the key decides when the turn ends, so a silence may last as long as somebody holds a key. No
     * minimum length is ever asked for: with 300 ms Google's recogniser closed the microphone 0.3 s after opening it.
     */
    static final int HELD_SILENCE_MS = 15_000, TAP_SILENCE_MS = 1_500;
    /** No answer for so long after the key went up: nothing heard. */
    static final long ANSWER_MS = 7_000;
    /** The same for the recogniser of Lumen: it may still come into memory then, and it always answers in the end, with an error if need be. */
    static final long OWN_ANSWER_MS = 30_000;
    /** A recogniser that gives up sooner than this has not listened: it is not asked again, the reason counts. */
    static final long QUICK_MS = 1_500;
    /** The rest before a held key listens again, and how long it may be held at all. */
    static final long AGAIN_MS = 250, HELD_MAX_MS = 30_000;
    /** How long a "nothing heard" at once waits for the answer about the pack. */
    static final long PACK_ANSWER_MS = 1_500;

    private final Recognizer rec;
    private final Clock clock;
    private final Listener listener;
    private final Runnable again = this::listen, late = () -> end(End.SILENCE), unanswered = this::unanswered,
            settled = this::settled;

    private String language = "";
    private Pack pack = Pack.UNKNOWN;
    /** The pack was asked for this language; the answer is still on its way. */
    private boolean asked, asking;
    /** The language has no offline pack: it is heard online. */
    private boolean online;

    private boolean on, held, byKey;
    /** Between two tries of a held key: nothing listens. */
    private boolean resting;
    private long downAt, startedAt;
    /** What the recogniser had heard when it ended by itself under a held key, and the words since then. */
    private String before, last;
    /** The end that waits for the answer about the pack. */
    private End owed;

    public SpeechTurn(Recognizer rec, Clock clock, Listener listener) {
        this.rec = rec;
        this.clock = clock;
        this.listener = listener;
    }

    public boolean active() { return on; }

    public Pack pack() { return pack; }

    /** Starts a turn in {@code language} (BCP 47); {@code byKey}: a held key, {@link #release} ends it, else a silence does. */
    public void start(String language, boolean byKey) {
        cancel();
        if (!language.equals(this.language)) {
            this.language = language;
            pack = Pack.UNKNOWN;
            asked = asking = online = false;
        }
        on = true;
        held = this.byKey = byKey;
        before = last = null;
        downAt = clock.now();
        if (!asking && (!asked || pack == Pack.MISSING || pack == Pack.PENDING)) {   // once, then until the pack is there
            asked = asking = true;
            rec.askPack(language);
        }
        if (on) listen();
        if (on) listener.onListening();
    }

    private void listen() {
        resting = false;
        startedAt = clock.now();
        try {
            rec.listen(language, !online, byKey ? HELD_SILENCE_MS : TAP_SILENCE_MS);
        } catch (RuntimeException e) {
            rec.close();
            end(End.START);
        }
    }

    /** The key went up: the turn is what was said until now. */
    public void release() {
        held = false;
        if (!on || owed != null) return;
        if (resting) {
            end(End.SILENCE);
            return;
        }
        rec.stop();
        clock.after(rec.answerMs(), late);
    }

    /** Ends the turn, nobody hears of it. */
    public void cancel() {
        if (!on) return;
        finish();
        rec.cancel();
    }

    /** Ends the turn and lets go of the recogniser. */
    public void close() {
        cancel();
        rec.close();
    }

    /** Gets the pack of the language of the last turn; true when the recogniser's own question about it is on screen now. */
    public boolean getPack() {
        asked = false;                                                // the next turn asks again whether it is there
        return pack != Pack.PENDING && rec.getPack(language);
    }

    /** The answer about the pack takes too long: this turn ends without it, the next one knows it. */
    private void unanswered() { end(owed); }

    private void finish() {
        on = held = resting = false;
        owed = null;
        clock.drop(again);
        clock.drop(late);
        clock.drop(unanswered);
        clock.drop(settled);
    }

    /** The last words are all that was to be said. */
    private void settled() {
        finish();
        rec.cancel();
        listener.onText(said());
    }

    private void end(End why) {
        if (!on) return;
        finish();
        rec.cancel();
        if (why == End.SILENCE && before != null && last == null) listener.onText(before);   // nothing followed it
        else listener.onEnd(why);
    }

    /** All words of the turn until now, null for none. */
    private String said() { return before == null ? last : last == null ? before : before + " " + last; }

    // ------------------------------------------------------------------ what the recogniser answers

    void level(float rmsDb) { if (on) listener.onLevel(rmsDb); }

    void partial(String text) {
        if (!on || blank(text)) return;
        if (!text.equals(last)) {
            last = text;
            clock.drop(settled);
            long ms = byKey ? listener.settled(said()) : -1;
            if (ms >= 0) clock.after(ms, settled);
        }
        listener.onPartial(said());
    }

    void heard(String text) {
        if (!on) return;
        if (!blank(text)) last = text;
        else if (last != null && listener.unfinished(said())) last = before = null;   // something followed the words before, and nobody knows what
        if (last == null) {
            failed(End.SILENCE);
        } else if (held && clock.now() - downAt < HELD_MAX_MS && listener.settled(said()) < 0) {
            clock.drop(settled);
            before = said();
            last = null;
            resting = true;
            clock.after(AGAIN_MS, again);
        } else {
            finish();
            listener.onText(said());
        }
    }

    void failed(End why) {
        if (why == End.GONE) rec.close();
        if (!on || owed != null) return;
        long now = clock.now();
        if (why == End.LANGUAGE && !online) {
            online = true;
            listen();
            return;
        }
        boolean atOnce = why == End.SILENCE && now - startedAt <= QUICK_MS;
        if (atOnce && held && before != null) {                       // it does not listen again: what it heard waits for the key
            resting = true;
            clock.after(Math.max(0, HELD_MAX_MS - (now - downAt)), late);
        } else if (asking && (atOnce || why == End.LANGUAGE)) {              // perhaps only the pack is missing: that answer first
            owed = why;
            clock.after(PACK_ANSWER_MS, unanswered);
        } else if (atOnce) {
            end(pack == Pack.UNLISTED && before == null ? End.LANGUAGE : why);
        } else if (why == End.SILENCE && held && now - downAt < HELD_MAX_MS) {
            resting = true;
            clock.after(AGAIN_MS, again);
        } else {
            end(why);
        }
    }

    /** The answer to {@link Recognizer#askPack}. */
    void pack(String language, Pack p) {
        if (!asking || !language.equals(this.language)) return;
        asking = false;
        if (p == Pack.READY && pack != Pack.READY) online = false;    // the pack came: offline first again
        pack = p;
        End why = owed;
        owed = null;
        if (p == Pack.MISSING || p == Pack.PENDING) end(End.LANGUAGE);
        else if (why != null) end(p == Pack.UNLISTED ? End.LANGUAGE : why);
    }

    // ------------------------------------------------------------------ rules of the recogniser's data

    private static boolean blank(String s) { return s == null || s.trim().isEmpty(); }

    /** Google's Assistant app: never the recogniser (it is not in the images, and what it hears goes its own way). */
    static final String ASSISTANT_APP = "com.google.android.katniss/";

    /** The recogniser of Lumen (apps/speech): it takes hints, and it steps back where somebody has installed another one, also when the system names it. */
    static final String OWN = "org.lumen.speech/";
    /** The languages that it hears (Language of apps/speech). */
    private static final List<String> OWN_LANGUAGES = List.of("ru", "en");

    /** The recogniser of Lumen hears {@code language} ("ru"): only then is it worth naming to somebody who has none. */
    public static boolean ownHears(String language) { return OWN_LANGUAGES.contains(language); }

    /**
     * The recogniser to use, all as package/class: the one the system names, when it is there and not the Assistant,
     * else the first other one, that of Lumen last. Null: there is none.
     */
    static String recognizer(String named, List<String> installed) {
        if (named != null && !named.startsWith(ASSISTANT_APP) && !named.startsWith(OWN) && installed.contains(named)) return named;
        String own = null;
        for (String s : installed) {
            if (s.startsWith(OWN)) own = s;
            else if (!s.startsWith(ASSISTANT_APP)) return s;
        }
        return own;
    }

    /**
     * The best text of an answer: its result list, else the first text in any other list of it. Google's recogniser
     * answered with an empty result list while it had found text.
     */
    static String text(List<String> results, Iterable<?> rest) {
        String s = first(results);
        if (s != null) return s;
        for (Object v : rest) {
            s = v instanceof List ? first((List<?>) v) : v instanceof String[] ? first(java.util.Arrays.asList((String[]) v)) : null;
            if (s != null) return s;
        }
        return null;
    }

    private static String first(List<?> l) {
        if (l != null) for (Object x : l) if (x instanceof String && !blank((String) x)) return (String) x;
        return null;
    }

    /** The pack of {@code tag} from the recogniser's lists of languages. */
    static Pack pack(String tag, List<String> installed, List<String> pending, List<String> online, List<String> offered) {
        if (has(installed, tag) || has(online, tag)) return Pack.READY;
        if (has(pending, tag)) return Pack.PENDING;
        return has(offered, tag) ? Pack.MISSING : Pack.UNLISTED;
    }

    private static boolean has(List<String> l, String tag) {
        if (l != null) for (String x : l) if (tag.equalsIgnoreCase(x)) return true;
        return false;
    }
}
