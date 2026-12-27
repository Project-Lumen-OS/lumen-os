// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The SMB servers a user saved in Home's old Files panel (1.0.6 to 1.0.10) move to the Files app once: Files calls
 * "take", gets them with their passwords (only Home can read its keystore key), stores them under its own key and calls
 * "taken" with the ids of the list when all of it lies on its disk: now Home forgets them (prefs and key). Files asks as often as it has to, a
 * power cut in between loses nothing. What Home cannot read is said: a list with a broken entry is not {@link #WHOLE}, a password that the
 * keystore does not open is {@link #LOCKED}. An answer without a list means that none could be read, an empty list that there is none.
 * Only org.lumen.files signed with Home's own key may call. Remove this class with its manifest entry once every published build has Files.
 */
public final class ServersHandOff extends ContentProvider {
    static final String FILES = "org.lumen.files", TAKE = "take", TAKEN = "taken";
    static final String PREFS = "net_servers", LIST = "servers", KEY_ALIAS = "lumen_home_net_pw";
    /** boolean[]: Home has a password for this server and cannot read it. */
    static final String LOCKED = "locked";
    /** boolean: the list is everything that Home has. */
    static final String WHOLE = "whole";
    /** boolean, the answer to "taken": Home has forgotten the list and its key. */
    static final String OK = "ok";
    private static final String TAG = "LumenHome";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!TAKE.equals(method) && !TAKEN.equals(method)) return null;
        Context c = getContext();
        if (c == null || !FILES.equals(getCallingPackage())
                || c.getPackageManager().checkSignatures(c.getPackageName(), FILES) != PackageManager.SIGNATURE_MATCH) {
            throw new SecurityException("only Files");
        }
        if (TAKE.equals(method)) return take(c);
        Bundle b = new Bundle();
        b.putBoolean(OK, forget(c, extras == null ? null : extras.getStringArray("id")));
        return b;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized Bundle take(Context c) {
        Bundle b = new Bundle();
        JSONArray a;
        try {
            a = new JSONArray(prefs(c).getString(LIST, "[]"));
        } catch (JSONException | RuntimeException e) {
            Log.w(TAG, "servers unreadable: " + e);
            return b;
        }
        List<JSONObject> all = readable(a);
        int n = all.size();
        String[] id = new String[n], name = new String[n], host = new String[n], login = new String[n], pw = new String[n],
                share = new String[n];
        int[] port = new int[n];
        boolean[] locked = new boolean[n];
        for (int i = 0; i < n; i++) {
            JSONObject o = all.get(i);
            id[i] = o.optString("id");
            name[i] = o.optString("name");
            host[i] = o.optString("host");
            port[i] = o.optInt("port", 445);
            login[i] = o.optString("login");
            share[i] = o.optString("share");
            pw[i] = o.optBoolean("pw0") ? "" : o.has("pwe") ? decrypt(o.optString("pwe")) : null;
            locked[i] = pw[i] == null && o.has("pwe");
        }
        b.putStringArray("id", id);
        b.putStringArray("name", name);
        b.putStringArray("host", host);
        b.putStringArray("login", login);
        b.putStringArray("password", pw);
        b.putStringArray("share", share);
        b.putIntArray("port", port);
        b.putBooleanArray(LOCKED, locked);
        b.putBoolean(WHOLE, n == a.length());
        Log.i(TAG, "servers handed to Files: " + n + " of " + a.length());
        return b;
    }

    /** The entries that are servers; one that is something else costs only itself. */
    private static List<JSONObject> readable(JSONArray a) {
        List<JSONObject> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) out.add(o);
            else Log.w(TAG, "server " + i + " unreadable, it stays here");
        }
        return out;
    }

    /**
     * {@code taken}: the ids that Files has on its disk. Home forgets nothing but exactly that list, and says whether all of it is gone: Files
     * asks again otherwise, and then what is left goes.
     */
    static synchronized boolean forget(Context c, String[] taken) {
        Bundle now = take(c);
        if (taken == null || !now.getBoolean(WHOLE, false) || !Arrays.equals(taken, now.getStringArray("id"))) {
            Log.w(TAG, "servers kept: Files has not taken what is here");
            return false;
        }
        if (!prefs(c).edit().clear().commit()) {
            Log.w(TAG, "servers kept: the disk did not take their end");
            return false;                                     // the key stays with them
        }
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "keystore: " + e);
            return false;
        }
    }

    static String decrypt(String b64) {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            KeyStore.Entry e = ks.getEntry(KEY_ALIAS, null);
            if (!(e instanceof KeyStore.SecretKeyEntry)) return null;
            SecretKey k = ((KeyStore.SecretKeyEntry) e).getSecretKey();
            byte[] in = Base64.decode(b64, Base64.NO_WRAP);
            int ivLen = in[0] & 0xff;
            if (ivLen < 12 || 1 + ivLen >= in.length) return null;
            byte[] iv = new byte[ivLen];
            System.arraycopy(in, 1, iv, 0, ivLen);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(128, iv));
            return new String(c.doFinal(in, 1 + ivLen, in.length - 1 - ivLen), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Log.w(TAG, "keystore: password unreadable: " + e);
            return null;
        }
    }

    @Override
    public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
        return null;
    }

    @Override
    public String getType(Uri u) {
        return null;
    }

    @Override
    public Uri insert(Uri u, ContentValues v) {
        return null;
    }

    @Override
    public int delete(Uri u, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri u, ContentValues v, String s, String[] a) {
        return 0;
    }
}
