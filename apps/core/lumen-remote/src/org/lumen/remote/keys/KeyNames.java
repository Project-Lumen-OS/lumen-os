// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;

import org.lumen.projector.R;

/** The texts of "Remote buttons": the fixed ones and the name of each key, by what is printed on it (KeyTable NAME). */
final class KeyNames {
    private KeyNames() {}

    static String text(Context c, KeyText t) {
        switch (t) {
            case TITLE: return c.getString(R.string.lumen_remote_keys_title);
            case ASSIGN: return c.getString(R.string.lumen_remote_keys_assign);
            case PRESS: return c.getString(R.string.lumen_remote_keys_press);
            case LEAVE: return c.getString(R.string.lumen_remote_keys_leave);
            case FIXED: return c.getString(R.string.lumen_remote_keys_fixed);
            case PICK: return c.getString(R.string.lumen_remote_keys_pick);
            case AS_BEFORE: return c.getString(R.string.lumen_remote_keys_as_before);
            case RESET_ALL: return c.getString(R.string.lumen_remote_keys_reset_all);
            case SAVED: return c.getString(R.string.lumen_remote_keys_saved);
            default: return c.getString(R.string.lumen_remote_keys_empty);
        }
    }

    static String key(Context c, int code) {
        String name = KeyRules.name(code);
        int n = KeyRules.number(code);
        int id = id(name == null ? "" : name);
        if (id == 0) return KeyRules.label(code);
        return n > 0 ? c.getString(id, n) : c.getString(id);
    }

    /** Text of action i of KeyTable (lumen_remote_keys_do_<ACTION_NAME>, ACTION_NUMBER as its argument). */
    static String action(Context c, int i) {
        int id = actionId(KeyTable.ACTION_NAME[i]);
        if (id == 0) return KeyTable.ACTION_IDS[i];
        int n = KeyTable.ACTION_NUMBER[i];
        return n > 0 ? c.getString(id, n) : c.getString(id);
    }

    /** String of an action name, 0 = none (test/keys checks every action of the table has one). */
    static int actionId(String name) {
        switch (name) {
            case "source": return R.string.lumen_remote_keys_do_source;
            case "hdmi": return R.string.lumen_remote_keys_do_hdmi;
            case "keystone": return R.string.lumen_remote_keys_do_keystone;
            case "focus": return R.string.lumen_remote_keys_do_focus;
            case "quick": return R.string.lumen_remote_keys_do_quick;
            case "3d": return R.string.lumen_remote_keys_do_3d;
            case "signal": return R.string.lumen_remote_keys_do_signal;
            case "sensors": return R.string.lumen_remote_keys_do_sensors;
            case "picture_pro": return R.string.lumen_remote_keys_do_picture_pro;
            case "brightness": return R.string.lumen_remote_keys_do_brightness;
            case "iris": return R.string.lumen_remote_keys_do_iris;
            case "game_mode": return R.string.lumen_remote_keys_do_game_mode;
            case "game_menu": return R.string.lumen_remote_keys_do_game_menu;
            default: return 0;
        }
    }

    /** String of a KeyTable name, 0 = none (test/keys checks every name of the table has one). */
    static int id(String name) {
        switch (name) {
            case "youku": return R.string.lumen_remote_keys_name_youku;
            case "tencent": return R.string.lumen_remote_keys_name_tencent;
            case "iqiyi": return R.string.lumen_remote_keys_name_iqiyi;
            case "mango": return R.string.lumen_remote_keys_name_mango;
            case "bilibili": return R.string.lumen_remote_keys_name_bilibili;
            case "ambient": return R.string.lumen_remote_keys_name_ambient;
            case "shortcut": return R.string.lumen_remote_keys_name_shortcut;
            case "custom": return R.string.lumen_remote_keys_name_custom;
            case "f": return R.string.lumen_remote_keys_name_f;
            case "browser": return R.string.lumen_remote_keys_name_browser;
            case "mail": return R.string.lumen_remote_keys_name_mail;
            case "music": return R.string.lumen_remote_keys_name_music;
            case "calculator": return R.string.lumen_remote_keys_name_calculator;
            case "contacts": return R.string.lumen_remote_keys_name_contacts;
            case "calendar": return R.string.lumen_remote_keys_name_calendar;
            case "bookmarks": return R.string.lumen_remote_keys_name_bookmarks;
            default: return 0;
        }
    }
}
