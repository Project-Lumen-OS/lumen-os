// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.netapi;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Who may control the projector: a client pairs with the 6-digit code shown on the projector and gets a token; only
 * the SHA-256 of each token is kept. The code changes after every pairing and after {@link #MAX_TRIES} wrong tries
 * (then pairing waits {@link #LOCK_MS}). Turning the API off forgets every client ({@link #reset}). A token lives until
 * its client forgets it, the API is turned off or eight newer clients pushed it out: a controller pairs once.
 *
 * <p>A client may ask at pairing for a link token ({@link #pair(String, String, boolean)}): that token alone is also
 * taken in the address ({@code ?token=}), for home theater controllers that cannot send a header. Every other token
 * works only in the Authorization header. Thread safe.
 */
public final class Pairing {
    public static final int MAX_TRIES = 5;
    public static final long LOCK_MS = 60_000L;
    public static final int MAX_CLIENTS = 8;
    static final int PIN_DIGITS = 6, TOKEN_BYTES = 32, MAX_NAME = 40, ID_BYTES = 16;
    static final String KEY_PIN = "pin", KEY_CLIENTS = "clients", KEY_ID = "id";
    /** The fourth field of a stored client whose token is also taken in the address. */
    static final String LINK = "link";

    /** Where pairing lives between restarts of the app (its preferences on Android). */
    public interface Store {
        String get(String key);

        void put(String key, String value);
    }

    /** What a pairing try gave. */
    public static final class Paired {
        public enum Kind { TOKEN, WRONG, LOCKED }

        public final Kind kind;
        /** TOKEN: the new token (shown to the client once); else null. */
        public final String token;

        Paired(Kind kind, String token) {
            this.kind = kind;
            this.token = token;
        }
    }

    private final Store store;
    private final SecureRandom random;
    /** Milliseconds that nobody sets, for {@link #LOCK_MS}: the clock of the projector jumps when the network brings the time. */
    private final LongSupplier clock;
    private int wrong;
    private long lockedUntil;

    public Pairing(Store store, SecureRandom random, LongSupplier clock) {
        this.store = store;
        this.random = random;
        this.clock = clock;
    }

    /** The code the projector shows now (made on first use). */
    public synchronized String pin() {
        String p = store.get(KEY_PIN);
        if (p == null || p.length() != PIN_DIGITS) p = newPin();
        return p;
    }

    /**
     * This API's own name for discovery ({@code GET /v1/info} and the mDNS record): 32 hex digits made once from
     * random bytes, never from the hardware (no serial or address leaves the projector through it). Kept when the API
     * is turned off, so Home Assistant and other clients find the same projector again after a new pairing; clearing
     * the app's data makes a new one.
     */
    public synchronized String id() {
        String id = store.get(KEY_ID);
        if (id != null && id.matches("[0-9a-f]{" + (2 * ID_BYTES) + "}")) return id;
        byte[] raw = new byte[ID_BYTES];
        random.nextBytes(raw);
        StringBuilder b = new StringBuilder();
        for (byte x : raw) b.append(String.format(java.util.Locale.ROOT, "%02x", x));
        store.put(KEY_ID, b.toString());
        return b.toString();
    }

    /** API off: a new code, no client, no lock (the {@link #id} stays). */
    public synchronized void reset() {
        store.put(KEY_CLIENTS, "");
        newPin();
        wrong = 0;
        lockedUntil = 0;
    }

    /** A pairing try with {@code pin} by a client that calls itself {@code client}: a header-only token. */
    public synchronized Paired pair(String pin, String client) {
        return pair(pin, client, false);
    }

    /**
     * A pairing try with {@code pin} by a client that calls itself {@code client}; {@code link}: the token is also
     * taken in the address ({@link #linkClient}).
     */
    public synchronized Paired pair(String pin, String client, boolean link) {
        long now = clock.getAsLong();
        if (now < lockedUntil) return new Paired(Paired.Kind.LOCKED, null);
        if (pin == null || !same(pin.trim(), pin())) {
            if (++wrong >= MAX_TRIES) {
                wrong = 0;
                lockedUntil = now + LOCK_MS;
                newPin();
            }
            return new Paired(Paired.Kind.WRONG, null);
        }
        wrong = 0;
        byte[] raw = new byte[TOKEN_BYTES];
        random.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        String date = Long.toString(System.currentTimeMillis());
        List<String[]> all = clients();
        while (all.size() >= MAX_CLIENTS) all.remove(0);                 // the oldest goes
        all.add(link ? new String[] {hash(token), name(client), date, LINK}
                : new String[] {hash(token), name(client), date});
        save(all);
        newPin();
        return new Paired(Paired.Kind.TOKEN, token);
    }

    /** The name of the client that holds {@code token}, null when no client does. */
    public synchronized String client(String token) {
        String[] c = find(token);
        return c == null ? null : c[1];
    }

    /** The name of the client that holds {@code token} as a link token (paired with link), null otherwise. */
    public synchronized String linkClient(String token) {
        String[] c = find(token);
        return c != null && c.length > 3 && LINK.equals(c[3]) ? c[1] : null;
    }

    private String[] find(String token) {
        if (token == null || token.isEmpty()) return null;
        String h = hash(token);
        for (String[] c : clients()) if (same(c[0], h)) return c;
        return null;
    }

    /** Forgets the client that holds {@code token}; false when none does. */
    public synchronized boolean forget(String token) {
        if (client(token) == null) return false;
        String h = hash(token);
        List<String[]> all = clients();
        all.removeIf(c -> same(c[0], h));
        save(all);
        return true;
    }

    public synchronized int count() { return clients().size(); }

    private String newPin() {
        int n = random.nextInt(1_000_000);
        String p = String.format(java.util.Locale.ROOT, "%06d", n);
        store.put(KEY_PIN, p);
        return p;
    }

    /** The stored clients, oldest first: {hash, name, paired at} and {@link #LINK} for a link token. */
    private List<String[]> clients() {
        List<String[]> out = new ArrayList<>();
        String s = store.get(KEY_CLIENTS);
        if (s == null) return out;
        for (String line : s.split("\n")) {
            String[] f = line.split("\t", -1);
            if ((f.length == 3 || f.length == 4) && !f[0].isEmpty()) out.add(f);
        }
        return out;
    }

    private void save(List<String[]> all) {
        StringBuilder b = new StringBuilder();
        for (String[] c : all) b.append(b.length() == 0 ? "" : "\n").append(String.join("\t", c));
        store.put(KEY_CLIENTS, b.toString());
    }

    /** A client name safe to keep and show: no tabs or line breaks, at most {@link #MAX_NAME} characters. */
    static String name(String client) {
        String n = client == null ? "" : client.replaceAll("[\\t\\r\\n\\p{Cntrl}]", " ").trim();
        if (n.isEmpty()) n = "client";
        return n.substring(0, Math.min(n.length(), MAX_NAME));
    }

    static String hash(String token) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format(java.util.Locale.ROOT, "%02x", x));
            return b.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Equal texts, compared in a time that does not depend on where they differ. */
    static boolean same(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
