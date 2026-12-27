// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import org.lumen.files.net.NetServers;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The SMB servers the user saved in Home's old Files panel move here, once. Home hands them over through
 * its provider (it alone can read its keystore key, it checks that the caller is this app signed with its key), Files stores them with its own
 * keystore key, and Home forgets them when Files says that it has them. Files says so only when the whole list lies on its disk with every
 * password. Until then Home keeps everything and each start of Files begins again, which changes nothing that is here already
 * ({@link NetServers#takeOver}). No answer, a list that Home cannot read and an empty list are three things: only the last one is an end.
 */
public final class ServersMove {
    public static final String AUTHORITY = "org.lumen.home.netservers";
    public static final String TAKE = "take", TAKEN = "taken";
    public static final String[] KEYS = {"id", "name", "host", "login", "password", "share"};
    /** The ports; for which servers Home has a password that it cannot read; whether the list is all that Home has; whether Home has forgotten it. */
    public static final String PORT = "port", LOCKED = "locked", WHOLE = "whole", OK = "ok";
    /** The mark of the first releases ("servers_moved") was also set when Home had not answered, so it says nothing and goes. */
    private static final String PREFS = "files", DONE = "servers_taken", DONE_BEFORE = "servers_moved", TAG = "LumenFiles";

    private ServersMove() {}

    /** Worker thread. */
    public static void once(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (p.getBoolean(DONE, false)) return;
        try {
            if (!move(c)) return;
        } catch (RuntimeException e) {
            // no such provider, or one that broke in the middle: whatever Home has, it keeps
            Log.i(TAG, "no servers from Home now, again at the next start: " + e);
            return;
        }
        if (!p.edit().putBoolean(DONE, true).remove(DONE_BEFORE).commit()) Log.w(TAG, "servers from Home: asked once more at the next start");
    }

    /** True: Files has everything, and Home has forgotten it. */
    private static boolean move(Context c) {
        Uri home = Uri.parse("content://" + AUTHORITY);
        Bundle b = c.getContentResolver().call(home, TAKE, null, null);
        String[][] v = new String[KEYS.length][];
        for (int i = 0; b != null && i < KEYS.length; i++) v[i] = b.getStringArray(KEYS[i]);
        int[] ports = b == null ? null : b.getIntArray(PORT);
        if (ports == null || v[0] == null) {
            Log.w(TAG, "Home does not say which servers it has, again at the next start");
            return false;
        }
        boolean[] locked = b.getBooleanArray(LOCKED);
        List<NetServers.Server> all = new ArrayList<>();
        Set<String> unread = new TreeSet<>();
        for (int i = 0; i < v[0].length; i++) {
            NetServers.Server s = new NetServers.Server();
            s.id = v[0][i];
            s.name = v[1][i];
            s.host = v[2][i];
            s.login = v[3][i];
            s.password = v[4][i];
            s.share = v[5][i];
            s.port = ports[i];
            if (s.id.isEmpty() || s.host.isEmpty()) continue;             // Home never showed one without an address
            all.add(s);
            if (locked != null && locked[i]) unread.add(s.id);
        }
        boolean here = all.isEmpty() || NetServers.takeOver(c, all, unread);
        Log.i(TAG, "servers from Home: " + all.size() + ", " + unread.size() + " without their password, " + (here ? "all kept" : "not all kept"));
        if (!here || !b.getBoolean(WHOLE, false)) return false;
        Bundle ids = new Bundle();
        ids.putStringArray(KEYS[0], v[0]);
        Bundle gone = c.getContentResolver().call(home, TAKEN, null, ids);
        return gone != null && gone.getBoolean(OK, false);
    }
}
