// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import org.lumen.control.Projector;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The device side of the shared projector menu. The adapter of each interface to the
 * hardware implements it with its own calls; the menu never calls a HAL itself and never asks which projector it runs on.
 *
 * <p>Features cross this interface as {@link FeatureId} (a picture slider is its own id, e.g.
 * {@link FeatureId#PQ_CONTRAST}); values as text: a toggle is {@code "on"} / {@code "off"}, a choice is one option token of
 * the profile (devices/&lt;c&gt;/menu.json, {@code "options"}), a slider is a decimal number. The adapter maps tokens to
 * its own wire values. Threads: {@link #ready()}, {@link #open} and the rule hooks run on the main thread;
 * {@link #read}, {@link #set} and {@link #run} return at once and call back on the main thread when the device
 * answered. The answers come in the order in which the device was read, so the state that comes last is the newest one; {@link FeatureStore}
 * keeps it in order with everything else.
 *
 * <p>v3: the stock rules of a device reach the shared menu through the default hooks
 * {@link #blocked}, {@link #blockedPage}, {@link #confirm}, {@link #setConfirmed} and {@link #available},
 * and through the runtime parts of {@link MenuState} (hidden rows, option subsets, labels, tile
 * values, notes). Every hook has a neutral default, so an adapter only implements the rules its stock has.
 */
public interface ProjectorFeatures {

    /**
     * Every feature ({@link FeatureId}) this adapter reads, writes, runs or opens. It must contain every feature of
     * the device's profile; the menu shows nothing the adapter does not implement (MenuProfile.check).
     */
    Set<FeatureId> implemented();

    /** Features of this device's app that no HAL keeps (the diagnostics): the store reads and writes them there. */
    default List<ValueSource> sources() { return java.util.Collections.emptyList(); }

    /**
     * The gate every adapter puts before a write, an action or a screen: {@code f} belongs to a row it implements, a
     * picture slider by its {@link FeatureId#PICTURE_PQ} row ({@link FeatureId#row()}). {@link #implemented()} names
     * rows, never the slider items: a gate on the item itself refused every brightness, contrast, saturation and
     * sharpness step without a word while the slider stayed where the user left it .
     */
    static boolean offers(Set<FeatureId> implemented, FeatureId f) {
        return f != null && implemented != null && implemented.contains(f.row());
    }

    /** True when the device link answers right now (cheap, main thread). False: the menu shows "not ready". */
    boolean ready();

    /**
     * Reads the current value of every feature of the profile in one go. What the device did not say is left out of the state and never
     * invented: its row says that it could not be read ({@link Known#FAILED}). A row that the model has and the content on screen does not
     * is hidden ({@link Known#ABSENT}). Null when the device said nothing at all.
     */
    void read(Consumer<MenuState> cb);

    /**
     * Writes one feature and reads it back. {@code value} is "on"/"off" (TOGGLE), an option token (CHOICE) or a
     * number (SLIDER). The result carries the read-back state: DONE says that the device took the command, and only this state what it
     * has now ({@link Answer#confirmed}). A refusal names the reason (a string resource name of the app or of lumen-menu) so the menu can show it.
     */
    void set(FeatureId feature, String value, Consumer<Result> cb);

    /**
     * The vendor's input of the picture on screen (getCurrentInputSource: 0 the apps and the player, 1..3 an HDMI
     * port), on the main thread; null when it could not be read. The picture values of every input ({@link
     * InputCopy}) are keyed by it as the vendor keys them; an adapter without it answers null (nothing is copied).
     */
    default void readInput(Consumer<Integer> cb) { cb.accept(null); }

    /** Runs a one-shot action (kind ACTION: Auto keystone now, Autofocus now, picture reset, ...). */
    void run(FeatureId action, Consumer<Result> cb);

    /**
     * Opens a device screen (kind SCREEN: manual keystone corners, manual focus, optical zoom, picture expert page,
     * ...) that replaces the menu. {@code back} brings the menu back on BACK. False when it cannot open now.
     */
    boolean open(FeatureId screen, Runnable back);

    // ================================================================== v3 hooks (all optional)

    /**
     * The stock refusal of a press BEFORE anything moves (main thread, from the last read {@code now}, which may be
     * null): a slider step that stock does not allow in this state (3D, a running game), a row whose press stock
     * answers with a note. {@code value} is the wanted value, or null for a slider step or a screen. Null = allowed.
     */
    default Note blocked(FeatureId feature, String value, MenuState now) { return null; }

    /**
     * A row stock keeps closed as a whole now (main thread, from the last read {@code now}, which may be null): the
     * picture settings page rows in the AI or Performance picture mode or while the game mode runs (shared
     * PictureSettingsRule). The menu draws such a row dimmed like a stock disabled row (its value stays, nothing can
     * move it) and keeps it focusable, so a press answers the stock toast through {@link #blocked}. Null = open.
     */
    default Note locked(FeatureId feature, MenuState now) { return null; }

    /**
     * The stock refusal of a whole section page ({@link MenuSpec} section id: the game page off HDMI), or null. By
     * default the refusal of the feature of the same name (the eye and lamp pages), else allowed.
     */
    default Note blockedPage(String section, MenuState now) {
        FeatureId f = FeatureId.known(section);
        return f == null ? null : blocked(f, null, now);
    }

    /**
     * The stock question before {@code value} is written or the action runs (main thread), or null. When the user
     * says yes the menu calls {@link #setConfirmed} (or {@link #runConfirmed}); no leaves the row on its read-back.
     * A question that needs the device first (e.g. "is the keystone the full frame?") is asked by returning
     * {@link Result#ask} from {@link #set} instead.
     */
    default Confirm confirm(FeatureId feature, String value, MenuState now) { return null; }

    /** {@link #set} after the user answered yes to {@link #confirm} or to a {@link Result#ask}. */
    default void setConfirmed(FeatureId feature, String value, Consumer<Result> cb) { set(feature, value, cb); }

    /** {@link #run} after the user answered yes to {@link #confirm}. */
    default void runConfirmed(FeatureId action, Consumer<Result> cb) { run(action, cb); }

    /**
     * Whether a feature of the profile is usable on this unit (main thread, cheap), asked when the menu is built: the
     * home screen choice only when it can switch, the fit page only where a fit device is supported. False: no row,
     * no tile (never a disabled one).
     */
    default boolean available(FeatureId feature) { return true; }

    /**
     * The signal format on screen now, read alone (one getter, the vendor getHdrType) so the open menu follows a
     * signal change: the picture page names it live and options with a {@code support} list grey and ungrey by its
     * kind ({@link SignalRule}). The callback runs on the main thread; null = not read (the default: such a device
     * never polls).
     */
    default void readFormat(Consumer<HdrFormat> cb) { cb.accept(null); }

    // ================================================================== value types

    /** A note the menu shows (Notify card): a string resource name, its format arguments, an optional title. */
    final class Note {
        /** Title of the card: null = no title, {@link #ROW_TITLE} = the pressed row's title, "@name" = a resource. */
        public final String title;
        /** String resource name of the text, or null when {@link #text} is set. */
        public final String res;
        /** Ready text (the adapter formatted it with its own context), or null. */
        public final CharSequence text;
        /** Format arguments of {@link #res}; a String starting with "@" is the name of a string resource. */
        public final Object[] args;
        /** A short toast instead of the card (the stock "not now" toasts). */
        public final boolean toast;

        /** {@link #title} value: use the pressed row's title. */
        public static final String ROW_TITLE = "\u0000row";

        private Note(String title, String res, CharSequence text, Object[] args, boolean toast) {
            this.title = title;
            this.res = res;
            this.text = text;
            this.args = args == null ? new Object[0] : args;
            this.toast = toast;
        }

        /** A card with the text of string resource {@code res} (formatted with {@code args}), no title. */
        public static Note of(String res, Object... args) { return new Note(null, res, null, args, false); }

        /** A card titled with the pressed row's title. */
        public static Note titled(String res, Object... args) { return new Note(ROW_TITLE, res, null, args, false); }

        /** A card with the title of string resource {@code titleRes}. */
        public static Note titledBy(String titleRes, String res, Object... args) {
            return new Note("@" + titleRes, res, null, args, false);
        }

        /** A card with a text the adapter made itself; {@code rowTitle} = titled with the pressed row's title. */
        public static Note text(CharSequence text, boolean rowTitle) {
            return new Note(rowTitle ? ROW_TITLE : null, null, text, null, false);
        }

        /** A card with a ready title and text. */
        public static Note text(CharSequence title, CharSequence text) {
            return new Note(title == null ? null : "=" + title, null, text, null, false);
        }

        /** A toast with the text of string resource {@code res}. */
        public static Note toast(String res) { return new Note(null, res, null, null, true); }

        @Override public String toString() { return (res != null ? res : String.valueOf(text)) + (toast ? " (toast)" : ""); }
    }

    /** A stock question: title, message, the yes button (string resource names; the no button is Cancel). */
    final class Confirm {
        public final String title, message, ok;
        /** The stock dialog starts on its yes button; else on Cancel. */
        public final boolean okFirst;
        /** Format arguments of {@link #message}. */
        public final Object[] args;

        public Confirm(String title, String message, String ok) { this(title, message, ok, false); }

        public Confirm(String title, String message, String ok, boolean okFirst, Object... args) {
            this.title = title;
            this.message = message;
            this.ok = ok;
            this.okFirst = okFirst;
            this.args = args;
        }

        @Override public String toString() { return title + "/" + message + "/" + ok; }
    }

    // ================================================================== live values (optional)

    /**
     * Optional, for an adapter whose values change by themselves while a page is open: the menu
     * says which section page is on screen, and the adapter may send fresh values of that page's rows to
     * {@code live} (a partial state: only the features it names change) until the next call. An adapter uses it for the
     * level angles (INFO rows): the stock angle dialog's calls run only while the keystone page is open, and the
     * angles are read again every 500 ms there. Main thread; {@code live} is null when {@code section} is null.
     */
    interface Live {
        /** {@code section} (a MenuSpec section) is on screen now; null: the card or no menu at all. */
        void onScreen(String section, Consumer<MenuState> live);
    }

    // ================================================================== stored lens positions (optional)

    /**
     * Optional, for an adapter whose stock keeps stored lens positions (the lens memory list behind the zoom.memory
     * row): the same vendor calls, in the same order, its own list page sends, for a caller without the page (the
     * network API: panel/MenuRemote). Every method blocks on the caller's thread, never the main thread, except
     * {@link #lensBusy}.
     */
    interface LensPositions {
        /** {@link Result#reason} of a move refused while another one runs (one at a time, the page's and the API's). */
        String MOVING = "lens_moving";
        /** {@link #lensBusy}: a lens, keystone or focus screen of the projector holds the motors now. */
        String SCREEN_OPEN = "screen_open";
        /** {@link #lensBusy}: the eye protection covers the picture, or nobody can say that it does not. */
        String EYE_PROTECTION = "eye_protection";

        /** The stored positions as the page reads them when it opens; null when they could not be read. */
        LensList lensList();

        /** Main thread, cheap: why no move may start now ({@link #SCREEN_OPEN}, {@link #EYE_PROTECTION}), or null. */
        String lensBusy();

        /**
         * Moves the lens to the stored position {@code id} as OK on that row of the page does (DONE once the vendor
         * answered: the lens stopped), {@link #MOVING} refused while another move runs, FAILED when the vendor refused.
         */
        Result lensRecall(int id);
    }

    // ================================================================== lens steps (optional)

    /**
     * Optional, for an adapter that steps a lens motor without its screen (the network API's one-call lens commands:
     * panel/MenuRemote): each step sends the vendor calls one short press on that motor's own screen sends, inside the
     * motor's own limits, and leaves the vendor as that screen leaves it when it closes. The shared pulse timing is
     * {@link LensPulse}. {@link #lensStep} blocks on the caller's thread, never the main thread; {@link #lensBusy} is
     * the main thread's, as in {@link LensPositions}.
     */
    interface LensSteps {
        /** The motors. {@link #SHIFT_FINE}: the lens shift in the small steps of its screen, for a lens whose motor counts them. */
        String FOCUS = "focus", ZOOM = "zoom", SHIFT = "shift", SHIFT_FINE = "shift_fine";
        /** The directions: focus, zoom (the picture's size), shift (where the picture goes). */
        String NEAR = "near", FAR = "far", BIGGER = "bigger", SMALLER = "smaller", UP = "up", DOWN = "down",
                LEFT = "left", RIGHT = "right";
        /** {@link Result#reason} of a step refused because the motor stands at the end of its travel. */
        String AT_END = "at_end";

        /** The motors this unit steps (any thread, cheap): a subset of {@link #FOCUS}, {@link #ZOOM}, {@link #SHIFT}, {@link #SHIFT_FINE}. */
        Set<String> lensMotors();

        /** Main thread, cheap: why no step may start now, also none of a corner ({@link LensPositions#SCREEN_OPEN}, {@link LensPositions#EYE_PROTECTION}), or null. */
        String lensBusy();

        /**
         * {@code steps} steps of {@code motor} towards {@code dir}: DONE once the motor stopped, {@link #AT_END} refused
         * when it stood at the end before the first step, FAILED when the vendor refused or a direction is unknown.
         * {@link LensPositions#EYE_PROTECTION} refused when that came up before the last step: it is asked before each one.
         */
        Result lensStep(String motor, String dir, int steps);
    }

    // ================================================================== the four corners (optional)

    /** The four corners of the manual keystone without its screen, for the network API; null where the adapter has none. Main thread, cheap. */
    default CornerMoves corners() { return null; }

    /**
     * What {@link #corners} can do: the calls of the screen of the corners, in its order and inside its limits. Both methods block on the
     * caller's thread, never the main thread. Whether something may move now says {@link LensSteps#lensBusy}, for the corners too; the eye
     * protection is asked again right before the corner goes out.
     */
    interface CornerMoves {
        /** {@link Result#reason} of a step while the corners stand where no key may move them: the reset of that screen comes first. */
        String RESET_FIRST = "reset_first";

        /** The corners that the vendor holds now, null when they could not be read. */
        Projector.Corners corners();

        /**
         * {@code corner} (Projector.CORNERS) goes {@code steps} pixels towards {@code dir} ({@link LensSteps#UP} and the others): DONE once the
         * vendor has it there, {@link LensSteps#AT_END} or {@link #RESET_FIRST} refused when it stayed where it was, FAILED when the vendor did not take it.
         */
        Result cornerStep(String corner, String dir, int steps);
    }

    /** The stored lens positions in the vendor's order, the one the lens stands on (-1: none) and a move running. */
    final class LensList {
        public final List<Integer> ids;
        public final List<String> names;
        public final int current;
        public final boolean moving;

        public LensList(List<Integer> ids, List<String> names, int current, boolean moving) {
            this.ids = ids;
            this.names = names;
            this.current = current;
            this.moving = moving;
        }

        @Override public String toString() {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < ids.size(); i++) b.append(i == 0 ? "" : ", ").append(ids.get(i)).append(':').append(names.get(i));
            return "[" + b + "] at " + current + (moving ? " moving" : "");
        }
    }

    /** Outcome of {@link #set} and {@link #run}. */
    final class Result {
        public final ResultKind kind;
        /** For REFUSED: the string resource name of the note to show (null: no note). */
        public final String reason;
        /** The state read back after the write (null when nothing could be read). */
        public final MenuState after;
        /** A note to show (a refusal with arguments or a title, or what a DONE change did); null = none. */
        public final Note note;
        /** For ASK: the question; yes calls {@link #setConfirmed}. */
        public final Confirm confirm;
        /** The value of the row alone, read after the write by a {@link ValueSource} that has it; null: see {@link #after}. */
        public final String now;

        public Result(ResultKind kind, String reason, MenuState after) { this(kind, reason, after, null, null, null); }

        private Result(ResultKind kind, String reason, MenuState after, Note note, Confirm confirm, String now) {
            this.kind = kind;
            this.reason = reason;
            this.after = after;
            this.note = note;
            this.confirm = confirm;
            this.now = now;
        }

        public static Result done(MenuState after) { return new Result(ResultKind.DONE, null, after); }
        /** Done, and the menu shows {@code note} (what the change did, as stock tells it). */
        public static Result done(MenuState after, Note note) { return new Result(ResultKind.DONE, null, after, note, null, null); }
        /** Done, and the row of the app reads {@code now}. */
        public static Result reads(String now) { return new Result(ResultKind.DONE, null, null, null, null, now); }
        public static Result refused(String reason, MenuState after) { return new Result(ResultKind.REFUSED, reason, after); }
        /** Refused with a formatted or titled note (stock notes with arguments). */
        public static Result refusedWith(Note note, MenuState after) {
            return new Result(ResultKind.REFUSED, note == null ? null : note.res, after, note, null, null);
        }
        public static Result failed(MenuState after) { return new Result(ResultKind.FAILED, null, after); }
        public static Result notReady() { return new Result(ResultKind.NOT_READY, null, null); }
        /** Ask {@code c} first (a question that needed the device); yes calls {@link #setConfirmed}. */
        public static Result ask(Confirm c, MenuState after) { return new Result(ResultKind.ASK, null, after, null, c, null); }

        /** The same outcome with another read-back. */
        public Result with(MenuState after) { return new Result(kind, reason, after, note, confirm, now); }

        @Override public String toString() {
            return kind + (reason == null ? "" : "(" + reason + ")")
                    + (note == null || note.res != null && note.res.equals(reason) ? "" : " note " + note)
                    + (confirm == null ? "" : " ask " + confirm);
        }
    }
}
