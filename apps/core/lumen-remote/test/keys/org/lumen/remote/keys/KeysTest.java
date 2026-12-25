// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Intent;
import android.graphics.Canvas;
import android.util.Log;
import android.view.KeyEvent;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import javax.imageio.ImageIO;

import org.lumen.ui.TvFocus;

/**
 * Host tests of "Remote buttons" (apps/core/lumen-remote keys): which keys may change (from the generated table), the
 * saved choices and the old app slots, the one handler (short press opens, held asks, a gone app falls back and
 * loses the key, keys while the screen is open or waiting), the keyboard filter list and the screen itself.
 *   java ... org.lumen.remote.keys.KeysTest MODULE_DIR [PNG_DIR]
 */
public final class KeysTest {
    private static int pass, fail;
    private static File module;

    static final int TV_TERRESTRIAL_DIGITAL = 236, TV_SATELLITE = 237, TV_SATELLITE_BS = 238, TV_SATELLITE_CS = 239,
            AMBIENT = 240, SHORTCUT = 232, MACRO_1 = 313, MACRO_4 = 316, F5 = 135, EXPLORER = 64,
            SETTINGS = 176, GEAR_HOLD = 257, SEARCH = 84, FOCUS = 80, FOCUS_HOLD = 256, KEY_A = 29, KEY_7 = 14,
            MEDIA_PLAY_PAUSE = 85, TV_INPUT = 178, TV_NETWORK = 241, MACRO_2 = 314, MACRO_3 = 315;
    static final String YT = "com.google.android.youtube.tv", KINO = "ru.kinopoisk.tv", NETFLIX = "com.netflix.ninja",
            PLAY = "org.lumen.kino";

    public static void main(String[] a) throws Exception {
        module = new File(a[0]);
        rules();
        names();
        store();
        handler();
        keyboard();
        filterList();
        actions();
        more();
        threeD();
        hold();
        screen();
        lowBattery();
        if (a.length > 1) render(new File(a[1]));
        System.out.println("keys: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    static void ok(String what, boolean cond) {
        if (cond) pass++; else { fail++; System.out.println("FAIL " + what); }
    }

    // ------------------------------------------------------------------ which keys

    static void rules() {
        int[] owner = {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_BACK,
                SETTINGS, GEAR_HOLD, SEARCH, FOCUS, FOCUS_HOLD, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_STB_POWER,
                KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE};
        for (int c : owner) {
            ok("the maintainer's fixed key " + c + " is fixed in the table", KeyRules.fixed(c));
            ok("the maintainer's fixed key " + c + " is never offered", !KeyRules.bindable(c));
        }
        for (int c : new int[] {236, 235, TV_SATELLITE, TV_SATELLITE_BS, TV_SATELLITE_CS, AMBIENT, SHORTCUT, MACRO_1, 314, 315, MACRO_4}) {
            ok("remote shortcut key " + c + " may change", KeyRules.bindable(c));
            ok("remote shortcut key " + c + " is a remote key", KeyRules.remote(c));
        }
        for (int f = 131; f <= 142; f++) {
            ok("F" + (f - 130) + " may change", KeyRules.bindable(f));
            ok("F" + (f - 130) + " is a keyboard key", !KeyRules.remote(f));
        }
        for (int c : new int[] {EXPLORER, 65, 174, 207, 208, 209, 210}) ok("launch key " + c + " may change", KeyRules.bindable(c) && !KeyRules.remote(c));
        for (int c : new int[] {KEY_A, KEY_7, 7, 16, 62, MEDIA_PLAY_PAUSE, TV_INPUT, TV_NETWORK, 0, -1, 9999}) {
            ok("key " + c + " (letter, digit, media, system or unknown) is never offered", !KeyRules.bindable(c));
        }
        ok("unbound app key keeps its host action", KeyRules.unbound(TV_SATELLITE) == KeyUnbound.HOST);
        ok("unbound shortcut key opens the app list", KeyRules.unbound(SHORTCUT) == KeyUnbound.ALL_APPS);
        ok("unbound custom key asks which app", KeyRules.unbound(MACRO_1) == KeyUnbound.PICK);
        ok("app key 4 is named by its logo, no number", "mango".equals(KeyRules.name(TV_SATELLITE_BS)) && KeyRules.number(TV_SATELLITE_BS) == 0);
        ok("F5 is named f 5", "f".equals(KeyRules.name(F5)) && KeyRules.number(F5) == 5);
        for (int c : KeyRules.codes()) ok("every offered key has a text: " + KeyRules.label(c), KeyNames.id(KeyRules.name(c)) != 0);
    }

    /** Each key by what is printed on it (keys.tsv name: stock evidence), the keyboard keys by their own label. */
    static void names() throws Exception {
        Object[][] want = {
                {235, "Кнопка Youku", "Youku button"}, {TV_TERRESTRIAL_DIGITAL, "Кнопка Tencent Video", "Tencent Video button"},
                {TV_SATELLITE, "Кнопка iQIYI", "iQIYI button"}, {TV_SATELLITE_BS, "Кнопка Mango TV", "Mango TV button"},
                {TV_SATELLITE_CS, "Кнопка bilibili", "bilibili button"}, {AMBIENT, "Кнопка заставки", "Screensaver button"},
                {SHORTCUT, "Кнопка быстрого доступа", "Shortcut button"},
                {MACRO_1, "Кнопка быстрого доступа 1", "Shortcut button 1"}, {MACRO_4, "Кнопка быстрого доступа 4", "Shortcut button 4"},
                {F5, "Клавиша F5", "F5 key"}, {EXPLORER, "Клавиша браузера", "Browser key"}};
        FakeContext ru = ctx("ru"), en = ctx("");
        for (Object[] w : want) {
            int code = (Integer) w[0];
            ok("key " + code + " is named " + w[1], w[1].equals(KeyNames.key(ru, code)));
            ok("key " + code + " is named " + w[2], w[2].equals(KeyNames.key(en, code)));
        }
        ok("the iQIYI and bilibili names are the Z9X texts the owner already had", "Кнопка iQIYI".equals(KeyNames.key(ru, TV_SATELLITE))
                && "Кнопка bilibili".equals(KeyNames.key(ru, TV_SATELLITE_CS)));
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int c : KeyRules.codes()) ok("one name per key: " + KeyNames.key(en, c), seen.add(KeyNames.key(en, c)));
    }

    // ------------------------------------------------------------------ saved choices

    static void store() throws Exception {
        FakeContext c = ctx("");
        KeyBinds b = KeyBinds.of(c);
        ok("nothing bound at first", b.bound().length == 0 && b.app(TV_SATELLITE) == null);
        ok("bind an app key", b.set(TV_SATELLITE_BS, KINO) && KINO.equals(b.app(TV_SATELLITE_BS)));
        ok("a fixed key is refused", !b.set(SETTINGS, KINO) && b.app(SETTINGS) == null);
        ok("an unknown key is refused", !b.set(KEY_A, KINO) && b.app(KEY_A) == null);
        b.set(F5, NETFLIX);
        ok("bound keys in table order", Arrays.equals(b.bound(), new int[] {F5, TV_SATELLITE_BS}));
        ok("a keyboard key is bound", b.anyKeyboard());
        ok("kept after a restart (new store, same prefs)", KINO.equals(KeyBinds.of(c).app(TV_SATELLITE_BS)));
        // a removed Store module: every key that pressed one of its rows is back as before, the others stay (AddOnRows)
        KeyBinds.of(c).set(TV_SATELLITE, "do:mod:org.lumen.module.x/flag");
        KeyBinds.of(c).forget("do:mod:org.lumen.module.x/");
        ok("a removed module's key is back as before", KeyBinds.of(c).app(TV_SATELLITE) == null);
        ok("the other keys stay", KINO.equals(KeyBinds.of(c).app(TV_SATELLITE_BS)));
        b.set(TV_SATELLITE_BS, null);
        ok("as before clears", b.app(TV_SATELLITE_BS) == null && Arrays.equals(b.bound(), new int[] {F5}));
        b.set(TV_SATELLITE, YT);
        b.clearAll();
        ok("reset all", b.bound().length == 0 && !b.anyKeyboard());

        FakeContext old = ctx("");
        old.getSharedPreferences(KeyBinds.OLD_PREFS, 0).edit().putString("slot3", KINO).putString("slot4", NETFLIX).apply();
        KeyBinds m = KeyBinds.of(old);
        ok("old slot 3 -> TV_SATELLITE and the key that followed it", KINO.equals(m.app(TV_SATELLITE)) && KINO.equals(m.app(TV_TERRESTRIAL_DIGITAL)));
        ok("old slot 4 -> TV_SATELLITE_BS and TV_SATELLITE_CS", NETFLIX.equals(m.app(TV_SATELLITE_BS)) && NETFLIX.equals(m.app(TV_SATELLITE_CS)));
        ok("old slots removed", old.getSharedPreferences(KeyBinds.OLD_PREFS, 0).getString("slot3", null) == null);
        m.set(TV_SATELLITE, null);
        ok("taken over once: a cleared key stays cleared", KeyBinds.of(old).app(TV_SATELLITE) == null);
    }

    // ------------------------------------------------------------------ the handler

    static KeyEvent down(int code) { return new KeyEvent(KeyEvent.ACTION_DOWN, code, 0, false); }

    static KeyEvent repeat(int code, int n) { return new KeyEvent(KeyEvent.ACTION_DOWN, code, n, false); }

    static KeyEvent up(int code) { return new KeyEvent(KeyEvent.ACTION_UP, code, 0, false); }

    static KeyEvent cancel(int code) { return new KeyEvent(KeyEvent.ACTION_UP, code, 0, true); }

    static boolean picker(Intent i, int code) {
        return i != null && KeyBindActivity.class.getName().equals(i.cls) && i.getIntExtra(KeyBindActivity.EXTRA_CODE, -9) == code;
    }

    static void handler() throws Exception {
        FakeContext c = apps(ctx(""));
        ok("unbound app key: DOWN goes on to the receiver", !KeyBind.onGlobalKey(c, down(TV_SATELLITE), true));
        ok("unbound app key: UP goes on to the receiver", !KeyBind.onGlobalKey(c, up(TV_SATELLITE), true));
        ok("unbound app key: nothing started here", c.started.isEmpty());
        ok("a fixed key is never taken", !KeyBind.onGlobalKey(c, down(SETTINGS), true) && !KeyBind.onGlobalKey(c, up(SETTINGS), true));

        KeyBinds.of(c).set(TV_SATELLITE_BS, PLAY);
        ok("bound key: DOWN taken", KeyBind.onGlobalKey(c, down(TV_SATELLITE_BS), true));
        ok("bound key: nothing opens at DOWN", c.started.isEmpty());
        ok("bound key: UP taken", KeyBind.onGlobalKey(c, up(TV_SATELLITE_BS), true));
        Intent i = c.last();
        ok("bound key: UP opens the app (TV entry, new task)", i != null && PLAY.equals(i.pkg) && i.categories.contains("tv")
                && (i.flags & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
        KeyBinds.of(c).set(TV_SATELLITE_CS, KINO);
        KeyBind.onGlobalKey(c, down(TV_SATELLITE_CS), true);
        KeyBind.onGlobalKey(c, up(TV_SATELLITE_CS), true);
        ok("an app without a TV entry opens through its normal entry", c.last() != null && KINO.equals(c.last().pkg) && c.last().categories.contains("phone"));
        KeyBinds.of(c).set(TV_SATELLITE, NETFLIX);
        KeyBind.onGlobalKey(c, down(TV_SATELLITE), true);
        KeyBind.onGlobalKey(c, up(TV_SATELLITE), true);
        ok("an app with both entries opens through its TV entry", c.last() != null && NETFLIX.equals(c.last().pkg) && c.last().categories.contains("tv"));
        KeyBinds.of(c).set(TV_SATELLITE, null);
        c.started.clear();
        c.dreams.dreaming = true;
        KeyBind.onGlobalKey(c, down(TV_SATELLITE_BS), true);
        KeyBind.onGlobalKey(c, up(TV_SATELLITE_BS), true);
        ok("a running screen saver ends before the app opens", c.dreams.stops == 1 && c.started.size() == 1);
        c.started.clear();
        ok("canceled press: taken", KeyBind.onGlobalKey(c, down(TV_SATELLITE_BS), true) && KeyBind.onGlobalKey(c, cancel(TV_SATELLITE_BS), true));
        ok("canceled press: nothing opens", c.started.isEmpty());

        KeyBind.onGlobalKey(c, down(TV_SATELLITE_BS), true);
        ok("held key: the repeat is taken", KeyBind.onGlobalKey(c, repeat(TV_SATELLITE_BS, 1), true));
        ok("held key: asks which app (the screen on this key)", picker(c.last(), TV_SATELLITE_BS));
        ok("held key: later repeats taken", KeyBind.onGlobalKey(c, repeat(TV_SATELLITE_BS, 2), true));
        c.started.clear();
        ok("held key: UP taken, the app does not open", KeyBind.onGlobalKey(c, up(TV_SATELLITE_BS), true) && c.started.isEmpty());
        KeyBind.onGlobalKey(c, down(AMBIENT), true);
        KeyBind.onGlobalKey(c, repeat(AMBIENT, 1), true);
        ok("held unbound key also asks which app", picker(c.last(), AMBIENT));
        ok("held unbound key: its own UP action is not run", KeyBind.onGlobalKey(c, up(AMBIENT), true));

        c.started.clear();
        c.pm.apps.remove(PLAY);
        TvFocus.SHOWN.clear();
        ok("gone app: DOWN goes on to the receiver (as before)", !KeyBind.onGlobalKey(c, down(TV_SATELLITE_BS), true));
        ok("gone app: the key loses it", KeyBinds.of(c).app(TV_SATELLITE_BS) == null);
        ok("gone app: the user is told", TvFocus.SHOWN.size() == 1 && TvFocus.SHOWN.get(0).contains("removed"));
        ok("gone app: UP goes on to the receiver", !KeyBind.onGlobalKey(c, up(TV_SATELLITE_BS), true) && c.started.isEmpty());

        FakeContext r = apps(ctx(""));
        KeyBinds.of(r).set(TV_SATELLITE, YT);
        KeyBind.onGlobalKey(r, down(TV_SATELLITE), true);
        r.pm.apps.remove(YT);
        ok("app gone between DOWN and UP: UP goes on to the receiver", !KeyBind.onGlobalKey(r, up(TV_SATELLITE), true));
        ok("app gone between DOWN and UP: the key loses it", KeyBinds.of(r).app(TV_SATELLITE) == null);

        FakeContext s = apps(ctx(""));
        KeyBinds.of(s).set(TV_SATELLITE, YT);
        ok("setup not done: a bound key goes on to the receiver (its own setup rule)", !KeyBind.onGlobalKey(s, down(TV_SATELLITE), false)
                && !KeyBind.onGlobalKey(s, up(TV_SATELLITE), false) && s.started.isEmpty());
        ok("setup not done: the custom key does nothing", KeyBind.onGlobalKey(s, down(MACRO_1), false)
                && KeyBind.onGlobalKey(s, up(MACRO_1), false) && s.started.isEmpty());

        FakeContext u = apps(ctx(""));
        KeyBind.onGlobalKey(u, down(SHORTCUT), true);
        KeyBind.onGlobalKey(u, up(SHORTCUT), true);
        Intent all = u.last();
        ok("unbound shortcut key: the home app's app list", all != null && Intent.ACTION_ALL_APPS.equals(all.action)
                && "org.lumen.home".equals(all.pkg));
        u.started.clear();
        ok("unbound custom key: DOWN taken", KeyBind.onGlobalKey(u, down(MACRO_4), true));
        ok("unbound custom key: UP asks which app", KeyBind.onGlobalKey(u, up(MACRO_4), true) && picker(u.last(), MACRO_4));
        KeyBinds.of(u).set(MACRO_4, NETFLIX);
        u.started.clear();
        KeyBind.onGlobalKey(u, down(MACRO_4), true);
        KeyBind.onGlobalKey(u, up(MACRO_4), true);
        ok("bound custom key opens its app (cross-model: any remote that sends MACRO_4)", u.last() != null && NETFLIX.equals(u.last().pkg));

        FakeContext o = apps(ctx(""));
        KeyBinds.of(o).set(TV_SATELLITE, YT);
        KeyBind.screenOpen(true);
        ok("screen open: a bound key is taken", KeyBind.onGlobalKey(o, down(TV_SATELLITE), true) && KeyBind.onGlobalKey(o, up(TV_SATELLITE), true));
        ok("screen open: and opens nothing", o.started.isEmpty());
        ok("screen open: the gear still goes on", !KeyBind.onGlobalKey(o, down(SETTINGS), true));
        List<Integer> got = new ArrayList<>();
        KeyBind.capture(got::add);
        ok("waiting: the gear is taken", KeyBind.onGlobalKey(o, down(SETTINGS), true) && KeyBind.onGlobalKey(o, up(SETTINGS), true));
        ok("waiting: the microphone and focus keys are taken", KeyBind.onGlobalKey(o, down(SEARCH), true) && KeyBind.onGlobalKey(o, down(FOCUS), true));
        ok("waiting: a bound key is taken", KeyBind.onGlobalKey(o, down(TV_SATELLITE), true) && KeyBind.onGlobalKey(o, up(TV_SATELLITE), true));
        ok("waiting: the screen got each first DOWN once", got.equals(Arrays.asList(SETTINGS, SEARCH, FOCUS, TV_SATELLITE)));
        ok("waiting: power goes on (it always works)", !KeyBind.onGlobalKey(o, down(KeyEvent.KEYCODE_STB_POWER), true)
                && !KeyBind.onGlobalKey(o, down(KeyEvent.KEYCODE_POWER), true));
        ok("waiting: nothing opened", o.started.isEmpty());
        KeyBind.screenOpen(false);
        ok("screen closed: no capture left", KeyBind.onGlobalKey(o, down(SETTINGS), true) == false);
        KeyBind.onGlobalKey(o, up(SETTINGS), true);
        KeyBind.onGlobalKey(o, down(TV_SATELLITE), true);
        KeyBind.onGlobalKey(o, up(TV_SATELLITE), true);
        ok("screen closed: the bound key opens its app again", o.last() != null && YT.equals(o.last().pkg));
    }

    static void keyboard() throws Exception {
        FakeContext c = apps(ctx(""));
        ok("keyboard F5 without an app passes to the app in front", !KeyBind.onFilterKey(c, down(F5)) && !KeyBind.onFilterKey(c, up(F5)));
        ok("a letter passes", !KeyBind.onFilterKey(c, down(KEY_A)));
        ok("a remote key passes the filter (it has its own route)", !KeyBind.onFilterKey(c, down(TV_SATELLITE)));
        KeyBinds.of(c).set(F5, NETFLIX);
        ok("bound F5: DOWN taken", KeyBind.onFilterKey(c, down(F5)) && c.started.isEmpty());
        ok("bound F5: UP opens the app", KeyBind.onFilterKey(c, up(F5)) && c.last() != null && NETFLIX.equals(c.last().pkg));
        c.started.clear();
        KeyBind.onFilterKey(c, down(F5));
        ok("bound F5 held: no picker for keyboard keys", KeyBind.onFilterKey(c, repeat(F5, 1)) && c.started.isEmpty());
        KeyBind.onFilterKey(c, up(F5));
        KeyBinds.of(c).set(EXPLORER, YT);
        c.started.clear();
        KeyBind.onFilterKey(c, down(EXPLORER));
        KeyBind.onFilterKey(c, up(EXPLORER));
        ok("bound browser key opens its app instead of the browser", c.last() != null && YT.equals(c.last().pkg));
        c.started.clear();
        KeyBind.screenOpen(true);
        ok("screen open: a bound keyboard key passes to the screen and opens nothing",
                !KeyBind.onFilterKey(c, down(F5)) && !KeyBind.onFilterKey(c, up(F5)) && c.started.isEmpty());
        List<Integer> got = new ArrayList<>();
        KeyBind.capture(got::add);
        ok("waiting: a keyboard launch key goes to the screen", KeyBind.onFilterKey(c, down(EXPLORER)) && got.equals(Arrays.asList(EXPLORER)));
        ok("waiting: an arrow passes to the screen itself", !KeyBind.onFilterKey(c, down(KeyEvent.KEYCODE_DPAD_UP)));
        KeyBind.screenOpen(false);
    }

    static void filterList() throws Exception {
        String me = "org.lumen.projector/org.lumen.remote.keys.KeyFilterService";
        ok("filter on in an empty list", KeyFilter.edit(null, me, true).equals(me));
        ok("filter on keeps the other services first", KeyFilter.edit("a/.A:b/.B", me, true).equals("a/.A:b/.B:" + me));
        ok("filter on twice adds it once", KeyFilter.edit("a/.A:" + me, me, true).equals("a/.A:" + me));
        ok("filter off removes only it", KeyFilter.edit("a/.A:" + me + ":b/.B", me, false).equals("a/.A:b/.B"));
        ok("filter off on an empty list", KeyFilter.edit("", me, false).isEmpty());
        FakeContext c = apps(ctx(""));
        KeyBinds.of(c).set(F5, NETFLIX);
        KeyFilter.sync(c);
        String list = c.resolver.secure.get("enabled_accessibility_services");
        ok("a keyboard key with an app turns the filter on", list != null && list.endsWith("KeyFilterService")
                && "1".equals(c.resolver.secure.get("accessibility_enabled")));
        KeyBinds.of(c).set(F5, null);
        KeyFilter.sync(c);
        ok("no keyboard key with an app: the filter is off", "".equals(c.resolver.secure.get("enabled_accessibility_services")));
    }

    // ------------------------------------------------------------------ projector actions

    static List<String> ids(List<KeyApp> l) {
        List<String> out = new ArrayList<>();
        for (KeyApp a : l) out.add(a.pkg);
        return out;
    }

    static void actions() throws Exception {
        for (int i = 0; i < KeyTable.ACTION_IDS.length; i++) {
            int code = KeyTable.ACTION_CODES[i];
            ok("action " + KeyTable.ACTION_IDS[i] + " presses a key no user may change (no loop)", !KeyRules.bindable(code));
            ok("action " + KeyTable.ACTION_IDS[i] + " has a text", KeyNames.actionId(KeyTable.ACTION_NAME[i]) != 0);
            ok("action " + KeyTable.ACTION_IDS[i] + " has its icon", KeyIcons.action("do:" + KeyTable.ACTION_IDS[i]) != 0);
        }
        for (int i = 0; i < KeyTable.ACTION_IDS.length; i++) {
            for (int j = i + 1; j < KeyTable.ACTION_IDS.length; j++) {
                boolean same = KeyIcons.action("do:" + KeyTable.ACTION_IDS[i]) == KeyIcons.action("do:" + KeyTable.ACTION_IDS[j]);
                boolean hdmi = KeyTable.ACTION_NAME[i].equals("hdmi") && KeyTable.ACTION_NAME[j].equals("hdmi");
                ok("actions " + KeyTable.ACTION_IDS[i] + " and " + KeyTable.ACTION_IDS[j] + ": " + (hdmi ? "the same HDMI icon" : "two icons"), same == hdmi);
            }
        }
        ok("an app or an unknown action has no action icon", KeyIcons.action(YT) == 0 && KeyIcons.action("do:none") == 0);
        FakeContext c = apps(ctx(""));
        ok("two HDMI ports (the device behind one is not a port)", KeyActions.hdmiInputs(c) == 2);
        ok("actions of a projector with two HDMI inputs", ids(KeyActions.available(c)).equals(Arrays.asList(
                "do:source", "do:hdmi_1", "do:hdmi_2", "do:keystone", "do:focus", "do:quick")));
        c.tv.inputs.remove(1);
        ok("one HDMI input: no HDMI 2", ids(KeyActions.available(c)).equals(Arrays.asList(
                "do:source", "do:hdmi_1", "do:keystone", "do:focus", "do:quick")));
        c.tv.inputs.clear();
        ok("no TV input list: no HDMI action", ids(KeyActions.available(c)).equals(Arrays.asList(
                "do:source", "do:keystone", "do:focus", "do:quick")));
        FakeContext three = apps(ctx("ru"));
        three.tv.inputs.add(new android.media.tv.TvInputInfo(android.media.tv.TvInputInfo.TYPE_HDMI, null));
        ok("three HDMI ports (X50 family): HDMI 3 offered right after HDMI 2", KeyActions.hdmiInputs(three) == 3
                && ids(KeyActions.available(three)).subList(1, 4).equals(Arrays.asList("do:hdmi_1", "do:hdmi_2", "do:hdmi_3"))
                && "HDMI 3".equals(KeyActions.label(three, "do:hdmi_3")) && KeyIcons.action("do:hdmi_3") == KeyIcons.action("do:hdmi_1"));
        ok("action texts", KeyActions.available(apps(ctx(""))).get(1).label.equals("HDMI 1")
                && KeyActions.label(c, "do:keystone").equals("Keystone") && KeyActions.label(ctx("ru"), "do:quick").equals("Быстрые настройки"));

        FakeContext k = apps(ctx(""));
        KeyBinds.of(k).set(MACRO_2, "do:keystone");
        ok("action key: DOWN taken, nothing pressed yet", KeyBind.onGlobalKey(k, down(MACRO_2), true) && k.input.injected.isEmpty());
        ok("action key: UP taken", KeyBind.onGlobalKey(k, up(MACRO_2), true));
        ok("action key: presses the keystone key once (DOWN, UP), opens no app", k.input.injected.size() == 2 && k.started.isEmpty());
        KeyEvent d = (KeyEvent) k.input.injected.get(0), u = (KeyEvent) k.input.injected.get(1);
        ok("the press is the keystone key of a virtual keyboard from the system", d.getKeyCode() == TV_NETWORK
                && d.getAction() == KeyEvent.ACTION_DOWN && u.getKeyCode() == TV_NETWORK && u.getAction() == KeyEvent.ACTION_UP
                && (d.getFlags() & KeyEvent.FLAG_FROM_SYSTEM) != 0 && d.getSource() == 0x101 && d.getDeviceId() == -1);
        ok("the pressed key goes on to its own route (not taken here)", !KeyBind.onGlobalKey(k, d, true) && !KeyBind.onGlobalKey(k, u, true));
        k.input.fail = true;
        TvFocus.SHOWN.clear();
        KeyBind.onGlobalKey(k, down(MACRO_2), true);
        ok("a press that cannot be sent: UP still taken", KeyBind.onGlobalKey(k, up(MACRO_2), true));
        ok("a press that cannot be sent: the key keeps its action, no gone notice", "do:keystone".equals(KeyBinds.of(k).app(MACRO_2))
                && TvFocus.SHOWN.isEmpty());
        KeyBinds.of(k).set(MACRO_3, "do:no_such_action");
        ok("an unknown saved action is dropped, the key works as before (it asks which app)",
                KeyBind.onGlobalKey(k, down(MACRO_3), true) && KeyBinds.of(k).app(MACRO_3) == null);
        KeyBind.onGlobalKey(k, up(MACRO_3), true);
        KeyBinds.of(k).set(F5, "do:focus");
        k.input.fail = false;
        k.input.injected.clear();
        KeyBind.onFilterKey(k, down(F5));
        KeyBind.onFilterKey(k, up(F5));
        ok("keyboard F5 given focus presses the focus key", k.input.injected.size() == 2 && ((KeyEvent) k.input.injected.get(0)).getKeyCode() == FOCUS);
    }

    /** The 3D action: offered only where the device profile has picture.3d, sends the intent the 3D window answers. */
    /** A run-time action module of the projector app (lumen-menu ProKeys: the professional settings rows). */
    static class FakeMore implements KeyActions.More {
        final List<String> ran = new ArrayList<>();
        final List<String> keys = new ArrayList<>(Arrays.asList("picture.gamma", "picture.dynamic_contrast"));

        @Override public String prefix() { return "pro:"; }

        @Override public List<KeyApp> list(android.content.Context c) {
            List<KeyApp> out = new ArrayList<>();
            for (String k : keys) out.add(new KeyApp("do:pro:" + k, "Professional: " + k));
            return out;
        }

        @Override public String label(android.content.Context c, String value) {
            for (String k : keys) if (("do:pro:" + k).equals(value)) return "Professional: " + k;
            return null;
        }

        @Override public String icon(String value) { return "palette"; }

        @Override public void run(android.content.Context c, String value) { ran.add(value); }
    }

    static void more() throws Exception {
        FakeContext c = apps(ctx(""));
        List<String> table = ids(KeyActions.available(c));
        FakeMore m = new FakeMore();
        KeyActions.addMore(m);
        try {
            List<String> all = ids(KeyActions.available(c));
            ok("run-time actions come after the table's, in their order", all.size() == table.size() + 2
                    && all.subList(0, table.size()).equals(table)
                    && all.subList(table.size(), all.size()).equals(Arrays.asList("do:pro:picture.gamma", "do:pro:picture.dynamic_contrast")));
            ok("a run-time action: its own text and icon", "Professional: picture.gamma".equals(KeyActions.label(c, "do:pro:picture.gamma"))
                    && KeyIcons.action("do:pro:picture.gamma") != 0 && KeyIcons.action("do:pro:picture.gamma") == KeyIcons.id("palette"));
            ok("a run-time value is an action the key keeps", KeyActions.isAction("do:pro:picture.gamma")
                    && KeyTargets.usable(c, "do:pro:picture.gamma"));
            ok("a run-time value the projector has not now keeps its text as is", "do:pro:picture.gone".equals(KeyActions.label(c, "do:pro:picture.gone")));
            FakeContext k = apps(ctx(""));
            KeyBinds.of(k).set(MACRO_2, "do:pro:picture.dynamic_contrast");
            ok("run-time action key: DOWN taken, nothing yet", KeyBind.onGlobalKey(k, down(MACRO_2), true) && m.ran.isEmpty());
            ok("run-time action key: UP taken", KeyBind.onGlobalKey(k, up(MACRO_2), true));
            ok("run-time action key: its module runs it once, no key pressed, no app opened",
                    m.ran.equals(Arrays.asList("do:pro:picture.dynamic_contrast")) && k.input.injected.isEmpty() && k.started.isEmpty());
            ok("run-time action key: the key keeps it", "do:pro:picture.dynamic_contrast".equals(KeyBinds.of(k).app(MACRO_2)));
            ok("a table action still runs as before", KeyActions.index("do:keystone") >= 0 && !KeyActions.known("do:other:x"));
        } finally {
            KeyActions.removeMore("pro:");
        }
        ok("no run-time module: only the table's actions", ids(KeyActions.available(c)).equals(table)
                && !KeyActions.known("do:pro:picture.gamma") && KeyIcons.action("do:pro:picture.gamma") == 0);
        twoSources(c, table);
    }

    /** The Store modules' rows (lumen-menu AddOnRows, prefix mod:, rank 1), as a fake. */
    static final class FakeModules implements KeyActions.More {
        final List<String> ran = new ArrayList<>();

        @Override public String prefix() { return "mod:"; }

        @Override public int rank() { return 1; }

        @Override public List<KeyApp> list(android.content.Context c) {
            // the first row also stands on the professional page (FakeMore lists it there too): offered once
            return new ArrayList<>(Arrays.asList(new KeyApp("do:mod:org.lumen.module.b/black_frame", "Full frame to black"),
                    new KeyApp("do:mod:org.lumen.module.d/dynamic_light", "Dynamic laser")));
        }

        @Override public String label(android.content.Context c, String value) { return value.substring(value.indexOf('/') + 1); }

        @Override public String icon(String value) { return "tiles"; }

        @Override public void run(android.content.Context c, String value) { ran.add(value); }
    }

    /**
     * Two run-time sources, the professional page's rows and the Store modules' rows: neither takes the other off the
     * list, in either order of registration (the MT9681 app registers the modules first: a tester could no longer give
     * Full frame to black or Dynamic laser a remote button); the page's rows first (rank), one row offered once.
     */
    static void twoSources(FakeContext c, List<String> table) throws Exception {
        for (boolean modulesFirst : new boolean[] {true, false}) {
            FakeMore page = new FakeMore() {
                @Override public List<KeyApp> list(android.content.Context x) {
                    List<KeyApp> out = new ArrayList<>();
                    for (String k : keys) out.add(new KeyApp(k.indexOf('/') > 0 ? "do:mod:" + k : "do:pro:" + k, k));
                    return out;
                }
            };
            page.keys.add("org.lumen.module.b/black_frame");
            FakeModules mods = new FakeModules();
            if (modulesFirst) { KeyActions.addMore(mods); KeyActions.addMore(page); }
            else { KeyActions.addMore(page); KeyActions.addMore(mods); }
            try {
                List<String> all = ids(KeyActions.available(c));
                List<String> extra = all.subList(table.size(), all.size());
                ok("two sources (" + (modulesFirst ? "modules first" : "page first") + "): both stay, the page's rows first,"
                        + " a module row on the page offered once there", extra.equals(Arrays.asList("do:pro:picture.gamma",
                        "do:pro:picture.dynamic_contrast", "do:mod:org.lumen.module.b/black_frame",
                        "do:mod:org.lumen.module.d/dynamic_light")));
                ok("two sources: a module row's value runs through the modules' source", KeyActions.known("do:mod:org.lumen.module.d/dynamic_light")
                        && KeyActions.run(c, "do:mod:org.lumen.module.d/dynamic_light")
                        && mods.ran.equals(Arrays.asList("do:mod:org.lumen.module.d/dynamic_light")));
                FakeModules again = new FakeModules();
                KeyActions.addMore(again);                              // the same prefix again: replaced, not doubled
                ok("two sources: a source of the same prefix replaces the old one", ids(KeyActions.available(c)).size() == all.size()
                        && KeyActions.run(c, "do:mod:org.lumen.module.d/dynamic_light") && mods.ran.size() == 1
                        && again.ran.equals(Arrays.asList("do:mod:org.lumen.module.d/dynamic_light")));
            } finally {
                KeyActions.removeMore("pro:");
                KeyActions.removeMore("mod:");
            }
        }
        ok("two sources gone: only the table's actions", ids(KeyActions.available(c)).equals(table));
    }

    static void threeD() throws Exception {
        String intent = "org.lumen.projector.action.QUICK_3D";
        int i = KeyActions.index("do:3d");
        ok("the 3D action has the stable id 3d, its text and icon", i >= 0 && KeyTable.ACTION_IDS[i].equals("3d")
                && "3D".equals(KeyNames.action(ctx("ru"), i)) && KeyIcons.action("do:3d") != 0);
        ok("the 3D action sends the intent of the projector app, no key", intent.equals(KeyTable.ACTION_INTENT[i])
                && KeyTable.ACTION_CODES[i] == 0 && "picture.3d".equals(KeyTable.ACTION_FEATURE[i]));
        FakeContext none = apps(ctx(""));
        ok("no device profile (an app without the menu): no 3D", !ids(KeyActions.available(none)).contains("do:3d"));
        // the effective profiles (run.sh hands the merged view of the tree, tools/apps/app menu-view)
        for (File menu : new File(System.getProperty("lumen.gsi", new File(module, "../../..").getPath()), "devices").listFiles()) {
            File json = new File(menu, "menu.json");
            if (!json.isFile()) continue;
            String text = new String(java.nio.file.Files.readAllBytes(json.toPath()), "UTF-8");
            FakeContext c = apps(ctx(""));
            c.assets.files.put(KeyFeatures.PROFILE, text);
            java.util.Set<String> f = KeyFeatures.of(c);
            ok(menu.getName() + "/menu.json: the profile's features are read", f.contains("picture.mode") && f.size() > 10
                    && !f.contains("gear_short") && !f.contains("options"));
            ok(menu.getName() + ": 3D offered exactly when its profile has picture.3d",
                    ids(KeyActions.available(c)).contains("do:3d") == f.contains("picture.3d"));
            ok(menu.getName() + ": Signal and Sensors offered exactly when its profile has their developer cards",
                    ids(KeyActions.available(c)).contains("do:signal") == f.contains("signal.panel")
                    && ids(KeyActions.available(c)).contains("do:sensors") == f.contains("sensors.panel"));
            ok(menu.getName() + ": the iris setting (stock 1009) offered exactly when its profile has picture.iris",
                    ids(KeyActions.available(c)).contains("do:iris") == f.contains("picture.iris"));
        }
        int iris = KeyActions.index("do:iris");
        ok("the iris action: the projector app's iris request, its own text and icon", iris >= 0
                && "org.lumen.projector.action.IRIS".equals(KeyTable.ACTION_INTENT[iris])
                && "Iris setting".equals(KeyNames.action(ctx(""), iris)) && "Настройка диафрагмы".equals(KeyNames.action(ctx("ru"), iris))
                && KeyIcons.action("do:iris") != 0);
        ok("the Professional settings action stays the projector app's own request",
                "org.lumen.projector.action.PICTURE_PRO".equals(KeyTable.ACTION_INTENT[KeyActions.index("do:picture_pro")]));
        FakeContext no3d = apps(ctx("ru"));
        no3d.assets.files.put(KeyFeatures.PROFILE, "{\"schema\": 3, \"features\": {\"eye\": {\"options\": [\"off\", \"on\"]}, "
                + "\"picture.mode\": {}}, \"hints\": {\"picture.3d\": \"x\"}, \"keys\": {\"gear_short\": \"quick_menu\"}}");
        ok("a model whose stock has no 3D: the action is hidden (picture.3d only as a hint key)", !ids(KeyActions.available(no3d)).contains("do:3d"));
        Env plain = new Env(no3d);
        KeyScreen s = new KeyScreen(plain, TV_SATELLITE_CS);
        ok("the choice of a model without 3D lists no 3D", !labels(s).contains("3D"));
        FakeContext has = apps(ctx("ru"));
        has.assets.files.put(KeyFeatures.PROFILE, "{\"features\": {\"eye\": {}, \"picture.3d\": {\"note\": \"a } and \\\" in text\"}, \"zoom\": {}}}");
        ok("the profile features of a text with braces and quotes in strings", KeyFeatures.of(has).equals(
                new java.util.HashSet<>(Arrays.asList("eye", "picture.3d", "zoom"))));
        List<KeyApp> av = KeyActions.available(has);
        ok("a model whose stock has 3D: the action is offered, last, as 3D", ids(av).get(av.size() - 1).equals("do:3d")
                && av.get(av.size() - 1).label.equals("3D"));
        ok("its choice lists 3D after the other actions", labels(new KeyScreen(new Env(has), TV_SATELLITE_CS)).indexOf("3D") == 7);
        KeyBinds.of(has).set(MACRO_1, "do:3d");
        KeyBind.onGlobalKey(has, down(MACRO_1), true);
        ok("the key with 3D: UP taken", KeyBind.onGlobalKey(has, up(MACRO_1), true));
        ok("no 3D screen in this app yet: a broadcast to the app itself, no key pressed, no app started", has.broadcasts.size() == 1
                && intent.equals(has.broadcasts.get(0).action) && "org.lumen.projector".equals(has.broadcasts.get(0).pkg)
                && has.input.injected.isEmpty() && has.started.isEmpty());
        has.pm.activityActions.add(intent);
        KeyBind.onGlobalKey(has, down(MACRO_1), true);
        KeyBind.onGlobalKey(has, up(MACRO_1), true);
        Intent started = has.last();
        ok("when the 3D window is an activity of the app it is started in a new task", started != null && intent.equals(started.action)
                && "org.lumen.projector".equals(started.pkg) && (started.flags & Intent.FLAG_ACTIVITY_NEW_TASK) != 0
                && has.broadcasts.size() == 1);
        ok("the 3D choice stays given (an action never goes away)", "do:3d".equals(KeyBinds.of(has).app(MACRO_1)));
    }

    // ------------------------------------------------------------------ the screen

    /** KeyScreen.Env over the fake app, recording capture and close. */
    static final class Env implements KeyScreen.Env {
        final FakeContext c;
        final KeyBinds b;
        final List<Boolean> captures = new ArrayList<>();
        boolean closed;

        Env(FakeContext c) {
            this.c = c;
            b = KeyBinds.of(c);
        }

        @Override public String appOf(int code) { return b.app(code); }

        @Override public void bind(int code, String pkg) { b.set(code, pkg); }

        @Override public void clearAll() { b.clearAll(); }

        @Override public int[] bound() { return b.bound(); }

        @Override public List<KeyApp> apps() { return KeyApps.launchable(c); }

        @Override public List<KeyApp> actions() { return KeyActions.available(c); }

        @Override public String keyName(int code) { return KeyNames.key(c, code); }

        @Override public String appName(String pkg) { return KeyTargets.label(c, pkg); }

        @Override public String text(KeyText t) { return KeyNames.text(c, t); }

        @Override public void capture(boolean on) { captures.add(on); }

        @Override public void close() { closed = true; }
    }

    static List<String> labels(KeyScreen s) {
        List<String> out = new ArrayList<>();
        for (KeyRow r : s.rows()) out.add(r.label);
        return out;
    }

    /** The update's finishing window (UpdateHold): every global key is held, power excepted, never past its end. */
    static void hold() throws Exception {
        String p = UpdateHold.PROP;
        ok("hold: the updater's property name", "sys.lumen.ota.hold".equals(p));
        ok("hold: until the end", UpdateHold.held("10000", 9999) && !UpdateHold.held("10000", 10000));
        ok("hold: at most 120 s ahead", UpdateHold.held("130000", 10000) && !UpdateHold.held("130001", 10000));
        ok("hold: empty, unreadable or negative = none", !UpdateHold.held("", 5) && !UpdateHold.held(null, 5)
                && !UpdateHold.held("soon", 5) && !UpdateHold.held("-1", 5));
        ok("hold: blanks around the number are fine", UpdateHold.held(" 9 ", 5));
        FakeContext c = apps(ctx(""));
        KeyBinds.of(c).set(TV_SATELLITE_BS, PLAY);
        android.os.SystemClock.elapsed = 50_000;
        try {
            android.os.SystemProperties.VALUES.put(p, "60000");
            ok("hold on: active", UpdateHold.active());
            // SETTINGS, TV_INPUT 178, TV_INPUT_HDMI_1 243, the app keys, TV_MEDIA_CONTEXT_MENU 257, TV_ZOOM_MODE 255, SEARCH 84
            int[] held = {SETTINGS, 178, 243, TV_SATELLITE, TV_SATELLITE_BS, 257, 255, 84};
            for (int k : held) {
                ok("hold on: key " + k + " DOWN held", KeyBind.onGlobalKey(c, down(k), true));
                ok("hold on: key " + k + " UP held", KeyBind.onGlobalKey(c, up(k), true));
            }
            ok("hold on: a bound key opens nothing", c.started.isEmpty());
            ok("hold on: the power keys go on", !KeyBind.onGlobalKey(c, down(KeyEvent.KEYCODE_STB_POWER), true)
                    && !KeyBind.onGlobalKey(c, down(KeyEvent.KEYCODE_POWER), true));
            android.os.SystemProperties.VALUES.put(p, "50000");
            ok("hold ended: the gear goes on to the receiver", !KeyBind.onGlobalKey(c, down(SETTINGS), true));
            android.os.SystemProperties.VALUES.put(p, "999999");
            ok("hold too far ahead (stale): the gear goes on", !KeyBind.onGlobalKey(c, down(SETTINGS), true));
            android.os.SystemProperties.VALUES.put(p, "");
            ok("no hold: the gear goes on, the bound key opens its app", !KeyBind.onGlobalKey(c, down(SETTINGS), true)
                    && KeyBind.onGlobalKey(c, down(TV_SATELLITE_BS), true) && KeyBind.onGlobalKey(c, up(TV_SATELLITE_BS), true)
                    && c.last() != null && PLAY.equals(c.last().pkg));
        } finally {
            android.os.SystemProperties.VALUES.remove(p);
            android.os.SystemClock.elapsed = -1;
        }
    }

    static void screen() throws Exception {
        FakeContext c = apps(ctx("ru"));
        Env e = new Env(c);
        KeyScreen s = new KeyScreen(e, -1);
        ok("list: only Назначить кнопку when nothing is bound", s.mode() == KeyScreenMode.LIST && labels(s).equals(Arrays.asList("Назначить кнопку")));
        s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        ok("OK on Назначить кнопку waits for a key", s.mode() == KeyScreenMode.CAPTURE && e.captures.equals(Arrays.asList(true)));
        for (int code : new int[] {KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_LEFT, SETTINGS, SEARCH, FOCUS,
                KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_STB_POWER, KEY_A}) {
            s.clearNote();
            s.onCaptured(code);
            ok("waiting: key " + code + " says it cannot change and the screen stays", s.mode() == KeyScreenMode.CAPTURE && s.note() == KeyNote.FIXED);
        }
        ok("the fixed text is the maintainer's", "Эту кнопку переназначить нельзя".equals(e.text(KeyText.FIXED)));
        s.onCaptured(TV_SATELLITE_BS);
        ok("an app key opens its app list and stops waiting", s.mode() == KeyScreenMode.PICK && s.target() == TV_SATELLITE_BS
                && e.captures.get(e.captures.size() - 1) == Boolean.FALSE && s.note() == KeyNote.NONE);
        List<String> pick = labels(s);
        List<String> names = new ArrayList<>(Arrays.asList("YouTube", "Netflix", "Кинопоиск", "Lumen Play"));
        names.sort(java.text.Collator.getInstance(Locale.forLanguageTag("ru")));
        names.addAll(0, Arrays.asList("Как было", "Источник сигнала", "HDMI 1", "HDMI 2", "Трапеция", "Фокус", "Быстрые настройки"));
        ok("choice: Как было first, the projector actions, then every launchable app once by name, this app and services left out: "
                + pick, pick.equals(names));
        ok("choice: actions and apps are their own kinds", s.rows().get(1).kind == KeyRowKind.ACTION && s.rows().get(6).kind == KeyRowKind.ACTION
                && s.rows().get(7).kind == KeyRowKind.APP && "do:source".equals(s.rows().get(1).pkg));
        ok("the choice says what it is for", "Что будет делать кнопка".equals(e.text(KeyText.PICK)));
        ok("app list: Как было is the current choice", s.rows().get(0).checked && s.focus() == 0);
        int yt = pick.indexOf("YouTube");
        for (int i = 0; i < yt; i++) s.onKey(KeyEvent.KEYCODE_DPAD_DOWN);
        s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        ok("the chosen app is saved on the projector", YT.equals(KeyBinds.of(c).app(TV_SATELLITE_BS)));
        ok("back on the list with Сохранено", s.mode() == KeyScreenMode.LIST && s.note() == KeyNote.SAVED);
        ok("list: the key and its app, then Сбросить все", labels(s).equals(Arrays.asList("Назначить кнопку", "Кнопка Mango TV", "Сбросить все"))
                && "YouTube".equals(s.rows().get(1).value) && s.focus() == 1);
        s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        ok("OK on a key opens its app list on the current app", s.mode() == KeyScreenMode.PICK && s.focus() == yt && s.rows().get(yt).checked);
        s.onKey(KeyEvent.KEYCODE_DPAD_UP);
        s.onKey(KeyEvent.KEYCODE_BACK);
        ok("Back on the app list changes nothing", s.mode() == KeyScreenMode.LIST && YT.equals(KeyBinds.of(c).app(TV_SATELLITE_BS)));
        s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        for (int i = 0; i < yt; i++) s.onKey(KeyEvent.KEYCODE_DPAD_UP);
        s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        ok("Как было resets one key", KeyBinds.of(c).app(TV_SATELLITE_BS) == null && labels(s).size() == 1);
        KeyBinds.of(c).set(TV_SATELLITE, YT);
        KeyBinds.of(c).set(F5, NETFLIX);
        s = new KeyScreen(e, -1);
        ok("list of two keys", labels(s).equals(Arrays.asList("Назначить кнопку", "Клавиша F5", "Кнопка iQIYI", "Сбросить все")));
        for (int i = 0; i < 5; i++) s.onKey(KeyEvent.KEYCODE_DPAD_DOWN);
        ok("the focus stops at the last row", s.focus() == 3);
        s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        ok("Сбросить все", KeyBinds.of(c).bound().length == 0 && labels(s).size() == 1 && s.focus() == 0);
        s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        s.onCaptured(KeyEvent.KEYCODE_BACK);
        ok("Back while waiting goes back to the list", s.mode() == KeyScreenMode.LIST && e.captures.get(e.captures.size() - 1) == Boolean.FALSE);
        s.onKey(KeyEvent.KEYCODE_BACK);
        ok("Back on the list closes", e.closed);

        Env h = new Env(apps(ctx("ru")));
        KeyScreen held = new KeyScreen(h, MACRO_1);
        ok("opened by a held key: its app list at once", held.mode() == KeyScreenMode.PICK && held.target() == MACRO_1);
        held.onKey(KeyEvent.KEYCODE_DPAD_DOWN);
        held.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        ok("opened by a held key: saved and closed", h.closed && KeyBinds.of(h.c).app(MACRO_1) != null);
        Env f = new Env(apps(ctx("ru")));
        ok("a fixed key code never opens an app list", new KeyScreen(f, SETTINGS).mode() == KeyScreenMode.LIST);
        Env a = new Env(apps(ctx("ru")));
        KeyScreen act = new KeyScreen(a, -1);
        act.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        act.onCaptured(MACRO_2);
        for (int i = 0; i < 4; i++) act.onKey(KeyEvent.KEYCODE_DPAD_DOWN);
        act.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        ok("an action is chosen like an app and saved", "do:keystone".equals(KeyBinds.of(a.c).app(MACRO_2)));
        ok("the list shows the action by name", labels(act).contains("Кнопка быстрого доступа 2") && "Трапеция".equals(act.rows().get(1).value));
        act.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        ok("its choice opens on the action", act.mode() == KeyScreenMode.PICK && act.focus() == 4 && act.rows().get(4).checked);

        // the Lumen Store's "To a remote key" (lumen-menu MenuRequest.PIN_KEYS): the screen waits for the key at once
        // and that key gets the module's action without the app list
        Env p = new Env(apps(ctx("ru")));
        KeyScreen pin = new KeyScreen(p, -1, "do:keystone");
        ok("the Store's action: the screen waits for a key at once", pin.mode() == KeyScreenMode.CAPTURE);
        pin.onCaptured(SETTINGS);
        ok("the Store's action: a key that cannot change says so and the screen waits", pin.mode() == KeyScreenMode.CAPTURE
                && pin.note() == KeyNote.FIXED && KeyBinds.of(p.c).bound().length == 0);
        pin.onCaptured(MACRO_2);
        ok("the Store's action: the pressed key gets it at once, saved, the list on that key",
                "do:keystone".equals(KeyBinds.of(p.c).app(MACRO_2)) && pin.mode() == KeyScreenMode.LIST
                        && pin.note() == KeyNote.SAVED && "Трапеция".equals(pin.rows().get(pin.focus()).value)
                        && p.captures.get(p.captures.size() - 1) == Boolean.FALSE);
        pin.onKey(KeyEvent.KEYCODE_DPAD_UP);
        pin.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        pin.onCaptured(TV_SATELLITE_BS);
        ok("the Store's action is given once: the next assignment opens the app list", pin.mode() == KeyScreenMode.PICK
                && KeyBinds.of(p.c).app(TV_SATELLITE_BS) == null);
        Env pb = new Env(apps(ctx("ru")));
        KeyScreen gone = new KeyScreen(pb, -1, "do:keystone");
        gone.onCaptured(KeyEvent.KEYCODE_BACK);
        ok("the Store's action: Back while waiting goes to the list, nothing saved", gone.mode() == KeyScreenMode.LIST
                && KeyBinds.of(pb.c).bound().length == 0);
        gone.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        gone.onCaptured(MACRO_2);
        ok("the Store's action: after Back the next assignment opens the app list", gone.mode() == KeyScreenMode.PICK
                && KeyBinds.of(pb.c).bound().length == 0);
        ok("an action this model does not offer: the list, no waiting",
                new KeyScreen(new Env(apps(ctx("ru"))), -1, "do:mod:org.example/none").mode() == KeyScreenMode.LIST);
    }

    // ------------------------------------------------------------------ the remote's low battery report

    /**
     * The receivers' first rule (LowBattery), replayed with the stream a TITAN Noir Max user described from getevent -lt
     * with weak batteries (000d:3843): the report (here its global key, TV_DATA_SERVICE) about 1 ms after the release of
     * almost every key (61 of 64), and now and then alone. Every report event is dropped, no user key is, and the notice
     * shows once, then not again for NOTICE_EVERY_MS however often the remote repeats the report.
     */
    static void lowBattery() {
        LowBattery.reset();
        long t = 1_000_000;
        int notices = 0, userKeysOn = 0, reportsOn = 0, reports = 0;
        for (int i = 0; i < 64; i++) {
            for (boolean up : new boolean[] {false, true}) {
                if (LowBattery.take(false, up, t) == LowBattery.NOT_IT) userKeysOn++;    // the user's LEFT / RIGHT
                t += up ? 1 : 120;
            }
            if (i % 21 == 20) continue;                                             // 3 of 64 keys without a report
            for (boolean up : new boolean[] {false, true}) {
                reports++;
                int r = LowBattery.take(true, up, t++);
                if (r == LowBattery.NOT_IT) reportsOn++;
                if (r == LowBattery.NOTICE) notices++;
            }
            t += 400;
        }
        ok("weak battery replay: every user key goes on (" + userKeysOn + " of 128)", userKeysOn == 128);
        ok("weak battery replay: 122 report events, none goes on (" + reportsOn + ")", reports == 122 && reportsOn == 0);
        ok("weak battery replay: one notice (" + notices + ")", notices == 1);
        ok("a report alone 29 min later: dropped, no notice", LowBattery.take(true, false, t + 29 * 60_000L) == LowBattery.DROP
                && LowBattery.take(true, true, t + 29 * 60_000L) == LowBattery.DROP);
        ok("the report 31 min after the notice: the notice again", LowBattery.take(true, true, 1_000_000 + 31 * 60_000L + 200_000)
                == LowBattery.NOTICE);
        ok("a report's DOWN never shows the notice", LowBattery.take(true, false, 1_000_000 + 120 * 60_000L) == LowBattery.DROP);
    }

    // ------------------------------------------------------------------ renders for the

    static void render(File dir) throws Exception {
        dir.mkdirs();
        for (String loc : new String[] {"ru", "en"}) {
            String l = loc.equals("en") ? "" : loc;
            Env e = new Env(apps(ctx(l)));
            e.c.assets.files.put(KeyFeatures.PROFILE, "{\"features\": {\"picture.3d\": {}}}");   // a model whose stock has 3D
            KeyScreen s = new KeyScreen(e, -1);
            BufferedImage empty = shot(dir, loc + "_1_list_empty", e, s);
            ok(loc + ": Assign a button draws the add icon", e.c.drawn.contains("lumen_ic_add.xml"));
            ok(loc + ": the empty list says so", count(empty, KeyBindView.MUTED, 160, 400, 1260, 440) > 300);
            s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
            BufferedImage cap = shot(dir, loc + "_2_press", e, s);
            s.onCaptured(SETTINGS);
            e.c.drawn.clear();
            BufferedImage fixed = shot(dir, loc + "_3_fixed", e, s);
            ok(loc + ": the fixed note is drawn in its colour with the warning icon", count(fixed, KeyBindView.WARN, 640, 860, 1280, 980) > 500
                    && count(cap, KeyBindView.WARN, 640, 860, 1280, 980) == 0 && e.c.drawn.contains("lumen_ic_warning.xml"));
            s.onCaptured(TV_SATELLITE_CS);
            e.c.drawn.clear();
            BufferedImage pick = shot(dir, loc + "_4_pick", e, s);
            ok(loc + ": the choice is titled by the key's print", s.mode() == KeyScreenMode.PICK
                    && e.keyName(s.target()).equals(loc.equals("ru") ? "Кнопка bilibili" : "bilibili button"));
            ok(loc + ": the focused row is the menus' focus fill", count(pick, KeyBindView.FOCUS, 160, 250, 1260, 338) > 50000
                    && count(pick, KeyBindView.ACCENT, 160, 250, 1260, 338) == 0);
            ok(loc + ": the focused chosen row ends in a radio in the focus text colour", count(pick, KeyBindView.ON_FOCUS, endX(), radioY(0), 1232, radioY(0) + 44) > 300);
            for (int i = 1; i < KeyBindView.VISIBLE; i++) {
                ok(loc + ": row " + i + " ends in an empty radio in the text colour", count(pick, KeyBindView.TITLE, endX(), radioY(i), 1232, radioY(i) + 44) > 150
                        && count(pick, KeyBindView.ACCENT, endX(), radioY(i), 1232, radioY(i) + 44) == 0
                        && count(pick, KeyBindView.TITLE, endX() + 16, radioY(i) + 16, endX() + 28, radioY(i) + 28) == 0);
            }
            ok(loc + ": As before draws the restore icon", e.c.drawn.contains("lumen_ic_restore.xml"));
            List<boolean[]> marks = new ArrayList<>();
            for (int i = 1; i <= 6; i++) {
                ok(loc + ": action row " + i + " draws its tile", count(pick, KeyBindView.TILE, (int) KeyBindView.SLOT, tileY(i), (int) KeyBindView.SLOT + 56, tileY(i) + 56) > 900);
                marks.add(ink(pick, (int) KeyBindView.SLOT, tileY(i)));
            }
            String[] act = {"source", "hdmi_1", "hdmi_2", "keystone", "focus", "quick"};
            for (int i = 0; i < 6; i++) {
                ok(loc + ": action " + act[i] + " draws an icon", inked(marks.get(i)) > 150);
                for (int j = i + 1; j < 6; j++) {
                    boolean hdmi = i == 1 && j == 2;
                    ok(loc + ": " + act[i] + " and " + act[j] + (hdmi ? " share the HDMI icon" : " draw two icons"),
                            Arrays.equals(marks.get(i), marks.get(j)) == hdmi);
                }
            }
            for (String icon : new String[] {"input", "hdmi", "keystone", "focus", "settings", "radio_on", "radio_off"}) {
                ok(loc + ": the choice draws lumen_ic_" + icon, e.c.drawn.contains("lumen_ic_" + icon + ".xml"));
            }
            int below = (int) KeyBindView.rowTop(KeyBindView.VISIBLE) + 6;
            int under = pick.getRGB(700, below) | 0xFF000000;
            ok(loc + ": the row below the last one shows faded (more below)", under != KeyBindView.BACKGROUND && under != KeyBindView.ROW
                    && (pick.getRGB(700, below + 80) | 0xFF000000) == KeyBindView.BACKGROUND);
            int yt = labels(s).indexOf("YouTube");
            for (int i = 0; i < yt; i++) s.onKey(KeyEvent.KEYCODE_DPAD_DOWN);
            e.c.drawn.clear();
            BufferedImage apps = shot(dir, loc + "_4b_pick_apps", e, s);
            ok(loc + ": a model with 3D lists the 3D action with its icon", labels(s).contains("3D") && e.c.drawn.contains("lumen_ic_3d.xml"));
            ok(loc + ": the choice scrolls to the focused app", count(apps, KeyBindView.FOCUS, 160, 250, 1100, 1000) > 50000
                    && count(apps, KeyBindView.FOCUS, 160, (int) KeyBindView.rowTop(6), 1260, (int) KeyBindView.rowTop(6) + 88) > 50000);
            s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
            KeyBinds.of(e.c).set(F5, NETFLIX);
            KeyBinds.of(e.c).set(MACRO_1, PLAY);
            KeyBinds.of(e.c).set(MACRO_2, "do:keystone");
            s = new KeyScreen(e, -1);
            s.onKey(KeyEvent.KEYCODE_DPAD_DOWN);
            e.c.drawn.clear();
            BufferedImage list = shot(dir, loc + "_5_list", e, s);
            ok(loc + ": the list draws the second row focused", count(list, KeyBindView.FOCUS, 160, 350, 1260, 438) > 50000
                    && count(list, KeyBindView.FOCUS, 160, 250, 1260, 338) < 2000);
            for (String icon : new String[] {"add", "keyboard", "remote", "chevron_right", "keystone", "restore"}) {
                ok(loc + ": the list draws lumen_ic_" + icon, e.c.drawn.contains("lumen_ic_" + icon + ".xml"));
            }
            ok(loc + ": a key's row ends in a chevron", count(list, KeyBindView.MUTED, (int) KeyBindView.END - 40, radioY(2), (int) KeyBindView.END, radioY(2) + 44) > 40);
            ok(loc + ": the key's value: its app or action on a tile", count(list, KeyBindView.TILE, 700, (int) KeyBindView.rowTop(4), 1180, (int) KeyBindView.rowTop(4) + 88) > 600);
            int keystone = labels(s).indexOf(loc.equals("ru") ? "Кнопка быстрого доступа 2" : "Shortcut button 2");
            while (s.focus() < keystone) s.onKey(KeyEvent.KEYCODE_DPAD_DOWN);
            s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
            s.onKey(KeyEvent.KEYCODE_DPAD_DOWN);
            BufferedImage chosen = draw(e, s);
            int at = s.focus() - 1;
            ok(loc + ": the chosen entry, not focused, has the radio in the accent", at == 4
                    && count(chosen, KeyBindView.ACCENT, endX(), radioY(at), 1232, radioY(at) + 44) > 300);
            s.onKey(KeyEvent.KEYCODE_BACK);
            s = new KeyScreen(e, -1);
            s.onKey(KeyEvent.KEYCODE_DPAD_DOWN);
            s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
            s.onKey(KeyEvent.KEYCODE_DPAD_DOWN);
            s.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
            e.c.drawn.clear();
            BufferedImage saved = shot(dir, loc + "_6_saved", e, s);
            ok(loc + ": Saved is drawn with its icon", count(saved, KeyBindView.GOOD, 160, 960, 700, 1024) > 300
                    && e.c.drawn.contains("lumen_ic_check_circle.xml"));
            ok(loc + ": the background fills the screen", (list.getRGB(5, 1075) | 0xFF000000) == KeyBindView.BACKGROUND);
        }
        // a right to left language: the page mirrors (tiles and names at the right, the radio at the left end)
        Env ea = new Env(apps(ctx("ar")));
        ea.c.assets.files.put(KeyFeatures.PROFILE, "{\"features\": {\"picture.3d\": {}}}");
        KeyScreen sa = new KeyScreen(ea, -1);
        sa.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        sa.onCaptured(TV_SATELLITE_CS);
        BufferedImage ar = shot(dir, "ar_4_pick", ea, sa);
        int r0 = 1920 - 1232, r1 = 1920 - endX(), top1 = (int) KeyBindView.rowTop(1), text = (int) KeyBindView.TEXT;
        ok("ar: the focused chosen row ends in its radio at the left", count(ar, KeyBindView.ON_FOCUS, r0, radioY(0), r1, radioY(0) + 44) > 300);
        ok("ar: the next row's empty radio at the left too", count(ar, KeyBindView.TITLE, r0, radioY(1), r1, radioY(1) + 44) > 150
                && count(ar, KeyBindView.TITLE, endX(), radioY(1), 1232, radioY(1) + 44) == 0);
        int tx = 1920 - (int) KeyBindView.SLOT - 56;
        ok("ar: an action row's tile at the right", count(ar, KeyBindView.TILE, tx, tileY(1), tx + 56, tileY(1) + 56) > 900
                && count(ar, KeyBindView.TILE, (int) KeyBindView.SLOT, tileY(1), (int) KeyBindView.SLOT + 56, tileY(1) + 56) == 0);
        ok("ar: a row's name sits at the right next to its tile, not at the left", count(ar, KeyBindView.TITLE, 1920 - text - 260, top1, 1920 - text, top1 + 88) > 60
                && count(ar, KeyBindView.TITLE, text, top1, text + 260, top1 + 88) == 0);
        ok("ar: the page title at the right", count(ar, KeyBindView.TITLE, 1920 - 160 - 400, 100, 1920 - 160, 160) > 200
                && count(ar, KeyBindView.TITLE, 160, 100, 560, 160) == 0);
        Env ee = new Env(apps(ctx("")));
        ee.c.assets.files.put(KeyFeatures.PROFILE, "{\"features\": {\"picture.3d\": {}}}");
        KeyScreen se = new KeyScreen(ee, -1);
        se.onKey(KeyEvent.KEYCODE_DPAD_CENTER);
        se.onCaptured(TV_SATELLITE_CS);
        BufferedImage en = draw(ee, se);
        for (int i = 1; i <= 6; i++) {
            ok("ar: action row " + i + "'s icon is drawn the right way round in its mirrored place",
                    Arrays.equals(ink(ar, tx, tileY(i)), ink(en, (int) KeyBindView.SLOT, tileY(i))));
        }
    }

    /** Left edge of the radio at a pick row's end, its top on row place i, the top of the start tile on place i. */
    static int endX() { return (int) (KeyBindView.END - KeyBindView.END_MARK); }

    static int radioY(int i) { return Math.round(KeyBindView.rowTop(i) + (KeyBindView.ROW_H - KeyBindView.END_MARK) / 2); }

    static int tileY(int i) { return Math.round(KeyBindView.rowTop(i) + (KeyBindView.ROW_H - KeyBindView.ICON) / 2); }

    /** The light pixels of a 56 tile (the icon drawn on it). */
    static boolean[] ink(BufferedImage img, int x0, int y0) {
        boolean[] m = new boolean[56 * 56];
        for (int y = 0; y < 56; y++) for (int x = 0; x < 56; x++) m[y * 56 + x] = ((img.getRGB(x0 + x, y0 + y) >> 16) & 0xFF) > 0x90;
        return m;
    }

    static int inked(boolean[] m) {
        int n = 0;
        for (boolean b : m) if (b) n++;
        return n;
    }

    static BufferedImage draw(Env e, KeyScreen s) {
        BufferedImage img = new BufferedImage(1920, 1080, BufferedImage.TYPE_INT_ARGB);
        KeyBindView v = new KeyBindView(e.c, s, e);
        v.layoutForTest(1920, 1080);
        v.drawForTest(new Canvas(img));
        return img;
    }

    static BufferedImage shot(File dir, String name, Env e, KeyScreen s) throws Exception {
        BufferedImage img = draw(e, s);
        ImageIO.write(img, "png", new File(dir, name + ".png"));
        return img;
    }

    static int count(BufferedImage img, int argb, int x0, int y0, int x1, int y1) {
        int n = 0;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if ((img.getRGB(x, y) | 0xFF000000) == (argb | 0xFF000000)) n++;
        return n;
    }

    // ------------------------------------------------------------------ fixtures

    static FakeContext ctx(String locale) throws Exception {
        Log.quiet = true;
        KeyBind.screenOpen(false);
        return new FakeContext(module, locale);
    }

    /** YouTube (TV), Netflix (TV and phone entry), Кинопоиск (phone only), Lumen Play, this app, a service without an entry. */
    static FakeContext apps(FakeContext c) {
        c.pm.add(YT, "YouTube", true, false, 0xFFE53935);
        c.pm.add(NETFLIX, "Netflix", true, true, 0xFF111111);
        c.pm.add(KINO, "Кинопоиск", false, true, 0xFFFF6A00);
        c.pm.add(PLAY, "Lumen Play", true, false, 0xFF3B78E7);
        c.pm.add("org.lumen.projector", "Projector", true, true, 0xFF555555);
        c.pm.add("org.lumen.service", "Service", false, false, 0xFF777777);
        return c;
    }
}
