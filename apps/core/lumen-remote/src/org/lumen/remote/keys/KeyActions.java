// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Projector actions a key can do instead of opening an app (KeyTable ACTION_*, vendors/<vendor>/remotes/key_actions.tsv): the
 * functions of the stock custom keys that Lumen has. An action presses the Lumen key that does it, so the model's own
 * global-key route runs it (input chooser, HDMI, keystone, focus, quick settings), or sends its intent to the projector
 * app for a function no key has (3D: the shared 3D window answers it). A table row adds an action, no code here.
 * Actions that exist only at run time (one per row of the professional settings page, lumen-menu ProKeys) come from
 * the app's {@link More}: listed after the table's, saved as do:&lt;their own prefix&gt;, run by it.
 */
public final class KeyActions {
    public static final String PREFIX = "do:";
    /** The signal panel's action id (key_actions.tsv), any remote key the user assigns it. */
    static final String SIGNAL = "signal";

    /**
     * Actions another module of the projector app offers at run time (lumen-menu ProKeys: a row of the model's
     * professional settings page), each saved as {@code do:<prefix()><its key>}. Main thread.
     */
    public interface More {
        /** The part after "do:" every value of this module starts with ("pro:"). */
        String prefix();

        /** The actions this projector offers now, in order: value (do:...) and text. */
        List<KeyApp> list(Context c);

        /** The text of one of its values, null when the projector has no such action now. */
        String label(Context c, String value);

        /** The icon name of one of its values (lumen_ic_&lt;name&gt; of apps/core/lumen-icons, KeyIcons.id). */
        String icon(String value);

        /** Runs one of its values (the key's short press). */
        void run(Context c, String value);

        /** A value of it that is kept and does not act for now, a row of a module that is switched off: the key works as before. */
        default boolean off(Context c, String value) { return false; }

        /** Where its actions come in the list: lower first (the professional page's rows 0, the Store modules' rows 1). */
        default int rank() { return 0; }
    }

    private static final java.util.List<More> MORE = new java.util.concurrent.CopyOnWriteArrayList<>();

    private KeyActions() {}

    /**
     * One more source of run-time actions (lumen-menu ProKeys: the professional page's rows; AddOnRows: the rows of Store
     * modules), listed by {@link More#rank()} after the table's; a source of the same prefix is replaced. Never drops
     * another source: the projector app of one family registered the modules' rows before the professional page's, and
     * a "set" there took every Store module's row off the list (Full frame to black and
     * Dynamic laser could no longer go on a remote button).
     */
    public static void addMore(More m) {
        if (m == null) return;
        for (More x : MORE) if (x.prefix().equals(m.prefix())) MORE.remove(x);
        MORE.add(m);
    }

    /** The sources in list order (rank, then the order they came in). */
    static List<More> sources() {
        List<More> out = new ArrayList<>(MORE);
        out.sort(java.util.Comparator.comparingInt(More::rank));
        return out;
    }

    /** Takes the source of {@code prefix} away (host tests). */
    static void removeMore(String prefix) {
        for (More x : MORE) if (x.prefix().equals(prefix)) MORE.remove(x);
    }

    /** The module that owns {@code value} (do:&lt;its prefix&gt;...), else null. */
    private static More moreOf(String value) {
        if (value == null) return null;
        for (More m : MORE) if (value.startsWith(PREFIX + m.prefix())) return m;
        return null;
    }

    /** A saved action of the table or of the app's run-time actions. */
    static boolean off(Context c, String value) {
        More m = index(value) < 0 ? moreOf(value) : null;
        return m != null && m.off(c, value);
    }

    static boolean known(String value) {
        return index(value) >= 0 || moreOf(value) != null;
    }

    /** Icon name of a run-time action (KeyIcons.id), null for a table action or none. */
    static String moreIcon(String value) {
        More m = moreOf(value);
        return m == null ? null : m.icon(value);
    }

    static boolean isAction(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    /** Index in KeyTable of a saved do:<id>, -1 = none. */
    static int index(String value) {
        if (!isAction(value)) return -1;
        String id = value.substring(PREFIX.length());
        for (int i = 0; i < KeyTable.ACTION_IDS.length; i++) if (KeyTable.ACTION_IDS[i].equals(id)) return i;
        return -1;
    }

    /**
     * The actions this projector has, in table order: an HDMI action only with that many HDMI inputs, an action of a
     * feature only where the device profile has it (KeyFeatures).
     */
    static List<KeyApp> available(Context c) {
        int hdmi = hdmiInputs(c);
        Set<String> features = KeyFeatures.of(c);
        List<KeyApp> out = new ArrayList<>();
        Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < KeyTable.ACTION_IDS.length; i++) {
            if (KeyTable.ACTION_HDMI[i] > hdmi) continue;
            if (KeyTable.ACTION_FEATURE[i] != null && !features.contains(KeyTable.ACTION_FEATURE[i])) continue;
            out.add(new KeyApp(PREFIX + KeyTable.ACTION_IDS[i], KeyNames.action(c, i)));
        }
        for (More m : sources()) {
            try {
                for (KeyApp a : m.list(c)) if (seen.add(a.pkg)) out.add(a);   // one row offered once (its first place)
            } catch (Throwable t) {
                Log.w(KeyBinds.TAG, "run-time actions: " + t);
            }
        }
        return out;
    }

    static String label(Context c, String value) {
        int i = index(value);
        if (i >= 0) return KeyNames.action(c, i);
        More m = moreOf(value);
        String l = m == null ? null : m.label(c, value);
        return l != null ? l : value;
    }

    /** Runs the action: presses its key (DOWN and UP) or sends its intent. False when unknown or not sent. */
    static boolean run(Context c, String value) {
        int i = index(value);
        More m = i < 0 ? moreOf(value) : null;
        if (m != null) {
            try {
                m.run(c, value);
                Log.i(KeyBinds.TAG, "action " + value);
                return true;
            } catch (Throwable t) {
                Log.w(KeyBinds.TAG, "action " + value + ": " + t);
                return false;
            }
        }
        if (i < 0) return false;
        if (KeyTable.ACTION_INTENT[i] != null) return send(c, value, KeyTable.ACTION_INTENT[i]);
        int code = KeyTable.ACTION_CODES[i];
        try {
            InputManager im = c.getSystemService(InputManager.class);
            long now = SystemClock.uptimeMillis();
            boolean ok = im.injectInputEvent(event(now, KeyEvent.ACTION_DOWN, code), InputManager.INJECT_INPUT_EVENT_MODE_ASYNC)
                    && im.injectInputEvent(event(now, KeyEvent.ACTION_UP, code), InputManager.INJECT_INPUT_EVENT_MODE_ASYNC);
            Log.i(KeyBinds.TAG, "action " + value + " -> key " + code + (ok ? "" : " not sent"));
            return ok;
        } catch (Throwable t) {
            Log.w(KeyBinds.TAG, "action " + value + ": " + t);
            return false;
        }
    }

    /** The intent to the projector app itself: its activity when one answers, else a broadcast to its receiver. */
    private static boolean send(Context c, String value, String action) {
        try {
            Intent i = new Intent(action).setPackage(c.getPackageName());
            if (c.getPackageManager().resolveActivity(i, 0) != null) {
                c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else {
                c.sendBroadcast(i);
            }
            Log.i(KeyBinds.TAG, "action " + value + " -> " + action);
            return true;
        } catch (Throwable t) {
            Log.w(KeyBinds.TAG, "action " + value + ": " + t);
            return false;
        }
    }

    private static KeyEvent event(long now, int action, int code) {
        return new KeyEvent(now, now, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD);
    }

    /** HDMI inputs of the TV input list (the ports, not the devices behind them). */
    static int hdmiInputs(Context c) {
        try {
            TvInputManager tim = c.getSystemService(TvInputManager.class);
            if (tim == null) return 0;
            int n = 0;
            for (TvInputInfo info : tim.getTvInputList()) {
                if (info.getType() == TvInputInfo.TYPE_HDMI && info.getParentId() == null) n++;
            }
            return n;
        } catch (Throwable t) {
            Log.w(KeyBinds.TAG, "inputs: " + t);
            return 0;
        }
    }
}
