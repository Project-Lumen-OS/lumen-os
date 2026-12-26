// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.net;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A minimal SMB 2/3 client for the network folders of Files: enough to log in, list the shares and
 * the folders, and read files for playback, against Windows, macOS, Samba and NAS servers (Synology, QNAP ...).
 * Written here in plain Java because the image has no SMB library and the build downloads nothing.
 *
 * Direct TCP (port 445, a 4-byte length before each message). NEGOTIATE offers 2.0.2, 2.1, 3.0, 3.0.2 and 3.1.1,
 * so a server hardened to 3.1.1 only (Windows, Synology, Samba "server min protocol = SMB3_11") works as well
 * as an old NAS. 3.1.1 adds negotiate contexts after the dialects (SHA-512 preauth integrity with a random
 * salt, our ciphers, our signing algorithms) and a SHA-512 hash chained over NEGOTIATE and SESSION_SETUP that
 * its keys are derived from (MS-SMB2 3.2.5.2, 3.2.5.3). SESSION_SETUP is SPNEGO + NTLMv2 (Ntlm, Spnego); an
 * empty login is the null session. Signing only when the server requires it (Windows 11 24H2 does by
 * default): HMAC-SHA256 on 2.x, AES-CMAC on 3.0 / 3.0.2, AES-GMAC or AES-CMAC on 3.1.1 (the server picks);
 * on 3.1.1 a user session also signs its TREE_CONNECTs, which the protocol asks for. Encryption only when
 * the server or a share demands it (it costs CPU on a weak projector; Windows and Synology leave it optional
 * unless set to require it): the TRANSFORM_HEADER with AES-128-CCM on 3.0 / 3.0.2, AES-128/256-GCM or -CCM
 * on 3.1.1. A connection that cannot encrypt (2.x, no cipher in common, a guest session) fails there with
 * SmbException.ENCRYPTION, which the UI explains. Credits are tracked so READs of up to 1 MiB go out in one
 * message where the server allows multi-credit requests (64 KiB on 2.0.2). STATUS_PENDING interim responses
 * are waited out. Responses' signatures are not checked (read-only use, trusted LAN); encrypted responses
 * are, since AEAD decryption verifies them anyway.
 *
 * The connection, the login, the signatures and the encryption are {@link SmbSession}'s; here is what is asked over it.
 *
 * Thread safety: one request at a time per connection (a lock around each call; requests are never
 * pipelined), so a connection can be shared, but browsing and every playing file use their own connection so
 * neither waits on the other. Pure Java (no android.*): the JVM tests run it.
 */
public final class Smb2 implements Closeable {
    public static final int DEFAULT_PORT = 445;
    static final int CONNECT_TIMEOUT_MS = 5000, READ_TIMEOUT_MS = 15000;

    static final int NEGOTIATE = 0, SESSION_SETUP = 1, LOGOFF = 2, TREE_CONNECT = 3, TREE_DISCONNECT = 4,
            CREATE = 5, CLOSE = 6, READ = 8, IOCTL = 0x0B, QUERY_DIRECTORY = 0x0E;
    static final int D202 = 0x0202, D210 = 0x0210, D300 = 0x0300, D302 = 0x0302, D311 = 0x0311;
    static final int FLAG_RESPONSE = 0x1, FLAG_ASYNC = 0x2, FLAG_SIGNED = 0x8;
    static final int SEC_SIGNING_ENABLED = 0x1, SEC_SIGNING_REQUIRED = 0x2;
    static final int CAP_LARGE_MTU = 0x4, CAP_ENCRYPTION = 0x40;
    /** 3.1.1 negotiate context types (MS-SMB2 2.2.3.1) and the ids inside them */
    static final int CTX_PREAUTH = 1, CTX_ENCRYPTION = 2, CTX_SIGNING = 8;
    static final int HASH_SHA512 = 1;
    static final int AES128_CCM = 1, AES128_GCM = 2, AES256_CCM = 3, AES256_GCM = 4;
    static final int SIGN_HMAC_SHA256 = 0, SIGN_AES_CMAC = 1, SIGN_AES_GMAC = 2;
    /** What we offer, best first: GCM is the fast one (one pass, hardware AES); AES-256 for servers set to it. */
    static final int[] CIPHERS = {AES128_GCM, AES128_CCM, AES256_GCM, AES256_CCM};
    static final int[] SIGNING = {SIGN_AES_GMAC, SIGN_AES_CMAC};
    static final int TRANSFORM = 52;
    static final int SESSION_IS_GUEST = 0x1, SESSION_IS_NULL = 0x2, SESSION_ENCRYPT_DATA = 0x4;
    /** SMB2_SHAREFLAG_ENCRYPT_DATA (MS-SMB2 2.2.10; 0x8 there is a share capability, not this flag) */
    static final int SHARE_ENCRYPT_DATA = 0x8000;
    static final int FILE_DIRECTORY_FILE = 0x1, FILE_NON_DIRECTORY_FILE = 0x40;
    static final int FILE_ATTRIBUTE_HIDDEN = 0x2, FILE_ATTRIBUTE_SYSTEM = 0x4, FILE_ATTRIBUTE_DIRECTORY = 0x10;
    /** SYNCHRONIZE | FILE_READ_ATTRIBUTES | FILE_LIST_DIRECTORY */
    static final int ACCESS_DIR = 0x00100081;
    /** FILE_GENERIC_READ */
    static final int ACCESS_FILE = 0x00120089;
    /** FILE_GENERIC_READ | FILE_GENERIC_WRITE for the srvsvc pipe */
    static final int ACCESS_PIPE = 0x0012019F;
    static final int FSCTL_PIPE_TRANSCEIVE = 0x0011C017;
    static final int CREDITS_ASKED = 64;
    static final int ONE_CREDIT = 65536;
    static final int MAX_READ = 1 << 20;

    /** Optional log sink (Android: Log.i with the network folders' tag); never sees passwords. */
    public interface Log {
        void log(String s);
    }

    public static volatile Log sLog;

    /** One row of QUERY_DIRECTORY (FileDirectoryInformation). */
    public static final class Entry {
        public String name;
        public boolean dir;
        public long size;
        public int attributes;
        /** Last write time, ms since 1970 (0 unknown). */
        public long modified;

        public boolean hidden() {
            return (attributes & (FILE_ATTRIBUTE_HIDDEN | FILE_ATTRIBUTE_SYSTEM)) != 0;
        }
    }

    /** An open file of a tree. */
    public static final class Handle {
        public final int tree;
        final byte[] id;
        public final long size;
        public final boolean dir;

        Handle(int tree, byte[] id, long size, boolean dir) {
            this.tree = tree;
            this.id = id;
            this.size = size;
            this.dir = dir;
        }
    }

    private final ReentrantLock mLock = new ReentrantLock();
    private final String mHost;
    private final SmbSession mSession;

    private Smb2(String host) {
        mHost = host;
        mSession = new SmbSession(host);
    }

    /**
     * Connects, negotiates and logs in: {@code login} "user", "DOMAIN\\user" or "user@domain"; empty = anonymous.
     * Worker thread. Throws SmbException (kind UNREACHABLE when the server cannot be reached at all).
     */
    public static Smb2 connect(String host, int port, String login, String password) throws IOException {
        Smb2 c = new Smb2(host);
        try {
            c.mSession.connect(port, login == null ? "" : login, password == null ? "" : password);
            return c;
        } catch (IOException | RuntimeException e) {
            c.mSession.closeSocket();
            throw e;
        }
    }

    public String host() {
        return mHost;
    }

    public boolean guest() {
        return mSession.guest();
    }

    public String dialect() {
        return mSession.dialect();
    }

    /** Largest READ this connection sends in one message. */
    public int maxRead() {
        return mSession.maxRead();
    }

    public boolean isClosed() {
        return mSession.isClosed();
    }

    // ------------------------------------------------------------------ trees, files

    /** TREE_CONNECT to \\host\share: its tree id. */
    public int treeConnect(String share) throws IOException {
        mLock.lock();
        try {
            byte[] path = ("\\\\" + mHost + "\\" + share).getBytes(StandardCharsets.UTF_16LE);
            byte[] b = new byte[8 + path.length];
            Le.put16(b, 0, 9);
            Le.put16(b, 4, 64 + 8);
            Le.put16(b, 6, path.length);
            System.arraycopy(path, 0, b, 8, path.length);
            SmbSession.Resp r = mSession.send(TREE_CONNECT, 0, b, 1);
            SmbSession.check(r, "TREE_CONNECT " + share);
            int tree = (int) Le.u32(r.m, 36);
            if ((r.u32(4) & SHARE_ENCRYPT_DATA) != 0 && !mSession.encryptTree(tree)) {
                treeDisconnectLocked(tree);
                throw new SmbException("TREE_CONNECT: the share requires encryption", SmbException.ENCRYPTION, null);
            }
            return tree;
        } finally {
            mLock.unlock();
        }
    }

    public void treeDisconnect(int tree) throws IOException {
        mLock.lock();
        try {
            treeDisconnectLocked(tree);
        } finally {
            mLock.unlock();
        }
    }

    private void treeDisconnectLocked(int tree) throws IOException {
        byte[] b = new byte[4];
        Le.put16(b, 0, 4);
        try {
            mSession.send(TREE_DISCONNECT, tree, b, 1);
        } finally {
            mSession.forgetTree(tree);
        }
    }

    /** "Movies/2024/a.mkv" or "Movies\\2024": SMB's relative name (backslashes, no leading separator). */
    static String smbPath(String p) {
        String s = p == null ? "" : p.replace('/', '\\');
        while (s.startsWith("\\")) s = s.substring(1);
        while (s.endsWith("\\")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private Handle create(int tree, String path, int access, int options, boolean dir) throws IOException {
        byte[] name = smbPath(path).getBytes(StandardCharsets.UTF_16LE);
        byte[] b = new byte[56 + Math.max(1, name.length)];   // the name buffer is at least one byte
        Le.put16(b, 0, 57);
        Le.put32(b, 4, 2);                             // impersonation
        Le.put32(b, 24, access);
        Le.put32(b, 32, 7);                            // share read | write | delete
        Le.put32(b, 36, 1);                            // FILE_OPEN
        Le.put32(b, 40, options);
        Le.put16(b, 44, 64 + 56);
        Le.put16(b, 46, name.length);
        System.arraycopy(name, 0, b, 56, name.length);
        SmbSession.Resp r = mSession.send(CREATE, tree, b, 1);
        SmbSession.check(r, "CREATE");
        byte[] id = r.bytes(64 + 64, 16);
        return new Handle(tree, id, r.u64(48), dir);
    }

    /** Opens a file for reading; its size is CREATE's EndOfFile. */
    public Handle openFile(int tree, String path) throws IOException {
        mLock.lock();
        try {
            return create(tree, path, ACCESS_FILE, FILE_NON_DIRECTORY_FILE, false);
        } finally {
            mLock.unlock();
        }
    }

    public void closeFile(Handle h) throws IOException {
        mLock.lock();
        try {
            closeLocked(h);
        } finally {
            mLock.unlock();
        }
    }

    private void closeLocked(Handle h) throws IOException {
        byte[] b = new byte[24];
        Le.put16(b, 0, 24);
        System.arraycopy(h.id, 0, b, 8, 16);
        mSession.send(CLOSE, h.tree, b, 1);
    }

    /** Every entry of a folder ("" = the share's root) except "." and "..". */
    public List<Entry> list(int tree, String path) throws IOException {
        mLock.lock();
        try {
            Handle h = create(tree, path, ACCESS_DIR, FILE_DIRECTORY_FILE, true);
            List<Entry> out = new ArrayList<>();
            try {
                boolean first = true;
                while (true) {
                    SmbSession.Resp r = queryDirectory(h, first);
                    first = false;
                    if (r.status == SmbException.STATUS_NO_MORE_FILES) break;
                    SmbSession.check(r, "QUERY_DIRECTORY");
                    int off = r.u16(2);
                    int len = (int) r.u32(4);
                    if (len == 0) break;
                    parseDirectory(r.m, off, len, out);
                }
            } finally {
                try {
                    closeLocked(h);
                } catch (IOException e) {
                    // the listing is there, or its own error is on the way
                }
            }
            return out;
        } finally {
            mLock.unlock();
        }
    }

    private SmbSession.Resp queryDirectory(Handle h, boolean first) throws IOException {
        byte[] pattern = "*".getBytes(StandardCharsets.UTF_16LE);
        byte[] b = new byte[32 + pattern.length];
        Le.put16(b, 0, 33);
        b[2] = 1;                                      // FileDirectoryInformation
        b[3] = (byte) (first ? 0x01 : 0);              // RESTART_SCANS
        System.arraycopy(h.id, 0, b, 8, 16);
        Le.put16(b, 24, 64 + 32);
        Le.put16(b, 26, pattern.length);
        Le.put32(b, 28, Math.min(ONE_CREDIT, mSession.maxTransact()));
        System.arraycopy(pattern, 0, b, 32, pattern.length);
        return mSession.send(QUERY_DIRECTORY, h.tree, b, 1);
    }

    /** FileDirectoryInformation records in m[off, off + len). */
    static void parseDirectory(byte[] m, int off, int len, List<Entry> out) throws IOException {
        if (off < 0 || len < 0 || len > m.length - off) throw new IOException("QUERY_DIRECTORY: bad buffer");
        int o = off, end = off + len;
        while (true) {
            if (o > end - 64) throw new IOException("QUERY_DIRECTORY: truncated entry");
            long next = Le.u32(m, o);
            int nameLen = (int) Le.u32(m, o + 60);
            if (nameLen < 0 || nameLen > end - o - 64) throw new IOException("QUERY_DIRECTORY: bad name");
            String name = new String(m, o + 64, nameLen, StandardCharsets.UTF_16LE);
            if (!name.equals(".") && !name.equals("..")) {
                Entry e = new Entry();
                e.name = name;
                e.attributes = (int) Le.u32(m, o + 56);
                e.dir = (e.attributes & FILE_ATTRIBUTE_DIRECTORY) != 0;
                e.size = e.dir ? 0 : Le.u64(m, o + 40);
                long ft = Le.u64(m, o + 24);
                e.modified = ft > 0 ? ft / 10000L - 11644473600000L : 0;
                out.add(e);
            }
            if (next == 0) break;
            if (next > end - o) throw new IOException("QUERY_DIRECTORY: bad offset");
            o += (int) next;
        }
    }

    /**
     * Reads up to {@code len} bytes at {@code offset} into buf; returns the count, -1 at the end of the file.
     * One READ message of at most maxRead() bytes (fewer when the server granted fewer credits).
     */
    public int read(Handle h, long offset, byte[] buf, int off, int len) throws IOException {
        mLock.lock();
        try {
            SmbSession.Resp r = readLocked(h, offset, len);
            if (r.status == SmbException.STATUS_END_OF_FILE) return -1;
            if (r.status != 0 && r.status != SmbException.STATUS_BUFFER_OVERFLOW) SmbSession.check(r, "READ");
            int dOff = r.m[64 + 2] & 0xff;
            int dLen = (int) r.u32(4);
            if (dLen < 0 || dLen > len || dLen > r.m.length - dOff) throw new IOException("READ: bad data length");
            System.arraycopy(r.m, dOff, buf, off, dLen);
            return dLen;
        } finally {
            mLock.unlock();
        }
    }

    private SmbSession.Resp readLocked(Handle h, long offset, int want) throws IOException {
        int len = mSession.readable(want);
        byte[] b = new byte[49];
        Le.put16(b, 0, 49);
        b[2] = 0x50;                                   // padding: data right after the 16-byte response body
        Le.put32(b, 4, len);
        Le.put64(b, 8, offset);
        System.arraycopy(h.id, 0, b, 16, 16);
        return mSession.send(READ, h.tree, b, mSession.charge(len));
    }

    // ------------------------------------------------------------------ shares (srvsvc over IPC$)

    /** The disk shares of the server (NetrShareEnum level 1, no "$" shares). */
    public List<String> listShares() throws IOException {
        int tree = treeConnect("IPC$");
        mLock.lock();
        try {
            Handle pipe = create(tree, "srvsvc", ACCESS_PIPE, 0, false);
            try {
                byte[] ack = rpc(pipe, Srvsvc.bind(1));
                Srvsvc.checkBindAck(ack);
                byte[] resp = rpc(pipe, Srvsvc.shareEnumRequest(2, mHost));
                List<String> shares = Srvsvc.diskShares(Srvsvc.parseShareEnum(Srvsvc.responseStub(resp, resp.length)));
                SmbSession.log("shares: " + shares.size());
                return shares;
            } finally {
                try {
                    closeLocked(pipe);
                } catch (IOException e) {
                    // the answer is there, or its own error is on the way
                }
            }
        } finally {
            try {
                treeDisconnectLocked(tree);
            } catch (IOException e) {
                // a server that is gone has forgotten the share
            }
            mLock.unlock();
        }
    }

    /** One RPC exchange on a pipe: transceive, then READs until the LAST fragment is complete. */
    private byte[] rpc(Handle pipe, byte[] pdu) throws IOException {
        byte[] b = new byte[56 + pdu.length];
        Le.put16(b, 0, 57);
        Le.put32(b, 4, FSCTL_PIPE_TRANSCEIVE);
        System.arraycopy(pipe.id, 0, b, 8, 16);
        Le.put32(b, 24, 64 + 56);
        Le.put32(b, 28, pdu.length);
        Le.put32(b, 44, ONE_CREDIT);                   // MaxOutputResponse
        Le.put32(b, 48, 1);                            // SMB2_0_IOCTL_IS_FSCTL
        System.arraycopy(pdu, 0, b, 56, pdu.length);
        SmbSession.Resp r = mSession.send(IOCTL, pipe.tree, b, 1);
        if (r.status != 0 && r.status != SmbException.STATUS_BUFFER_OVERFLOW) SmbSession.check(r, "IOCTL");
        int oOff = (int) r.u32(32), oLen = (int) r.u32(36);
        ByteArrayOutputStream acc = new ByteArrayOutputStream();
        acc.write(r.bytes(oOff, oLen));
        for (int rounds = 0; ; rounds++) {
            byte[] have = acc.toByteArray();
            int n = Srvsvc.complete(have, have.length);
            if (n >= 0) {
                byte[] out = new byte[n];
                System.arraycopy(have, 0, out, 0, n);
                return out;
            }
            if (n == -2 || rounds > 256) throw new IOException("RPC: bad reply");
            SmbSession.Resp rr = readLocked(pipe, 0, ONE_CREDIT);
            if (rr.status != 0 && rr.status != SmbException.STATUS_BUFFER_OVERFLOW) SmbSession.check(rr, "READ pipe");
            int dOff = rr.m[64 + 2] & 0xff;
            int dLen = (int) rr.u32(4);
            acc.write(rr.bytes(dOff, dLen));
        }
    }

    // ------------------------------------------------------------------ close

    /**
     * LOGOFF and close the socket. A call blocked in another thread is not waited for: the socket is closed
     * under it (its call then fails), so the player's release never hangs on a slow server.
     */
    @Override
    public void close() {
        if (isClosed()) return;
        if (mLock.tryLock()) {
            try {
                mSession.logOff();
            } finally {
                mLock.unlock();
            }
        }
        mSession.closeSocket();
    }
}
