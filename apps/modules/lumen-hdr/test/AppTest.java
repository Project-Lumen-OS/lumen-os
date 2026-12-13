// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.channels.Channels;
import java.nio.channels.Pipe;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Host tests of the pure-Java part of the app (sh test/run.sh): the adb wire format and key (golden against a key
 * made by `adb keygen`), the client against a scripted adbd (known key, unknown key with the prompt, refusal, shell,
 * root:, a refused service), the support table (its grammar on a made-up table: the real one is tested by the vendor
 * module that gives it), the guard files, the loader's steps on a
 * scripted unit (supported, unsupported stops before root, root refused, drivers readable only as root, adbd
 * already root, off without a guard).
 */
public final class AppTest {
    private static int pass, fail;

    private static void check(String name, boolean ok) {
        if (ok) pass++;
        else fail++;
        System.out.println((ok ? "ok   " : "FAIL ") + name);
    }

    interface Body {
        void run() throws Exception;
    }

    private static void throwsFailure(String name, LegacyRootLoader.Reason reason, Body b) {
        try {
            b.run();
            check(name + " (no failure)", false);
        } catch (LegacyRootLoader.Failure f) {
            check(name, f.reason == reason);
        } catch (Exception e) {
            check(name + " (" + e + ")", false);
        }
    }

    static String fixtures;

    public static void main(String[] args) throws Exception {
        fixtures = args[0];
        protocol();
        key();
        client();
        support();
        guardLink();
        loader();
        System.out.println("AppTest: " + pass + " ok, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }

    // ---- wire format and key ----------------------------------------------------------------------------------------

    static void protocol() throws Exception {
        byte[] m = AdbProtocol.encode(AdbProtocol.OPEN, 7, 0, "shell:id\0".getBytes(StandardCharsets.US_ASCII));
        check("header is 24 bytes + payload", m.length == 24 + 9);
        check("OPEN magic and little-endian command", m[0] == 'O' && m[1] == 'P' && m[2] == 'E' && m[3] == 'N'
                && (m[20] & 0xff) == (~AdbProtocol.OPEN & 0xff));
        AdbProtocol.Message back = AdbProtocol.read(new java.io.ByteArrayInputStream(m));
        check("read gives the message back", back.command == AdbProtocol.OPEN && back.arg0 == 7
                && new String(back.data, StandardCharsets.US_ASCII).equals("shell:id\0"));
        check("payload sum", AdbProtocol.sum(new byte[]{(byte) 0xff, 1}) == 256);
        byte[] broken = m.clone();
        broken[20] ^= 1;
        try {
            AdbProtocol.read(new java.io.ByteArrayInputStream(broken));
            check("bad magic refused", false);
        } catch (IOException e) {
            check("bad magic refused", true);
        }
    }

    /** The public half of a key made by `adb keygen` (fixtures/adb_testkey.modulus). */
    static RSAPublicKey fixturePublic() throws Exception {
        String t = new String(Files.readAllBytes(new File(fixtures, "adb_testkey.modulus").toPath()), StandardCharsets.US_ASCII);
        BigInteger n = null, e = null;
        for (String line : t.split("\n")) {
            if (line.startsWith("n=")) n = new BigInteger(line.substring(2).trim(), 16);
            if (line.startsWith("e=")) e = new BigInteger(line.substring(2).trim());
        }
        return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, e));
    }

    static AdbKey testKey;

    static void key() throws Exception {
        testKey = AdbKey.generate();
        AdbKey k = testKey;
        String want = new String(Files.readAllBytes(new File(fixtures, "adb_testkey.pub").toPath()),
                StandardCharsets.US_ASCII).trim().split(" ")[0];
        String got = Base64.getEncoder().encodeToString(AdbKey.encodePublic(fixturePublic()));
        check("public key text equals adb keygen's (android_pubkey_encode)", want.equals(got));
        byte[] token = new byte[20];
        for (int i = 0; i < 20; i++) token[i] = (byte) (i * 13 + 5);
        byte[] sig = k.sign(token);
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(k.priv);
        byte[] di = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};
        byte[] in = new byte[di.length + token.length];
        System.arraycopy(di, 0, in, 0, di.length);
        System.arraycopy(token, 0, in, di.length, token.length);
        s.update(in);
        check("AUTH signature = PKCS#1 v1.5 over SHA-1 DigestInfo || token", Arrays.equals(sig, s.sign()));
        Signature v = Signature.getInstance("NONEwithRSA");
        v.initVerify(k.pub);
        v.update(in);
        check("signature verifies with the public key", v.verify(sig) && sig.length == 256);
        byte[] payload = k.publicPayload("lumen-hdr@projector");
        String ps = new String(payload, StandardCharsets.US_ASCII);
        check("RSAPUBLICKEY payload = base64, name, NUL", ps.equals(Base64.getEncoder().encodeToString(
                AdbKey.encodePublic(k.pub)) + " lumen-hdr@projector\0"));
        File dir = Files.createTempDirectory("lhkey").toFile();
        AdbKey a = AdbKey.loadOrCreate(dir), b = AdbKey.loadOrCreate(dir);
        check("a key made once and kept", a.pub.getModulus().equals(b.pub.getModulus())
                && a.pub.getModulus().bitLength() == 2048 && a.pub.getPublicExponent().intValue() == 65537);
        for (File f : dir.listFiles()) f.delete();
        dir.delete();
    }

    // ---- client against a scripted adbd -----------------------------------------------------------------------------

    /**
     * A fake adbd on two NIO pipes (java.io piped streams break when a writing thread ends, and the scripts below run
     * on several threads): every message the client sent is logged.
     */
    static final class FakeAdbd {
        final InputStream fromClient, toClient;
        final OutputStream toServer, fromServer;
        final List<String> got = new ArrayList<>();

        FakeAdbd() throws IOException {
            Pipe up = Pipe.open(), down = Pipe.open();
            toServer = Channels.newOutputStream(up.sink());
            fromClient = Channels.newInputStream(up.source());
            fromServer = Channels.newOutputStream(down.sink());
            toClient = Channels.newInputStream(down.source());
        }

        AdbProtocol.Message read() throws IOException {
            AdbProtocol.Message m = AdbProtocol.read(fromClient);
            got.add(AdbProtocol.name(m.command) + " " + m.arg0 + " " + m.arg1);
            return m;
        }

        void send(int c, int a0, int a1, String data) throws IOException {
            fromServer.write(AdbProtocol.encode(c, a0, a1, data == null ? null : data.getBytes(StandardCharsets.UTF_8)));
            fromServer.flush();
        }

        AdbClient client() { return new AdbClient(toClient, toServer, () -> { }, null); }
    }

    static boolean verifies(RSAPublicKey pub, byte[] token, byte[] sig) {
        BigInteger m = new BigInteger(1, sig).modPow(pub.getPublicExponent(), pub.getModulus());
        byte[] block = AdbKey.fixed(m, 256, false);
        return block[0] == 0 && block[1] == 1
                && Arrays.equals(Arrays.copyOfRange(block, 236, 256), token);
    }

    static void client() throws Exception {
        AdbKey k = testKey;
        byte[] token = new byte[20];
        Arrays.fill(token, (byte) 7);

        // known key
        FakeAdbd d = new FakeAdbd();
        AtomicBoolean signedOk = new AtomicBoolean();
        Thread t = new Thread(() -> {
            try {
                AdbProtocol.Message c = d.read();
                d.fromServer.write(AdbProtocol.encode(AdbProtocol.AUTH, 1, 0, token));
                AdbProtocol.Message s = d.read();
                signedOk.set(c.command == AdbProtocol.CNXN && s.command == AdbProtocol.AUTH && s.arg0 == 2
                        && verifies(k.pub, token, s.data));
                d.send(AdbProtocol.CNXN, AdbProtocol.VERSION, 4096, "device::ro.product.name=x50");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        t.start();
        AdbClient c = d.client();
        AtomicBoolean prompted = new AtomicBoolean();
        c.handshake(k, "lumen-hdr@projector", () -> prompted.set(true), 1000);
        t.join();
        check("known key: signature accepted, connected, no prompt", signedOk.get() && !prompted.get()
                && c.banner.startsWith("device::"));

        // shell: OKAY, two WRTE, CLSE; the client acks every WRTE and closes
        Thread sh = new Thread(() -> {
            try {
                AdbProtocol.Message o = d.read();
                int local = o.arg0;
                d.send(AdbProtocol.OKAY, 99, local, null);
                d.send(AdbProtocol.WRTE, 99, local, "uid=");
                d.read();
                d.send(AdbProtocol.WRTE, 99, local, "0\n");
                d.read();
                d.send(AdbProtocol.CLSE, 99, local, null);
                d.read();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        sh.start();
        String out = c.shell("id -u");
        sh.join();
        check("shell output collected", out.equals("uid=0\n"));
        check("shell: OPEN, an OKAY per WRTE, CLSE back", d.got.subList(2, 6).equals(Arrays.asList(
                "OPEN 1 0", "OKAY 1 99", "OKAY 1 99", "CLSE 1 99")));

        // root: output, then adbd goes away (EOF)
        Thread rt = new Thread(() -> {
            try {
                AdbProtocol.Message o = d.read();
                d.send(AdbProtocol.OKAY, 5, o.arg0, null);
                d.send(AdbProtocol.WRTE, 5, o.arg0, "restarting adbd as root\n");
                d.read();
                d.fromServer.close();
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        rt.start();
        String r = c.service("root:");
        rt.join();
        check("root: answer read up to the restart", r.equals("restarting adbd as root\n"));

        // unknown key: second token -> public key -> prompt -> CNXN
        FakeAdbd u = new FakeAdbd();
        AtomicBoolean keyOk = new AtomicBoolean();
        Thread ut = new Thread(() -> {
            try {
                u.read();
                u.fromServer.write(AdbProtocol.encode(AdbProtocol.AUTH, 1, 0, token));
                u.read();
                u.fromServer.write(AdbProtocol.encode(AdbProtocol.AUTH, 1, 0, token));
                AdbProtocol.Message pk = u.read();
                keyOk.set(pk.arg0 == 3 && new String(pk.data, StandardCharsets.US_ASCII)
                        .equals(new String(k.publicPayload("lumen-hdr@projector"), StandardCharsets.US_ASCII)));
                u.send(AdbProtocol.CNXN, AdbProtocol.VERSION, 4096, "device::");
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        ut.start();
        AtomicBoolean p2 = new AtomicBoolean();
        u.client().handshake(k, "lumen-hdr@projector", () -> p2.set(true), 1000);
        ut.join();
        check("unknown key: public key offered, prompt told, connected", keyOk.get() && p2.get());

        // a third token after the key: refused
        FakeAdbd x = new FakeAdbd();
        Thread xt = new Thread(() -> {
            try {
                x.read();
                for (int i = 0; i < 3; i++) {
                    x.fromServer.write(AdbProtocol.encode(AdbProtocol.AUTH, 1, 0, token));
                    x.read();
                }
            } catch (IOException ignored) {
                // the client gave up
            }
        });
        xt.start();
        try {
            x.client().handshake(k, "n", null, 1000);
            check("key refused after the prompt", false);
        } catch (AdbClient.AuthRefused e) {
            check("key refused after the prompt", true);
        }
        xt.join(2000);

        // a refused service: CLSE(0, local)
        FakeAdbd y = new FakeAdbd();
        Thread yt = new Thread(() -> {
            try {
                AdbProtocol.Message o = y.read();
                y.send(AdbProtocol.CLSE, 0, o.arg0, null);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        yt.start();
        try {
            y.client().shell("x");
            check("refused service throws", false);
        } catch (IOException e) {
            check("refused service throws", e.getMessage().contains("refused"));
        }
        yt.join();
    }

    // ---- support table ----------------------------------------------------------------------------------------------

    /** The probe's output on a unit of the made-up table's package (fixtures/support.rows). */
    static final String UNIT = "model=M0001\nlumen=1.0.10-beta30\nkrel=5.15.0-test-g0123abcd\nmdis=0\n"
            + "drv_kdrv_xc=" + "a".repeat(64) + "\ndrv_utpa2k=" + "b".repeat(64) + "\ndrv_mik=" + "c".repeat(64)
            + "\nuid=2000\nloaded=0\n";
    static Support.Table table;

    static void refused(String name, String text) {
        try {
            Support.load(text);
            check(name, false);
        } catch (IllegalArgumentException e) {
            check(name, true);
        }
    }

    static void support() throws Exception {
        table = Support.load(new String(Files.readAllBytes(new File(fixtures, "support.rows").toPath()),
                StandardCharsets.UTF_8));
        check("table: model property, probe made from it, one row", table.modelProp.equals("ro.test.model")
                && table.probe.startsWith("echo model=$(getprop ro.test.model);") && table.rows.length == 1
                && table.rows[0].id.equals("test-v1") && table.rows[0].codes.length == 2
                && table.rows[0].codes[1].equals("M0002") && table.rows[0].kernel.equals("5.15.0-test-g0123abcd")
                && table.rows[0].asset.equals("lumen_hdr_test.ko") && table.rows[0].assetSha.equals("d".repeat(64))
                && table.rows[0].drivers().equals("a".repeat(64) + "," + "b".repeat(64) + "," + "c".repeat(64)));
        String row = "row r M1 5.15.0 " + "a".repeat(64) + " " + "b".repeat(64) + " " + "c".repeat(64) + " x.ko "
                + "d".repeat(64);
        check("comments and blank lines are skipped", Support.load("# c\n\nmodel_prop ro.x\n  \n" + row + "\n")
                .rows.length == 1);
        refused("no model_prop: refused", row + "\n");
        refused("no row: refused", "model_prop ro.x\n");
        refused("two model_prop lines: refused", "model_prop ro.x\nmodel_prop ro.y\n" + row);
        try {
            Support.load("model_prop ro.x;reboot\n" + row);
            check("a model property with shell characters: refused, the line named", false);
        } catch (IllegalArgumentException e) {
            check("a model property with shell characters: refused, the line named",
                    String.valueOf(e.getMessage()).startsWith("line 1: model_prop"));
        }
        refused("an unknown line: refused", "model_prop ro.x\n" + row + "\nload everything\n");
        refused("a row with a field missing: refused", "model_prop ro.x\n" + row.replace(" x.ko", ""));
        refused("a row with a field too many: refused", "model_prop ro.x\n" + row + " extra");
        refused("a short driver hash: refused", "model_prop ro.x\n" + row.replace("b".repeat(64), "bbbb"));
        refused("a kernel module that is not a .ko: refused", "model_prop ro.x\n" + row.replace("x.ko", "x.sh"));
        refused("a module hash in capitals: refused", "model_prop ro.x\n" + row.replace("d".repeat(64), "D".repeat(64)));
        refused("a kernel release with shell characters: refused", "model_prop ro.x\n" + row.replace(" 5.15.0 ",
                " 5.15.0;id "));
        refused("an empty model list: refused", "model_prop ro.x\n" + row.replace(" M1 ", " , "));
        try {
            Support.probe("ro.x$(id)");
            check("a probe of a bad property is refused", false);
        } catch (IllegalArgumentException e) {
            check("a probe of a bad property is refused", true);
        }
        Support.Match m = Support.match(table, Support.parse(UNIT));
        check("unit of the table's package: supported, its kernel module", m.verdict == Support.Verdict.OK
                && m.row.asset.equals("lumen_hdr_test.ko"));
        check("second model of the row: supported", Support.match(table, Support.parse(UNIT.replace("M0001", "M0002")))
                .verdict == Support.Verdict.OK);
        check("another model: other model", Support.match(table, Support.parse(UNIT.replace("M0001", "M0009")))
                .verdict == Support.Verdict.MODEL);
        check("another kernel build: kernel", Support.match(table, Support.parse(UNIT.replace("g0123abcd",
                "g0000000"))).verdict == Support.Verdict.KERNEL);
        for (String d : new String[]{"a", "b", "c"}) {
            check("other display driver " + d + ": driver", Support.match(table, Support.parse(UNIT.replace(
                    d.repeat(64), "0".repeat(64)))).verdict == Support.Verdict.DRIVER);
        }
        String noDrv = UNIT.replaceAll("drv_([a-z_0-9]+)=[0-9a-f]+", "drv_$1=");
        Support.Match nr = Support.match(table, Support.parse(noDrv));
        check("drivers unreadable without root: NEED_ROOT with the row", nr.verdict == Support.Verdict.NEED_ROOT
                && nr.row != null);
        check("drivers unreadable as root: driver", Support.match(table, Support.parse(noDrv.replace("uid=2000",
                "uid=0"))).verdict == Support.Verdict.DRIVER);
        check("module loading disabled", Support.match(table, Support.parse(UNIT.replace("mdis=0", "mdis=1")))
                .verdict == Support.Verdict.MODULES_DISABLED);
        check("summary names model, version, kernel, drivers", Support.parse(UNIT).summary().equals(
                "model M0001, Lumen OS 1.0.10-beta30, kernel 5.15.0-test-g0123abcd, drivers aaaaaaaa/bbbbbbbb/cccccccc"));
        check("empty reading: other model, nothing crashes", Support.match(table, Support.parse("")).verdict
                == Support.Verdict.MODEL);
        Support.Table two = Support.load("model_prop ro.x\n" + row.replace(" M1 ", " M0009 ") + "\n"
                + row.replace("row r ", "row r2 ").replace(" M1 ", " M0001 ").replace("5.15.0", "5.15.0-test-g0123abcd"));
        Support.Match second = Support.match(two, Support.parse(UNIT));
        check("the matching row of two: the second", second.verdict == Support.Verdict.OK && second.row.id.equals("r2"));
        Support.Match furthest = Support.match(two, Support.parse(UNIT.replace("g0123abcd", "g0000000")));
        check("no row fits: the verdict of the row it got furthest through", furthest.verdict == Support.Verdict.KERNEL
                && furthest.row == null);
    }

    // ---- guard files ------------------------------------------------------------------------------------------------

    static void guardLink() throws Exception {
        File dir = Files.createTempDirectory("lhlink").toFile();
        GuardLink l = new GuardLink(dir);
        String t = l.request("200");
        String w = new String(Files.readAllBytes(new File(dir, "want").toPath()), StandardCharsets.US_ASCII);
        check("want = level + token, one line", w.equals("200 " + t + "\n") && l.wanted().equals("200"));
        check("an empty state file for the guard", new File(dir, "state").isFile() && new File(dir, "state").length() == 0);
        try {
            l.request("999");
            check("unknown level refused", false);
        } catch (IllegalArgumentException e) {
            check("unknown level refused", true);
        }
        String t2 = l.request("off");
        check("each request a new token", !t.equals(t2) && l.wanted().equals("off"));
        GuardLink.State s = GuardLink.parse("guard=1\nwant=200\ntoken=" + t + "\nloaded=1\nenable=1\npanel=2000\nhdr=1\n"
                + "pq=1\nerr=\nend=1\n", 5000);
        check("state: on at 200 nits, HDR10, curve active", s.on() && s.panelNits() == 200 && s.hdr10()
                && s.curveActive() && s.err().isEmpty() && s.answered(t));
        check("state of an earlier boot is not trusted", s.thisBoot(4000) && !s.thisBoot(6000));
        check("an answer to another request is not this one", !s.answered(t2) && !s.answered(""));
        check("a half-written state is not an answer", !GuardLink.parse("guard=1\ntoken=" + t + "\n", 5000).answered(t));
        for (File f : dir.listFiles()) f.delete();
        dir.delete();
    }

    // ---- loader on a scripted unit ----------------------------------------------------------------------------------

    /** A unit seen through adbd: root or not, what each probe shows, every command and service in order. */
    static final class Unit implements LegacyRootLoader.Adb {
        boolean root, rootAllowed = true, driversNeedRoot, loaded;
        String facts = UNIT, rootAnswer = "restarting adbd as root\n";
        final List<String> log = new ArrayList<>();

        @Override
        public LegacyRootLoader.Conn open() {
            log.add("open " + (root ? "root" : "shell"));
            return new LegacyRootLoader.Conn() {
                @Override
                public String shell(String cmd) {
                    if (cmd.equals(table.probe)) {
                        log.add("probe");
                        String f = facts.replace("uid=2000", root ? "uid=0" : "uid=2000")
                                .replace("loaded=0", loaded ? "loaded=1" : "loaded=0");
                        return driversNeedRoot && !root ? f.replaceAll("drv_([a-z_0-9]+)=[0-9a-f]+", "drv_$1=") : f;
                    }
                    if (cmd.equals("id -u")) return root ? "0\n" : "2000\n";
                    if (cmd.contains("LHDR_STAGED")) {
                        log.add("stage");
                        return root ? "LHDR_STAGED\n" : "cp: Permission denied\n";
                    }
                    if (cmd.contains("LHDR_GUARD_OK")) {
                        log.add("guard");
                        return root ? "LHDR_GUARD_OK 4242\n" : "LHDR_GUARD_FAILED\n";
                    }
                    if (cmd.equals(LegacyRootLoader.OFF_COMMAND)) {
                        log.add("off");
                        if (root) loaded = false;
                        return loaded ? "LHDR_STILL\n" : "LHDR_OFF\n";
                    }
                    return "";
                }

                @Override
                public String service(String name) {
                    log.add(name);
                    if (name.equals("root:")) {
                        if (!rootAllowed) return rootAnswer;
                        root = true;
                        return "restarting adbd as root\n";
                    }
                    if (name.equals("unroot:")) {
                        root = false;
                        return "restarting adbd as non root\n";
                    }
                    return "";
                }

                @Override
                public void close() { }
            };
        }
    }

    static final String FILES = "/data/user/0/org.lumen.module.hdr/files", APP = "/data/user/0/org.lumen.module.hdr";
    static final String GSHA = "f".repeat(64);

    static LegacyRootLoader loader(Unit u) { return new LegacyRootLoader(table, u, ms -> { }, FILES, APP); }

    static void loader() throws Exception {
        Unit u = new Unit();
        List<LegacyRootLoader.Step> steps = new ArrayList<>();
        LegacyRootLoader l = loader(u);
        l.start(GSHA, steps::add);
        check("supported unit: all steps in order", steps.equals(Arrays.asList(LegacyRootLoader.Step.CONNECT, LegacyRootLoader.Step.CHECK,
                LegacyRootLoader.Step.ROOT, LegacyRootLoader.Step.STAGE, LegacyRootLoader.Step.GUARD, LegacyRootLoader.Step.UNROOT, LegacyRootLoader.Step.DONE)));
        check("supported unit: probe, root, stage and guard as root, unroot", u.log.equals(Arrays.asList("open shell", "probe",
                "root:", "open root", "stage", "guard", "unroot:")) && !u.root);
        String stage = l.stageCommand(table.rows[0], GSHA);
        check("stage copies the app's module and guard, checks both hashes",
                stage.contains("cp '" + FILES + "/lumen_hdr_test.ko' $D/lumen_hdr.ko")
                        && stage.contains(table.rows[0].assetSha + " ]") && stage.contains(GSHA + " ]")
                        && stage.contains("grep -q lumen_hdr_guard.sh; then kill $p"));
        String g = l.guardCommand(table.rows[0]);
        check("guard started detached with files, app dir, module sha, kernel, drivers",
                g.contains("exec setsid sh $D/lumen_hdr_guard.sh '" + FILES + "' '" + APP + "' "
                        + table.rows[0].assetSha + " '" + table.rows[0].kernel + "' " + table.rows[0].drivers())
                        && g.contains("</dev/null >/dev/null 2>&1 &"));

        Unit otherModel = new Unit();
        otherModel.facts = UNIT.replace("M0001", "M0009");
        throwsFailure("other model: unsupported", LegacyRootLoader.Reason.UNSUPPORTED, () -> loader(otherModel).start(GSHA, s -> { }));
        check("other model: stops before root", !otherModel.log.contains("root:") && !otherModel.log.contains("stage"));

        Unit refused = new Unit();
        refused.rootAllowed = false;
        refused.rootAnswer = "root access is disabled by system setting - enable in settings -> development options\n";
        try {
            loader(refused).start(GSHA, s -> { });
            check("root refused: failure with adbd's answer", false);
        } catch (LegacyRootLoader.Failure f) {
            check("root refused: failure with adbd's answer", f.reason == LegacyRootLoader.Reason.ROOT_REFUSED
                    && f.detail.contains("development options") && !refused.log.contains("stage"));
        }

        Unit silent = new Unit();
        silent.rootAllowed = false;
        silent.rootAnswer = "";
        throwsFailure("adbd back but not root: refused", LegacyRootLoader.Reason.ROOT_REFUSED,
                () -> loader(silent).start(GSHA, s -> { }));

        Unit nr = new Unit();
        nr.driversNeedRoot = true;
        loader(nr).start(GSHA, s -> { });
        check("drivers readable only as root: checked again as root, then staged", nr.log.equals(Arrays.asList(
                "open shell", "probe", "root:", "open root", "probe", "stage", "guard", "unroot:")));

        Unit other = new Unit();
        other.driversNeedRoot = true;
        other.facts = UNIT.replace("a".repeat(64), "0".repeat(64));
        throwsFailure("other drivers seen as root: unsupported, nothing staged", LegacyRootLoader.Reason.UNSUPPORTED,
                () -> loader(other).start(GSHA, s -> { }));
        check("other drivers: nothing staged", !other.log.contains("stage"));

        Unit already = new Unit();
        already.root = true;
        loader(already).start(GSHA, s -> { });
        check("adbd already root: no root:, no unroot:", !already.log.contains("root:") && !already.log.contains("unroot:")
                && already.log.contains("guard") && already.root);

        Unit off = new Unit();
        off.loaded = true;
        loader(off).offDirect(s -> { });
        check("off without a guard: root, disable + unload, unroot", off.log.equals(Arrays.asList("open shell", "probe",
                "root:", "open root", "off", "unroot:")) && !off.loaded && !off.root);
        Unit none = new Unit();
        loader(none).offDirect(s -> { });
        check("off with nothing loaded: no root", !none.log.contains("root:"));

        throwsFailure("no network debugging: NO_ADB", LegacyRootLoader.Reason.NO_ADB,
                () -> new LegacyRootLoader(table, () -> { throw new java.net.ConnectException("refused"); }, ms -> { }, FILES, APP)
                        .start(GSHA, s -> { }));
        throwsFailure("prompt not accepted: AUTH", LegacyRootLoader.Reason.AUTH,
                () -> new LegacyRootLoader(table, () -> { throw new AdbClient.AuthRefused("x"); }, ms -> { }, FILES, APP)
                        .start(GSHA, s -> { }));
        try {
            new LegacyRootLoader(table, u, ms -> { }, "/data/user/0/x'; reboot", APP);
            check("a path with shell characters is refused", false);
        } catch (IllegalArgumentException e) {
            check("a path with shell characters is refused", true);
        }
        try {
            l.stageCommand(table.rows[0], "abc");
            check("a malformed guard hash is refused", false);
        } catch (IllegalArgumentException e) {
            check("a malformed guard hash is refused", true);
        }
    }
}
