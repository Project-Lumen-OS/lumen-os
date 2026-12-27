// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.net;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.StandardOpenOption;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * The saved servers of the network folders: name, address, port, login, optional share, in the private preferences of
 * Files (no backup: allowBackup is off). The password never sits there in clear: it is encrypted
 * with an AES-256-GCM key of the AndroidKeyStore that never leaves the keystore. Where the keystore fails (a
 * broken keymaster after a data wipe of a custom image ...) the password is not stored at all: it is kept in
 * this process's memory for the session (the player's provider needs it too) and asked again next time. Whoever saves
 * hears of that ({@link Kept}). A password that cannot be read at the moment stays sealed as it is, whatever else is saved.
 */
public final class NetServers {
    private static final String TAG = "LumenFiles";
    private static final String FILE = "net_servers", K_LIST = "servers";
    /** The ids of the servers that came from Home: one that the user has deleted here since does not come again. */
    private static final String K_FROM_HOME = "from_home";
    /** A list that nobody can read, put aside before a new one takes its place. */
    private static final String K_BROKEN = "servers_unreadable";
    private static final String KEY_ALIAS = "lumen_files_net_pw";
    /** Passwords typed this session that could not be stored (keystore failure), by server id. */
    private static final Map<String, String> sSession = new ConcurrentHashMap<>();

    private NetServers() {}

    /** What became of a server that was saved. */
    public enum Kept {
        /** It is on the disk with its password. */
        ALL,
        /** It is on the disk, and its password only in the memory of Files: nothing could seal it. */
        NO_PASSWORD,
        /** The disk did not take it: Files knows it until it ends. */
        NOTHING
    }

    /** One saved server. {@code password} null = not known (ask for it). */
    public static final class Server {
        public String id = "";
        public String name = "";
        public String host = "";
        public int port = Smb2.DEFAULT_PORT;
        public String login = "";
        public String password;
        public String share = "";
        /** The password as it lies on the disk, and what it says; null where there is none, or nobody can open it now. */
        private String sealed, opened;

        public String label() {
            return name.isEmpty() ? host : name;
        }

        public Server copy() {
            Server s = new Server();
            s.id = id;
            s.name = name;
            s.host = host;
            s.port = port;
            s.login = login;
            s.password = password;
            s.share = share;
            s.sealed = sealed;
            s.opened = opened;
            return s;
        }

        /** The same address and login, so the password of the one is that of the other. */
        private boolean sameAccount(Server s) {
            return host.equalsIgnoreCase(s.host) && port == s.port && login.equals(s.login);
        }
    }

    public static Server create() {
        Server s = new Server();
        byte[] r = new byte[6];
        new SecureRandom().nextBytes(r);
        StringBuilder id = new StringBuilder();
        for (byte b : r) id.append(String.format("%02x", b & 0xff));
        s.id = id.toString();
        return s;
    }

    private static SharedPreferences sp(Context c) {
        Context a = c.getApplicationContext();
        return (a != null ? a : c).getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static synchronized List<Server> all(Context c) {
        try {
            return read(sp(c));
        } catch (JSONException e) {
            Log.w(TAG, "servers unreadable: " + e);
            return new ArrayList<>();
        }
    }

    private static List<Server> read(SharedPreferences p) throws JSONException {
        List<Server> out = new ArrayList<>();
        JSONArray a = new JSONArray(p.getString(K_LIST, "[]"));
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Server s = new Server();
            s.id = o.optString("id");
            s.name = o.optString("name");
            s.host = o.optString("host");
            s.port = o.optInt("port", Smb2.DEFAULT_PORT);
            s.login = o.optString("login");
            s.share = o.optString("share");
            if (o.optBoolean("pw0")) {
                s.password = "";
            } else if (o.has("pwe")) {
                s.sealed = o.optString("pwe");
                s.password = s.opened = decrypt(s.sealed);
            }
            if (s.password == null) s.password = sSession.get(s.id);
            if (!s.id.isEmpty() && !s.host.isEmpty()) out.add(s);
        }
        return out;
    }

    public static Server get(Context c, String id) {
        for (Server s : all(c)) if (s.id.equals(id)) return s;
        return null;
    }

    /** The list that is to be changed with {@code e}. One that nobody can read is put aside, or every later server would be refused with it. */
    private static List<Server> forChange(SharedPreferences p, SharedPreferences.Editor e) {
        try {
            return read(p);
        } catch (JSONException x) {
            Log.w(TAG, "servers unreadable, put aside: " + x);
            e.putString(K_BROKEN, p.getString(K_LIST, ""));
            return new ArrayList<>();
        }
    }

    private static Server find(List<Server> l, String id) {
        for (Server s : l) if (s.id.equals(id)) return s;
        return null;
    }

    /** Adds the server or replaces the one with its id. The caller tells the user of anything but {@link Kept#ALL}. */
    public static synchronized Kept save(Context c, Server s) {
        SharedPreferences p = sp(c);
        SharedPreferences.Editor e = p.edit();
        List<Server> l = forChange(p, e);
        Server old = find(l, s.id);
        if (old == null) l.add(s);
        else l.set(l.indexOf(old), s);
        Set<String> open = write(e, l);
        if (!e.commit()) {
            Log.w(TAG, "servers: the disk did not take them");
            return Kept.NOTHING;
        }
        return open.contains(s.id) ? Kept.NO_PASSWORD : Kept.ALL;
    }

    /** False: the disk did not take it, and the server is there again when Files starts anew. */
    public static synchronized boolean delete(Context c, String id) {
        SharedPreferences p = sp(c);
        SharedPreferences.Editor e = p.edit();
        List<Server> l = forChange(p, e);
        l.removeIf(s -> s.id.equals(id));
        sSession.remove(id);
        write(e, l);
        return e.commit();
    }

    /**
     * The servers that Home hands over. It may be asked as often as Home still has them: a server that is here already stays as the user has it
     * here, one that he has deleted here since does not come again, and only a password that is missing here is taken from Home.
     *
     * @param unread the ids of those whose password Home has and cannot read
     * @return every one of them lies on the disk with its password, so that Home may forget them. False: Home must keep them
     */
    public static synchronized boolean takeOver(Context c, List<Server> from, Set<String> unread) {
        SharedPreferences p = sp(c);
        SharedPreferences.Editor e = p.edit();
        List<Server> l = forChange(p, e);
        Set<String> known = new TreeSet<>(p.getStringSet(K_FROM_HOME, Collections.emptySet()));
        boolean whole = true;
        for (Server s : from) {
            Server here = find(l, s.id);
            if (here == null) {
                if (!known.add(s.id)) continue;               // deleted here since
                l.add(s);
                whole &= !unread.contains(s.id);
            } else if (here.password == null && here.sameAccount(s)) {
                here.password = s.password;
                whole &= !unread.contains(s.id);
            }
            known.add(s.id);
        }
        whole &= write(e, l).isEmpty();
        if (!e.putStringSet(K_FROM_HOME, known).commit()) {
            Log.w(TAG, "servers from Home: the disk did not take them");
            return false;
        }
        return whole && sp(c).getString(K_LIST, "").equals(onDisk(c));
    }

    /** The list for the next start of Files. The answer: the ids of those whose password nothing could seal, it is known until Files ends. */
    private static Set<String> write(SharedPreferences.Editor e, List<Server> l) {
        Set<String> open = new TreeSet<>();
        JSONArray a = new JSONArray();
        try {
            for (Server s : l) {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("name", s.name);
                o.put("host", s.host);
                o.put("port", s.port);
                o.put("login", s.login);
                o.put("share", s.share);
                if (s.password == null) {
                    if (s.sealed != null) o.put("pwe", s.sealed);           // the keystore may open it again another time
                } else if (s.password.isEmpty()) {
                    o.put("pw0", true);
                    sSession.remove(s.id);
                } else {
                    String pwe = s.sealed != null && s.password.equals(s.opened) ? s.sealed : encrypt(s.password);
                    if (pwe != null) {
                        o.put("pwe", pwe);
                        sSession.remove(s.id);
                    } else {
                        sSession.put(s.id, s.password);   // this session only
                        open.add(s.id);
                    }
                }
                a.put(o);
            }
        } catch (JSONException x) {
            throw new IllegalStateException(x);           // only a number that is none does that, and there is none
        }
        e.putString(K_LIST, a.toString());
        return open;
    }

    /**
     * The list as the disk has it, null when it cannot be read there. The preferences answer from their memory, their commit says nothing of a sync
     * that failed, and until the folder is synced a power cut may bring back the file from before. Whoever deletes another copy asks here first.
     */
    private static String onDisk(Context c) {
        Context a = c.getApplicationContext();
        File f = new File((a != null ? a : c).getDataDir(), "shared_prefs/" + FILE + ".xml");
        if (new File(f.getPath() + ".bak").exists()) return null;          // that one would be read at the next start
        try (FileInputStream in = new FileInputStream(f); FileChannel dir = FileChannel.open(f.getParentFile().toPath(), StandardOpenOption.READ)) {
            in.getFD().sync();
            dir.force(true);
            XmlPullParser x = Xml.newPullParser();
            x.setInput(in, StandardCharsets.UTF_8.name());
            for (int t = x.getEventType(); t != XmlPullParser.END_DOCUMENT; t = x.next()) {
                if (t == XmlPullParser.START_TAG && "string".equals(x.getName()) && K_LIST.equals(x.getAttributeValue(null, "name"))) return x.nextText();
            }
        } catch (IOException | XmlPullParserException | RuntimeException e) {
            Log.w(TAG, "servers on the disk: " + e);
        }
        return null;
    }

    // ------------------------------------------------------------------ AndroidKeyStore AES-GCM

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        KeyStore.Entry e = ks.getEntry(KEY_ALIAS, null);
        if (e instanceof KeyStore.SecretKeyEntry) return ((KeyStore.SecretKeyEntry) e).getSecretKey();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return g.generateKey();
    }

    /** base64(iv || ciphertext+tag), or null when the keystore cannot do it. */
    static String encrypt(String pw) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = c.getIV();
            byte[] ct = c.doFinal(pw.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[1 + iv.length + ct.length];
            out[0] = (byte) iv.length;
            System.arraycopy(iv, 0, out, 1, iv.length);
            System.arraycopy(ct, 0, out, 1 + iv.length, ct.length);
            return Base64.encodeToString(out, Base64.NO_WRAP);
        } catch (Exception e) {
            Log.w(TAG, "keystore: password not stored: " + e);
            return null;
        }
    }

    static String decrypt(String b64) {
        try {
            byte[] in = Base64.decode(b64, Base64.NO_WRAP);
            int ivLen = in[0] & 0xff;
            if (ivLen < 12 || 1 + ivLen >= in.length) return null;
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            byte[] iv = new byte[ivLen];
            System.arraycopy(in, 1, iv, 0, ivLen);
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(c.doFinal(in, 1 + ivLen, in.length - 1 - ivLen), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Log.w(TAG, "keystore: password unreadable: " + e);
            return null;
        }
    }
}
