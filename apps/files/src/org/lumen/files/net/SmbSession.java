// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.net;

import static org.lumen.files.net.Smb2.*;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * The connection of {@link Smb2} to one server: the socket, one message and its answer, the credits, what both sides agreed on, the
 * login, and with its keys the signature and the encryption of each message. What is asked over it is Smb2's, and so is the lock: one
 * thread at a time. A connection that failed once is closed, and {@link #isClosed} says so.
 */
final class SmbSession {
    private static final int MAX_MESSAGE = 16 << 20;

    /** A response: the whole message (offsets in SMB2 are from the header's start), its status and body offset. */
    static final class Resp {
        byte[] m;
        long status;
        int flags;
        static final int B = 64;

        int u16(int o) {
            return Le.u16(m, B + o);
        }

        long u32(int o) {
            return Le.u32(m, B + o);
        }

        long u64(int o) {
            return Le.u64(m, B + o);
        }

        byte[] bytes(int absOff, int len) throws IOException {
            if (absOff < 0 || len < 0 || len > m.length - absOff) throw new IOException("SMB2: field past the end");
            byte[] b = new byte[len];
            System.arraycopy(m, absOff, b, 0, len);
            return b;
        }
    }

    private final String mHost;
    private Socket mSock;
    private InputStream mIn;
    private OutputStream mOut;
    private long mMsgId;
    private long mSessionId;
    private int mCredits = 1;
    private int mDialect;
    private boolean mSigningRequired, mMultiCredit, mSign;
    private byte[] mSigningKey;
    /** SIGN_*: HMAC-SHA256 on 2.x, AES-CMAC on 3.0.x, what the server picked on 3.1.1 */
    private int mSignAlg = SIGN_HMAC_SHA256;
    /** The cipher this connection can encrypt with (0 none: 2.x, or no cipher in common) */
    private int mCipher;
    /** 3.1.1: the connection's preauth integrity hash after NEGOTIATE (null on older dialects) */
    private byte[] mPreauth;
    /** The last request as sent, before encryption (3.1.1 hashes NEGOTIATE and SESSION_SETUP requests) */
    private byte[] mLastSent;
    private byte[] mEncKey, mDecKey;
    /** The session demands encryption of everything; or only these trees (shares that demand it) */
    private boolean mEncrypt;
    private final Set<Integer> mEncryptedTrees = new HashSet<>();
    /** TRANSFORM_HEADER nonces: a counter from a random start, never repeated under one key */
    private long mNonce;
    private final byte[] mNonceSalt = new byte[4];
    private int mMaxRead = ONE_CREDIT, mMaxTransact = ONE_CREDIT;
    private boolean mGuest;
    private volatile boolean mClosed;

    SmbSession(String host) {
        mHost = host;
        SecureRandom r = new SecureRandom();
        mNonce = r.nextLong();
        r.nextBytes(mNonceSalt);
    }

    boolean guest() { return mGuest; }

    boolean isClosed() { return mClosed; }

    int maxTransact() { return mMaxTransact; }

    String dialect() {
        return String.format("%x.%x.%x", mDialect >> 8, (mDialect >> 4) & 0xf, mDialect & 0xf);
    }

    /** Largest READ this connection sends in one message. */
    int maxRead() {
        return mMultiCredit ? Math.min(mMaxRead, MAX_READ) : Math.min(mMaxRead, ONE_CREDIT);
    }

    /** How much of {@code want} one READ may ask for now, by the size and the credits that the server allows. */
    int readable(int want) {
        int len = Math.min(want, maxRead());
        if (mMultiCredit) len = Math.min(len, Math.max(1, mCredits) * ONE_CREDIT);
        return Math.max(1, len);
    }

    /** The credits that a READ of {@code len} bytes costs. */
    int charge(int len) { return mMultiCredit ? (len + ONE_CREDIT - 1) / ONE_CREDIT : 1; }

    /** The share demands encryption: every later request on this tree goes encrypted. False: this connection cannot. */
    boolean encryptTree(int tree) {
        if (mEncrypt) return true;
        if (mEncKey == null) return false;
        mEncryptedTrees.add(tree);
        return true;
    }

    /** The tree is gone: the server may hand its id out again. */
    void forgetTree(int tree) { mEncryptedTrees.remove(tree); }

    void connect(int port, String login, String password) throws IOException {
        open(port);
        negotiate();
        sessionSetup(login, password);
    }

    private void open(int port) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(mHost, port > 0 ? port : DEFAULT_PORT), CONNECT_TIMEOUT_MS);
            s.setSoTimeout(READ_TIMEOUT_MS);
            s.setTcpNoDelay(true);
            s.setKeepAlive(true);
        } catch (UnknownHostException | ConnectException | NoRouteToHostException | SocketTimeoutException e) {
            try {
                s.close();
            } catch (IOException x) {
                // never connected
            }
            throw new SmbException("server not reachable: " + e, SmbException.UNREACHABLE, e);
        } catch (IOException | IllegalArgumentException e) {
            try {
                s.close();
            } catch (IOException x) {
                // never connected
            }
            throw new SmbException("connect: " + e, SmbException.UNREACHABLE, e);
        }
        mSock = s;
        mIn = new BufferedInputStream(s.getInputStream(), 1 << 16);
        mOut = s.getOutputStream();
    }

    /** LOGOFF, if there is a session, with a short wait. */
    void logOff() {
        if (mSessionId == 0 || mSock == null || mSock.isClosed()) return;
        byte[] b = new byte[4];
        Le.put16(b, 0, 4);
        try {
            mSock.setSoTimeout(2000);
            send(LOGOFF, 0, b, 1);
        } catch (IOException e) {
            // a server that is gone has forgotten the session
        }
    }

    void closeSocket() {
        mClosed = true;
        Socket s = mSock;
        if (s != null) {
            try {
                s.close();
            } catch (IOException e) {
                // closed already
            }
        }
    }

    // ------------------------------------------------------------------ messages

    Resp send(int cmd, int tree, byte[] body, int charge) throws IOException {
        if (mClosed || mSock == null) throw new IOException("SMB2: connection closed");
        byte[] m = new byte[64 + body.length];
        m[0] = (byte) 0xFE;
        m[1] = 'S';
        m[2] = 'M';
        m[3] = 'B';
        Le.put16(m, 4, 64);
        int use = Math.max(1, charge);
        Le.put16(m, 6, mDialect == D202 || mDialect == 0 ? 0 : use);
        Le.put16(m, 12, cmd);
        Le.put16(m, 14, Math.max(CREDITS_ASKED, use));
        long id = mMsgId;
        mMsgId += use;
        mCredits -= use;
        Le.put64(m, 24, id);
        Le.put32(m, 32, 0xFEFF);                       // process id (sync)
        Le.put32(m, 36, tree);
        Le.put64(m, 40, mSessionId);
        System.arraycopy(body, 0, m, 64, body.length);
        // an encrypted request is not signed (MS-SMB2 3.2.4.1.1): the AEAD tag covers it. On 3.1.1 a user
        // session signs TREE_CONNECT even when signing is optional: that signature, with keys from the preauth
        // hash, is how the server knows nobody tampered with NEGOTIATE (Samba refuses it unsigned).
        boolean seal = mEncrypt || tree != 0 && mEncryptedTrees.contains(tree);
        boolean signIt = mSign || cmd == TREE_CONNECT && mDialect == D311 && mSigningKey != null;
        if (!seal && signIt && cmd != NEGOTIATE && cmd != SESSION_SETUP) sign(m);
        mLastSent = m;
        byte[] w = seal ? encrypt(m) : m;
        byte[] nb = {0, (byte) (w.length >> 16), (byte) (w.length >> 8), (byte) w.length};
        try {
            mOut.write(nb);
            mOut.write(w);
            mOut.flush();
            while (true) {
                Resp r = receive();
                long rid = Le.u64(r.m, 24);
                if (rid != id) continue;                // an oplock break or a stray reply: not ours
                if (r.status == SmbException.STATUS_PENDING && (r.flags & FLAG_ASYNC) != 0) continue;
                return r;
            }
        } catch (SocketTimeoutException e) {
            closeSocket();
            throw new SmbException("SMB2: no answer from the server", SmbException.UNREACHABLE, e);
        } catch (IOException e) {
            closeSocket();                             // hung up, or not the answer of this server: nobody may go on with it
            throw e;
        }
    }

    private Resp receive() throws IOException {
        byte[] nb = new byte[4];
        while (true) {
            readFully(nb, 4);
            int len = (nb[1] & 0xff) << 16 | (nb[2] & 0xff) << 8 | (nb[3] & 0xff);
            if (nb[0] == (byte) 0x85 && len == 0) continue; // NetBIOS keep-alive
            if (nb[0] != 0 || len < 64 || len > MAX_MESSAGE) throw new IOException("SMB2: bad frame");
            byte[] m = new byte[len];
            readFully(m, len);
            if (m[0] == (byte) 0xFD) m = decrypt(m);
            if (m[0] != (byte) 0xFE || m[1] != 'S' || m[2] != 'M' || m[3] != 'B') throw new IOException("SMB2: not SMB2");
            Resp r = new Resp();
            r.m = m;
            r.status = Le.u32(m, 8);
            r.flags = (int) Le.u32(m, 16);
            mCredits += Le.u16(m, 14);
            return r;
        }
    }

    private void readFully(byte[] b, int n) throws IOException {
        int o = 0;
        while (o < n) {
            int k = mIn.read(b, o, n - o);
            if (k < 0) throw new EOFException("SMB2: connection closed by the server");
            o += k;
        }
    }

    private void sign(byte[] m) {
        Le.put32(m, 16, Le.u32(m, 16) | FLAG_SIGNED);
        for (int i = 48; i < 64; i++) m[i] = 0;
        byte[] s;
        if (mSignAlg == SIGN_AES_GMAC) {
            // nonce: MessageId, then 4 bytes of role bits, all 0 for a request that is not a CANCEL (3.1.4.1)
            byte[] nonce = new byte[12];
            System.arraycopy(m, 24, nonce, 0, 8);
            s = SmbCrypto.gmac(mSigningKey, nonce, m, 0, m.length);
        } else if (mSignAlg == SIGN_AES_CMAC) {
            s = SmbCrypto.aesCmac(mSigningKey, m, 0, m.length);
        } else {
            s = SmbCrypto.hmacSha256(mSigningKey, m);
        }
        System.arraycopy(s, 0, m, 48, 16);
    }

    private boolean gcm() {
        return mCipher == AES128_GCM || mCipher == AES256_GCM;
    }

    /**
     * A request inside a TRANSFORM_HEADER (MS-SMB2 2.2.41, 3.1.4.3): the tag goes in Signature, the AAD is the
     * header from Nonce to SessionId. Flags 1 is "encrypted" on 3.1.1 and AES-128-CCM on 3.0.x: the same value.
     */
    private byte[] encrypt(byte[] m) {
        byte[] t = new byte[TRANSFORM + m.length];
        t[0] = (byte) 0xFD;
        t[1] = 'S';
        t[2] = 'M';
        t[3] = 'B';
        int nl = gcm() ? 12 : 11;
        Le.put64(t, 20, mNonce++);
        System.arraycopy(mNonceSalt, 0, t, 28, nl - 8);
        Le.put32(t, 36, m.length);
        Le.put16(t, 42, 1);
        Le.put64(t, 44, mSessionId);
        byte[] nonce = Arrays.copyOfRange(t, 20, 20 + nl);
        SmbCrypto.seal(gcm(), mEncKey, nonce, t, 20, 32, m, 0, m.length, t, TRANSFORM, t, 4);
        return t;
    }

    /** The message inside a TRANSFORM_HEADER from the server; a wrong tag or session ends the connection. */
    private byte[] decrypt(byte[] t) throws IOException {
        if (mDecKey == null) {
            throw new SmbException("SMB2: the server sends encrypted messages", SmbException.ENCRYPTION, null);
        }
        int size = t.length - TRANSFORM;
        if (t[1] != 'S' || t[2] != 'M' || t[3] != 'B' || size < 64 || Le.u32(t, 36) != size
                || Le.u64(t, 44) != mSessionId) {
            throw new IOException("SMB3: bad encrypted message");
        }
        int nl = gcm() ? 12 : 11;
        byte[] m = new byte[size];
        byte[] nonce = Arrays.copyOfRange(t, 20, 20 + nl);
        if (!SmbCrypto.open(gcm(), mDecKey, nonce, t, 20, 32, t, TRANSFORM, size, t, 4, m, 0)) {
            throw new IOException("SMB3: encrypted message does not verify");
        }
        return m;
    }

    static void check(Resp r, String what) throws SmbException {
        if (r.status != 0) throw new SmbException(what, r.status);
    }

    static void log(String s) {
        Smb2.Log l = Smb2.sLog;
        if (l != null) l.log(s);
    }

    // ------------------------------------------------------------------ negotiate and log in

    private void negotiate() throws IOException {
        int[] dialects = {D202, D210, D300, D302, D311};
        SecureRandom rnd = new SecureRandom();
        // 3.1.1 contexts, 8-byte aligned after the dialects (from the header's start). Servers before 3.1.1 read
        // NegotiateContextOffset / Count as ClientStartTime, which they ignore.
        byte[] salt = new byte[32];
        rnd.nextBytes(salt);
        byte[] preauth = new byte[6 + salt.length];
        Le.put16(preauth, 0, 1);
        Le.put16(preauth, 2, salt.length);
        Le.put16(preauth, 4, HASH_SHA512);
        System.arraycopy(salt, 0, preauth, 6, salt.length);
        ByteArrayOutputStream cx = new ByteArrayOutputStream();
        putContext(cx, CTX_PREAUTH, preauth);
        putContext(cx, CTX_ENCRYPTION, idList(CIPHERS));
        putContext(cx, CTX_SIGNING, idList(SIGNING));
        int ctxOff = (64 + 36 + 2 * dialects.length + 7) & ~7;
        byte[] b = new byte[ctxOff - 64 + cx.size()];
        Le.put16(b, 0, 36);
        Le.put16(b, 2, dialects.length);
        Le.put16(b, 4, SEC_SIGNING_ENABLED);
        // CAP_ENCRYPTION lets a 3.0.x server that demands encryption use it (3.1.1 goes by the context)
        Le.put32(b, 8, CAP_LARGE_MTU | CAP_ENCRYPTION);
        byte[] guid = new byte[16];
        rnd.nextBytes(guid);
        System.arraycopy(guid, 0, b, 12, 16);
        Le.put32(b, 28, ctxOff);
        Le.put16(b, 32, 3);
        for (int i = 0; i < dialects.length; i++) Le.put16(b, 36 + 2 * i, dialects[i]);
        System.arraycopy(cx.toByteArray(), 0, b, ctxOff - 64, cx.size());
        Resp r;
        try {
            r = send(NEGOTIATE, 0, b, 1);
        } catch (EOFException e) {
            throw new SmbException("SMB2: the server closed the connection (no SMB 2/3?)", SmbException.UNREACHABLE, e);
        }
        check(r, "NEGOTIATE");
        byte[] req = mLastSent;
        int sec = r.u16(2);
        mDialect = r.u16(4);
        if (mDialect != D202 && mDialect != D210 && mDialect != D300 && mDialect != D302 && mDialect != D311) {
            throw new IOException(String.format("SMB2: unsupported dialect 0x%04x", mDialect));
        }
        int caps = (int) r.u32(24);
        if (mDialect == D311) {
            readContexts(r);
            mPreauth = SmbCrypto.sha512(SmbCrypto.sha512(new byte[64], req), r.m);
        } else if (mDialect >= D300) {
            mSignAlg = SIGN_AES_CMAC;
            mCipher = (caps & CAP_ENCRYPTION) != 0 ? AES128_CCM : 0;
        }
        mMaxTransact = (int) Math.min(Integer.MAX_VALUE, r.u32(28));
        mMaxRead = (int) Math.min(Integer.MAX_VALUE, r.u32(32));
        mSigningRequired = (sec & SEC_SIGNING_REQUIRED) != 0;
        mMultiCredit = mDialect != D202 && (caps & CAP_LARGE_MTU) != 0;
        log("negotiate " + dialect() + " signing " + (mSigningRequired ? "required" : "optional")
                + (mDialect >= D300 ? " sign alg " + mSignAlg + " cipher " + mCipher : "")
                + " maxRead " + mMaxRead + " multiCredit " + mMultiCredit);
    }

    private static void putContext(ByteArrayOutputStream o, int type, byte[] data) {
        while (o.size() % 8 != 0) o.write(0);
        byte[] h = new byte[8];
        Le.put16(h, 0, type);
        Le.put16(h, 2, data.length);
        o.write(h, 0, 8);
        o.write(data, 0, data.length);
    }

    /** A count, then the 2-byte ids (the cipher and signing contexts). */
    private static byte[] idList(int[] ids) {
        byte[] b = new byte[2 + 2 * ids.length];
        Le.put16(b, 0, ids.length);
        for (int i = 0; i < ids.length; i++) Le.put16(b, 2 + 2 * i, ids[i]);
        return b;
    }

    private static boolean offered(int[] ids, int id) {
        for (int x : ids) if (x == id) return true;
        return false;
    }

    /**
     * The 3.1.1 NEGOTIATE response's contexts: the preauth hash must be SHA-512; the cipher (none if no context
     * or 0: no cipher in common) and the signing algorithm (AES-CMAC without a context) must be ones we offered.
     */
    private void readContexts(Resp r) throws IOException {
        int n = r.u16(6);
        long o = r.u32(60);
        boolean preauth = false;
        mSignAlg = SIGN_AES_CMAC;
        mCipher = 0;
        for (int i = 0; i < n; i++) {
            o = (o + 7) & ~7L;
            if (o < 64 || o + 8 > r.m.length) throw new IOException("NEGOTIATE: bad negotiate context");
            int at = (int) o;
            int type = Le.u16(r.m, at), len = Le.u16(r.m, at + 2);
            int d = at + 8;
            if (d + len > r.m.length) throw new IOException("NEGOTIATE: bad negotiate context");
            if (type == CTX_PREAUTH) {
                if (len < 6 || Le.u16(r.m, d) != 1 || Le.u16(r.m, d + 4) != HASH_SHA512) {
                    throw new IOException("NEGOTIATE: preauth integrity is not SHA-512");
                }
                preauth = true;
            } else if (type == CTX_ENCRYPTION && len >= 4 && Le.u16(r.m, d) == 1) {
                mCipher = Le.u16(r.m, d + 2);
                if (mCipher != 0 && !offered(CIPHERS, mCipher)) {
                    throw new IOException(String.format("NEGOTIATE: cipher 0x%x not offered", mCipher));
                }
            } else if (type == CTX_SIGNING && len >= 4 && Le.u16(r.m, d) == 1) {
                mSignAlg = Le.u16(r.m, d + 2);
                if (!offered(SIGNING, mSignAlg)) {
                    throw new IOException(String.format("NEGOTIATE: signing algorithm 0x%x not offered", mSignAlg));
                }
            }
            o = d + len;
        }
        if (!preauth) throw new IOException("NEGOTIATE: 3.1.1 without preauth integrity");
    }

    private void sessionSetup(String login, String password) throws IOException {
        // 3.1.1: the session's hash goes on from the connection's over every SESSION_SETUP request and every
        // response but the final successful one (MS-SMB2 3.2.5.3.1)
        byte[] h = mPreauth;
        Resp r = sessionSetupMsg(Spnego.negTokenInit(Ntlm.negotiate()));
        h = preauth(h, mLastSent);
        if (r.status != SmbException.STATUS_MORE_PROCESSING_REQUIRED) {
            check(r, "SESSION_SETUP");
            throw new IOException("SESSION_SETUP: no NTLM challenge");
        }
        h = preauth(h, r.m);
        mSessionId = Le.u64(r.m, 40);
        Spnego.Resp sp = Spnego.parseResp(securityBuffer(r));
        if (sp.negState == Spnego.REJECT || sp.token == null) throw new IOException("SESSION_SETUP: NTLM rejected");
        Ntlm.Challenge ch = Ntlm.parseChallenge(sp.token);
        Ntlm.Auth a = Ntlm.authenticate(ch, login, password, "LUMEN", null);
        r = sessionSetupMsg(Spnego.negTokenResp(a.message));
        h = preauth(h, mLastSent);
        check(r, "SESSION_SETUP");
        int flags = r.u16(2);
        mGuest = (flags & (SESSION_IS_GUEST | SESSION_IS_NULL)) != 0 || a.anonymous;
        if (!mGuest) keys(a.sessionKey, h);
        if ((flags & SESSION_ENCRYPT_DATA) != 0) {
            if (mEncKey == null) {
                throw new SmbException("SESSION_SETUP: the server requires encryption", SmbException.ENCRYPTION, null);
            }
            mEncrypt = true;
        }
        mSign = mSigningRequired && !mGuest;
        log("session " + (a.anonymous ? "anonymous" : (flags & SESSION_IS_GUEST) != 0 ? "guest" : "user")
                + (mSign ? ", signed" : "") + (mEncrypt ? ", encrypted" : ""));
    }

    private static byte[] preauth(byte[] h, byte[] m) {
        return h == null ? null : SmbCrypto.sha512(h, m);
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * The session's keys from the NTLM session key (MS-SMB2 3.2.5.3.1): 3.1.1 derives them with the preauth hash
     * as the KDF context, 3.0.x with fixed strings; 2.x signs with the session key itself and cannot encrypt.
     */
    private void keys(byte[] sk, byte[] preauth) {
        if (mDialect == D311) {
            int bits = mCipher == AES256_CCM || mCipher == AES256_GCM ? 256 : 128;
            mSigningKey = SmbCrypto.kdf(sk, ascii("SMBSigningKey\0"), preauth);
            mEncKey = SmbCrypto.kdf(sk, ascii("SMBC2SCipherKey\0"), preauth, bits);
            mDecKey = SmbCrypto.kdf(sk, ascii("SMBS2CCipherKey\0"), preauth, bits);
        } else if (mDialect >= D300) {
            mSigningKey = SmbCrypto.kdf(sk, ascii("SMB2AESCMAC\0"), ascii("SmbSign\0"));
            mEncKey = SmbCrypto.kdf(sk, ascii("SMB2AESCCM\0"), ascii("ServerIn \0"));
            mDecKey = SmbCrypto.kdf(sk, ascii("SMB2AESCCM\0"), ascii("ServerOut\0"));
        } else {
            mSigningKey = sk;
        }
        if (mCipher == 0) mEncKey = mDecKey = null;
    }

    private Resp sessionSetupMsg(byte[] token) throws IOException {
        byte[] b = new byte[24 + token.length];
        Le.put16(b, 0, 25);
        b[3] = SEC_SIGNING_ENABLED;
        Le.put16(b, 12, 64 + 24);
        Le.put16(b, 14, token.length);
        System.arraycopy(token, 0, b, 24, token.length);
        return send(SESSION_SETUP, 0, b, 1);
    }

    private static byte[] securityBuffer(Resp r) throws IOException {
        int off = r.u16(4), len = r.u16(6);
        return len == 0 ? new byte[0] : r.bytes(off, len);
    }
}
