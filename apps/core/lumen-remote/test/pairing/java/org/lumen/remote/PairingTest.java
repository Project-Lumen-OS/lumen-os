// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import static com.google.common.truth.Truth.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import lumen.fake.Hooks;
import lumen.fake.Subject;
import lumen.fake.World;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * The pairing of a remote in a made-up Bluetooth world ({@link World}) on virtual time: which remote is paired, when, how the radio is shared,
 * when the reminder comes. What the engine did in each scenario is recorded in trace.txt beside this folder. A change of the pairing that is
 * meant changes it: the new one lies in build/gradle/lumen-remote/pairing/trace.txt after a run. Read the difference before you take it.
 *
 * The engine was checked against the two that it replaced with these scenarios. Where it does more: it pairs every remote of the table on every
 * projector (S03, S04), one that says General Discoverable or nothing at all (S08, S09), and connects a paired remote that Android left down (S26).
 */
final class PairingTest {
    static final int V_XGIMI = 0x000d;

    interface Body { void run(Subject s) throws Exception; }

    private record Sc(String id, String what, Body body) {}

    private static final List<Sc> ALL = new ArrayList<>();

    /** The engine keeps its state in static fields, as one process of Android does: each scenario gets the classes of Lumen anew. */
    private static final class Fresh extends ClassLoader {
        Fresh() { super(PairingTest.class.getClassLoader()); }

        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith("org.lumen.")) return super.loadClass(name, resolve);
            Class<?> known = findLoadedClass(name);
            if (known != null) return known;
            try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                if (in == null) throw new ClassNotFoundException(name);
                byte[] b = in.readAllBytes();
                return defineClass(name, b, 0, b.length);
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }
    }

    /** What the engine did in a scenario, as trace.txt has it. */
    private static String run(Sc scenario) throws Exception {
        World.reset();
        Hooks.setupEvents = 0;
        if (!STOCK_DEFAULT.contains(scenario.id)) World.prefs("lumen_remote").edit().putBoolean("ask_reconnect", true).apply();
        scenario.body.run((Subject) new Fresh().loadClass("org.lumen.remote.Engine").getDeclaredConstructor().newInstance());
        return "== " + scenario.id + " " + scenario.what + "\n" + String.join("\n", World.events) + "\n   setup events: " + (Hooks.setupEvents > 0 ? "yes" : "no") + "\n";
    }

    @TestFactory Stream<DynamicTest> everyScenario() throws Exception {
        Map<String, String> recorded = new HashMap<>();
        for (String one : Files.readString(Path.of(System.getProperty("pairing.trace"))).split("(?m)^(?=== )")) if (!one.isEmpty()) recorded.put(one.substring(3, 6), one);
        StringBuilder all = new StringBuilder();
        List<DynamicTest> tests = new ArrayList<>();
        for (Sc scenario : ALL) {
            String did = run(scenario);
            all.append(did);
            tests.add(DynamicTest.dynamicTest(scenario.id + " " + scenario.what, () -> assertThat(did).isEqualTo(recorded.remove(scenario.id))));
        }
        Path now = Path.of(System.getProperty("pairing.now"));
        Files.createDirectories(now.getParent());
        Files.writeString(now, all);
        tests.add(DynamicTest.dynamicTest("nothing more is recorded", () -> assertThat(recorded).isEmpty()));
        return tests.stream();
    }

    static void sc(String id, String what, Body b) { ALL.add(new Sc(id, what, b)); }

    static void checkpoint(Subject s, String label) {
        World.event("check " + label + ": scan " + World.scanState() + ", " + s.state());
    }

    static {
        sc("S01", "trial first boot, empty data: the Z9X remote (000d:3841) held in pairing mode", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("F4:22:7A:00:00:01", "XGIMI RC", V_XGIMI, 0x3841), true);
            World.run(20_000);
            checkpoint(s, "20s");
        });
        sc("S02", "trial first boot: the X50 / RS30 remote (000d:3840)", s -> {
            World.setupDone(false);
            World.ownName = "XGIMI X50 Ultra";
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("60:68:32:00:01:02", "XGIMI RC", V_XGIMI, 0x3840), true);
            World.run(20_000);
            checkpoint(s, "20s");
        });
        sc("S03", "trial first boot: the RC-S3R remote (000d:3843, name Xgimi-RC-S3R)", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("14:C1:9F:00:01:03", "Xgimi-RC-S3R", V_XGIMI, 0x3843), true);
            World.run(20_000);
            checkpoint(s, "20s");
        });
        sc("S04", "trial first boot: an XGIMI remote named BLuetooth 4.0 RC (stock name list)", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("C0:00:00:00:00:04", "BLuetooth 4.0 RC", V_XGIMI, 0x3838), true);
            World.run(20_000);
            checkpoint(s, "20s");
        });
        sc("S05", "first boot: another XGIMI product discoverable nearby (never a remote)", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:05", "XGIMI X50 Ultra", 0, 0);
            r.flags = 0x06;
            r.hidUuid = false;
            World.pairingMode(r, true);
            World.Remote r2 = World.remote("C0:00:00:00:00:15", "XGIMI Sound 2", 0, 0);
            World.pairingMode(r2, true);
            World.run(20_000);
            checkpoint(s, "20s");
        });
        sc("S06", "first boot: an advertiser carrying this projector's own adapter name", s -> {
            World.setupDone(false);
            World.ownName = "XGIMI RC";
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("C0:00:00:00:00:06", "XGIMI RC", V_XGIMI, 0x3841), true);
            World.run(20_000);
            checkpoint(s, "20s");
        });
        sc("S07", "first boot: a remote name in a non-connectable advertisement", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:07", "XGIMI RC", V_XGIMI, 0x3841);
            r.connectable = false;
            World.pairingMode(r, true);
            World.run(20_000);
            checkpoint(s, "20s");
        });
        sc("S08", "after setup, nothing bonded: remote advertising LE General Discoverable", s -> {
            World.setupDone(true);
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:08", "XGIMI RC", V_XGIMI, 0x3840);
            r.flags = 0x06;
            World.pairingMode(r, true);
            World.run(20_000);
            checkpoint(s, "20s");
        });
        sc("S09", "after setup, nothing bonded: remote advertising no flags but the HID service", s -> {
            World.setupDone(true);
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:09", "XGIMI RC", V_XGIMI, 0x3840);
            r.flags = -1;
            World.pairingMode(r, true);
            World.run(20_000);
            checkpoint(s, "20s");
        });
        sc("S10", "after setup, a remote is bonded: the user asks to pair, a remote named XGIMI Remote", s -> {
            World.setupDone(true);
            World.bondedRemote("F4:22:7A:00:00:01", "XGIMI RC", V_XGIMI, 0x3841, true);
            s.start();
            World.run(5_000);
            s.pair();
            World.run(1_000);
            World.pairingMode(World.remote("C0:00:00:00:00:10", "XGIMI Remote", V_XGIMI, 0x3842), true);
            World.run(20_000);
            checkpoint(s, "26s");
        });
        sc("S11", "after setup, the bonded remote is asleep: a NEW remote in pairing mode in the boot window", s -> {
            World.setupDone(true);
            World.bondedRemote("F4:22:7A:00:00:01", "XGIMI RC", V_XGIMI, 0x3841, false);
            s.start();
            World.run(15_000);
            World.pairingMode(World.remote("C0:00:00:00:00:11", "XGIMI RC", V_XGIMI, 0x3840), true);
            World.run(30_000);
            checkpoint(s, "45s");
        });
        sc("S12", "after setup, the bonded remote was reset (lost its keys): it advertises pairing mode", s -> {
            World.setupDone(true);
            World.Remote r = World.bondedRemote("F4:22:7A:00:00:01", "XGIMI RC", V_XGIMI, 0x3841, false);
            s.start();
            World.run(12_000);
            r.sleeping = false;
            r.lostKeys = true;
            World.pairingMode(r, true);
            World.run(30_000);
            checkpoint(s, "42s");
        });
        sc("S13", "after setup, no remote anywhere: the scan budget (fast, then balanced, then off)", s -> {
            World.setupDone(true);
            s.start();
            World.run(60_000);
            checkpoint(s, "1min");
            World.run(120_000);
            checkpoint(s, "3min");
            World.run(58 * 60_000);
            checkpoint(s, "61min");
        });
        sc("S14", "after setup, nothing bonded, Bluetooth headphones connected: radio sharing", s -> {
            World.setupDone(true);
            World.audio = true;
            s.start();
            World.run(10_000);
            checkpoint(s, "10s");
        });
        sc("S15", "first boot: the remote asks for a PIN (variant 0): left to the system dialog", s -> {
            World.setupDone(false);
            World.pairVariant = 0;
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("C0:00:00:00:00:15", "XGIMI RC", V_XGIMI, 0x3841), true);
            World.run(8_000);
            checkpoint(s, "13s");
        });
        sc("S16", "after setup: the user removes the only remote's bond (remote lost)", s -> {
            World.setupDone(true);
            World.Remote r = World.bondedRemote("F4:22:7A:00:00:01", "XGIMI RC", V_XGIMI, 0x3841, true);
            s.start();
            World.run(10_000);
            r.sleeping = true;
            World.removeBond(World.device(r.addr));
            World.run(20_000);
            checkpoint(s, "30s");
        });
        sc("S17", "trial: Bluetooth runtime permissions missing at first start (no default grant)", s -> {
            World.setupDone(false);
            World.perms.clear();
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("F4:22:7A:00:00:01", "XGIMI RC", V_XGIMI, 0x3841), true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S18", "reboot with a bonded remote that is awake: it must come back by itself, no prompt", s -> {
            World.setupDone(true);
            World.Remote r = World.bondedRemote("F4:22:7A:00:00:01", "XGIMI RC", V_XGIMI, 0x3841, false);
            s.start();
            World.run(3_000);
            World.wake(r);
            World.run(90_000);
            checkpoint(s, "93s");
        });
        sc("S19", "Bluetooth off, then on again (first boot, no remote)", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.bt(false);
            World.run(5_000);
            checkpoint(s, "off");
            World.bt(true);
            World.run(10_000);
            checkpoint(s, "on");
        });
        sc("S20", "screen off and on (first boot, no remote)", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.screen(false);
            World.run(5_000);
            checkpoint(s, "off");
            World.screen(true);
            World.run(10_000);
            checkpoint(s, "on");
        });
    }

    static {
        sc("S21", "trial first boot: an XGIMI remote named in Chinese (RS30 stock name 极米遥控器)", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("C0:00:00:00:00:21", "\u6781\u7c73\u9065\u63a7\u5668", V_XGIMI, 0x3840), true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S22", "after setup: the user asks to pair, a Bluetooth LE keyboard in pairing mode", s -> {
            World.setupDone(true);
            s.start();
            World.run(5_000);
            s.pair();
            World.run(1_000);
            World.pairingMode(World.remote("C0:00:00:00:00:22", "Logitech K380", 0x046d, 0xb342), true);
            World.run(20_000);
            checkpoint(s, "26s");
        });
        sc("S23", "first boot: the same keyboard in pairing mode, nobody asked: never bonded unattended", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("C0:00:00:00:00:23", "Logitech K380", 0x046d, 0xb342), true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S24", "first boot: the XGIMI music controller (X_Remote) in pairing mode: not a remote", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("C0:00:00:00:00:24", "XGIMI X_Remote", V_XGIMI, 0x3839), true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S25", "trial on a Z9X with an X50 remote, permissions not granted by default, self-grant works", s -> {
            World.setupDone(false);
            World.perms.clear();
            World.ownName = "XGIMI Z9X";
            s.start();
            World.run(5_000);
            World.pairingMode(World.remote("C0:00:00:00:00:25", "XGIMI RC", V_XGIMI, 0x3840), true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
    }

    static {
        sc("S26", "the app process restarts 30 min after boot (not a boot), the bonded remote is awake, the stack does not reconnect it", s -> {
            World.now = 30 * 60_000;
            World.hidAutoConnect = false;
            World.setupDone(true);
            World.Remote r = World.bondedRemote("F4:22:7A:00:00:01", "XGIMI RC", V_XGIMI, 0x3840, false);
            r.sleeping = false;
            s.start();
            World.run(15_000);
            checkpoint(s, "15s");
        });
    }

    /** The stock RcPair pairing advert's manufacturer data (company 0x000D): 38 38 02 00 00 0x, X_Remote 39 38 02. */
    static final byte[] RC_MARK = {0x38, 0x38, 0x02, 0x00, 0x00, 0x00}, MUSIC_MARK = {0x39, 0x38, 0x02, 0x00, 0x00, 0x00};

    static {
        sc("S27", "trial first boot (RS30): the remote's pairing advert carries the stock mark, its flags no discoverable bit", s -> {
            World.setupDone(false);
            World.ownName = "XGIMI RS30";
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:27", "XGIMI RC", V_XGIMI, 0x3840);
            r.flags = 0x04;
            r.xgimiData = RC_MARK;
            World.pairingMode(r, true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S28", "trial first boot: the pairing advert has the stock mark and no name (the name only in the scan response)", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:28", null, V_XGIMI, 0x3840);
            r.xgimiData = RC_MARK;
            World.pairingMode(r, true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S29", "first boot: the music controller's mark without a name: not a remote", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:29", null, V_XGIMI, 0x3839);
            r.xgimiData = MUSIC_MARK;
            World.pairingMode(r, true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S30", "trial first boot: a table remote with flags but no discoverable bit and no mark (stock checks no flags)", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:30", "XGIMI RC", V_XGIMI, 0x3840);
            r.flags = 0x04;
            World.pairingMode(r, true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S31", "after setup, nothing bonded: the same advert without discoverable bit or mark is not bonded", s -> {
            World.setupDone(true);
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:31", "XGIMI RC", V_XGIMI, 0x3840);
            r.flags = 0x04;
            World.pairingMode(r, true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S32", "first boot: another device with the 0x000D company id and no HID service", s -> {
            World.setupDone(false);
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:32", "TI SensorTag", 0, 0);
            r.hidUuid = false;
            r.flags = 0x06;
            r.xgimiData = new byte[] {0x01, 0x02};
            World.pairingMode(r, true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S33", "after setup, the bonded remote was reset: its pairing advert has the stock mark, no Limited flag", s -> {
            World.setupDone(true);
            World.Remote r = World.bondedRemote("F4:22:7A:00:00:33", "XGIMI RC", V_XGIMI, 0x3840, false);
            s.start();
            World.run(12_000);
            r.sleeping = false;
            r.lostKeys = true;
            r.flags = 0x04;
            r.xgimiData = RC_MARK;
            World.pairingMode(r, true);
            World.run(30_000);
            checkpoint(s, "42s");
        });
    }

    /** A projector that had a remote before (the remote-lost prompt is armed), with these remembered addresses. */
    static void hadRemote(String... remembered) {
        World.prefs("lumen_remote").edit().putBoolean("had_remote", true)
                .putStringSet("bonded_addrs", new java.util.HashSet<>(java.util.Arrays.asList(remembered))).apply();
    }

    /** Which bond is the remote: two real units and the HID identity of a bond. */
    static {
        sc("S34", "X50 (live 2026-11-29): an old XGIMI RC bonded and gone, the Xgimi-RC-X50 (000d:3843) in use links at boot,"
                + " a keyboard bonded too, the remembered addresses hold another projector's remote", s -> {
            World.setupDone(true);
            World.ownName = "XGIMI X50 Ultra";
            hadRemote("C8:85:41:00:01:04");
            World.bondedRemote("60:68:32:00:01:02", "XGIMI RC", V_XGIMI, 0x3840, false);
            World.bondedRemote("C0:00:00:00:00:34", "Logitech K380", 0x046d, 0xb342, true);
            World.Remote x = World.bondedRemote("E0:72:A1:00:01:05", "Xgimi-RC-X50", V_XGIMI, 0x3843, false);
            s.start();
            World.run(3_000);
            World.wake(x);
            World.run(90_000);
            checkpoint(s, "93s");
        });
        sc("S35", "HB (live 2026-11-29): an old XGIMI RC bonded and gone, the Xgimi-RC-Z9XHB (000d:3843) in use;"
                + " standby, then a wake that its key follows", s -> {
            World.setupDone(true);
            hadRemote();
            World.bondedRemote("F4:22:7A:00:01:06", "XGIMI RC", V_XGIMI, 0x3841, false);
            World.Remote h = World.bondedRemote("C8:85:41:00:01:04", "Xgimi-RC-Z9XHB", V_XGIMI, 0x3843, true);
            s.start();
            World.run(75_000);
            checkpoint(s, "75s");
            h.sleeping = true;
            World.linkDown(World.device(h.addr));
            World.screen(false);
            World.run(60_000);
            World.screen(true);
            World.run(2_000);
            World.wake(h);
            World.run(90_000);
            checkpoint(s, "wake +92s");
        });
        sc("S36", "a bonded remote the stack has no name for, its input device has a table HID id (000d:3843):"
                + " the remote, also while it sleeps", s -> {
            World.setupDone(true);
            hadRemote();
            World.Remote r = World.remote("E0:72:A1:00:00:36", null, V_XGIMI, 0x3843);
            World.device(r.addr).bond = android.bluetooth.BluetoothDevice.BOND_BONDED;
            r.sleeping = true;
            s.start();
            World.run(3_000);
            World.wake(r);
            World.run(90_000);
            checkpoint(s, "used");
            r.sleeping = true;
            World.linkDown(World.device(r.addr));
            World.screen(false);
            World.run(10_000);
            World.screen(true);
            World.run(70_000);
            checkpoint(s, "asleep");
        });
        sc("S37", "X50: only the old XGIMI RC bonded and it never comes back: the remote-lost prompt still shows", s -> {
            World.setupDone(true);
            World.ownName = "XGIMI X50 Ultra";
            hadRemote();
            World.bondedRemote("60:68:32:00:01:02", "XGIMI RC", V_XGIMI, 0x3840, false);
            s.start();
            World.run(75_000);
            checkpoint(s, "75s");
        });
        sc("S38", "only the XGIMI music controller (000d:3839) bonded and connected: never counted as the remote", s -> {
            World.setupDone(true);
            hadRemote();
            World.bondedRemote("C0:00:00:00:00:38", "XGIMI X_Remote", V_XGIMI, 0x3839, true);
            s.start();
            World.run(75_000);
            checkpoint(s, "75s");
        });
    }

    /**
     * The reminder of the remote with the user's settings as they ship ("Show the remote reminder at start" off, the stock
     * rule): every other scenario runs with it on, these without.
     */
    static final java.util.Set<String> STOCK_DEFAULT = new java.util.HashSet<>(java.util.Arrays.asList("S39", "S40", "S41", "S54"));

    /** A projector powered by a smart plug: cold boot, the bonded remote asleep in a drawer, nobody presses a key. */
    static {
        sc("S39", "smart plug power-on, default settings: the bonded remote sleeps, no remote-lost prompt (stock)", s -> {
            World.setupDone(true);
            hadRemote();
            World.bondedRemote("F4:22:7A:00:00:39", "XGIMI RC", V_XGIMI, 0x3841, false);
            s.start();
            World.run(75_000);
            checkpoint(s, "75s");
        });
        sc("S40", "default settings: the only remote's bond is removed, no remote-lost prompt (stock); a remote held in"
                + " pairing mode still pairs by itself", s -> {
            World.setupDone(true);
            hadRemote();
            World.Remote r = World.bondedRemote("F4:22:7A:00:00:40", "XGIMI RC", V_XGIMI, 0x3841, true);
            s.start();
            World.run(10_000);
            r.sleeping = true;
            World.removeBond(World.device(r.addr));
            World.run(20_000);
            checkpoint(s, "30s");
            World.pairingMode(World.remote("C0:00:00:00:00:40", "XGIMI RC", V_XGIMI, 0x3841), true);
            World.run(20_000);
            checkpoint(s, "50s");
        });
        sc("S41", "smart plug power-on with the reminder on: it shows after 60 s", s -> {
            World.setupDone(true);
            hadRemote();
            World.prefs("lumen_remote").edit().putBoolean("ask_reconnect", true).apply();
            World.bondedRemote("F4:22:7A:00:00:41", "XGIMI RC", V_XGIMI, 0x3841, false);
            s.start();
            World.run(75_000);
            checkpoint(s, "75s");
        });
    }

    /** DB_RC_PAIR_ADV_HEX of the stock (Dangbei S9 v6.9.26), behind flags that say no discoverable mode. */
    static final byte[] DANGBEI_HELD = java.util.HexFormat.of().parseHex("0201040303121803198001080944616e67626569");

    /** The remote of the Dangbei S9 (live 2026-12-28): paired with Lumen OS Live, then with the system of the maker, then Live again with its old bond. */
    private static World.Remote dangbei() {
        World.setupDone(true);
        World.ownName = "Dangbei S9 Ultra Max";
        World.Remote r = World.bondedRemote("C0:00:00:00:00:42", "Dangbei", V_XGIMI, 0x3840, false);
        r.flags = 0x04;
        return r;
    }

    private static void held(World.Remote r) {
        r.sleeping = false;
        r.raw = DANGBEI_HELD;
        World.pairingMode(r, true);
    }

    static {
        sc("S42", "Dangbei: the bonded remote was paired with the system of the maker and does not answer to the old keys", s -> {
            World.Remote r = dangbei();
            s.start();
            World.run(12_000);
            r.lostKeys = true;
            held(r);
            World.run(30_000);
            checkpoint(s, "42s");
        });
        sc("S43", "Dangbei: the same, and it answers, but every link breaks at once", s -> {
            World.Remote r = dangbei();
            s.start();
            World.run(12_000);
            r.otherKeys = true;
            held(r);
            World.run(30_000);
            checkpoint(s, "42s");
        });
        sc("S44", "Dangbei: the bonded remote only wakes: its bond stays", s -> {
            World.Remote r = dangbei();
            s.start();
            World.run(12_000);
            r.sleeping = false;
            World.pairingMode(r, true);
            World.run(4_000);
            World.linkUp(World.device(r.addr));
            World.run(20_000);
            checkpoint(s, "36s");
        });
        sc("S45", "Dangbei: after the setup, nothing bonded, its keys are held", s -> {
            World.setupDone(true);
            s.start();
            World.run(5_000);
            World.Remote r = World.remote("C0:00:00:00:00:45", "Dangbei", V_XGIMI, 0x3840);
            r.flags = 0x04;
            held(r);
            World.run(20_000);
            checkpoint(s, "25s");
        });
    }

    /**
     * The remote of a JMGO: no mark, no appearance that a stock would ask for, and flags that say General at most. Its stock takes every advertisement
     * with its exact name for one of a remote whose keys are held.
     */
    private static World.Remote jmgo(boolean bonded) {
        World.setupDone(true);
        World.ownName = "JMGO N5S Ultra Max";
        World.remoteNames = new String[] {"RemoteControl", "JMGO Controller"};
        World.props.put("ro.lumen.remote.pair", "settings_menu");
        World.Remote r = bonded ? World.bondedRemote("C0:00:00:00:00:46", "JMGO Controller", 0x0525, 0x0001, false)
                : World.remote("C0:00:00:00:00:46", "JMGO Controller", 0x0525, 0x0001);
        r.flags = 0x06;
        r.hidUuid = false;
        return r;
    }

    /** A key press wakes the bonded remote {@code r}. It advertises, and its link comes up {@code linkMs} after the first time. */
    private static void wakes(World.Remote r, long linkMs) {
        r.sleeping = false;
        World.pairingMode(r, true);
        World.run(200 + linkMs);
        World.linkUp(World.device(r.addr));
        World.run(20_000);
    }

    /** Nobody knows whether a JMGO remote that only wakes has its name in the advertisement. If it has, its bond stays all the same. */
    @TestFactory Stream<DynamicTest> aWorkingRemoteKeepsItsBondWhenItsLinkIsLate() {
        return Stream.of(false, true).flatMap(user -> LongStream.iterate(100, ms -> ms < 6_000, ms -> ms + 100).mapToObj(ms -> DynamicTest.dynamicTest((user ? "Pair remote, " : "by itself, ") + ms + " ms", () -> {
            String did = run(new Sc("", "", s -> {
                World.Remote r = jmgo(true);
                s.start();
                World.run(5_000);
                if (user) s.pair();
                World.run(7_000);
                wakes(r, ms);
                checkpoint(s, "end");
            }));
            assertThat(did).doesNotContain("removeBond");
            assertThat(did).contains("connected=true bonded=1");
        })));
    }

    static {
        sc("S46", "JMGO: the bonded remote was paired with the system of the maker, its advert says General and no service", s -> {
            World.Remote r = jmgo(true);
            s.start();
            World.run(12_000);
            r.lostKeys = true;
            r.sleeping = false;
            World.pairingMode(r, true);
            World.run(30_000);
            checkpoint(s, "42s");
        });
        sc("S47", "JMGO: after the setup, nothing bonded, its advert has neither a discoverable mode nor a service", s -> {
            World.Remote r = jmgo(false);
            r.flags = 0x04;
            s.start();
            World.run(5_000);
            World.pairingMode(r, true);
            World.run(20_000);
            checkpoint(s, "25s");
        });
        sc("S48", "JMGO: the bonded remote only wakes: its bond stays", s -> {
            World.Remote r = jmgo(true);
            s.start();
            World.run(12_000);
            r.sleeping = false;
            World.pairingMode(r, true);
            World.run(2_000);
            World.pairingMode(r, false);
            World.linkUp(World.device(r.addr));
            World.run(20_000);
            checkpoint(s, "34s");
        });
        sc("S49", "JMGO: Pair remote says which keys its own remote has", s -> {
            jmgo(false);
            s.start();
            World.run(5_000);
            s.pair();
            World.run(1_000);
            checkpoint(s, "6s");
        });
        sc("S50", "JMGO: the bonded remote only wakes, its link comes up just before the look", s -> {
            World.Remote r = jmgo(true);
            s.start();
            World.run(12_000);
            wakes(r, 5_900);
            checkpoint(s, "38s");
        });
        sc("S51", "JMGO: the same while the user pairs", s -> {
            World.Remote r = jmgo(true);
            s.start();
            World.run(5_000);
            s.pair();
            World.run(7_000);
            wakes(r, 5_900);
            checkpoint(s, "38s");
        });
        sc("S52", "JMGO: the remote has the keys of the system of the maker, its link breaks each time, once just at the look", s -> {
            World.Remote r = jmgo(true);
            s.start();
            World.run(12_000);
            r.sleeping = false;
            r.otherKeys = true;
            World.pairingMode(r, true);
            World.run(6_100);
            World.linkUp(World.device(r.addr));
            World.run(350);
            World.pairingMode(r, true);
            World.run(30_000);
            checkpoint(s, "48s");
        });
    }

    /** The Dangbei S9 again (report of 2026-12-29): every link comes up, stays silent and breaks after five seconds, and no scan sees the remote meanwhile. */
    static {
        sc("S53", "Dangbei: the bonded remote has the keys of the system of the maker and stays silent, its keys are held", s -> {
            World.Remote r = dangbei();
            s.start();
            World.run(12_000);
            r.silent = true;
            held(r);
            World.run(40_000);
            checkpoint(s, "52s");
        });
        sc("S54", "Dangbei: the same without the reminder, the user only presses keys at first and holds them later", s -> {
            World.Remote r = dangbei();
            s.start();
            World.run(200_000);
            r.silent = true;
            for (int press = 0; press < 2; press++) {
                World.wake(r);
                World.run(9_000);
            }
            checkpoint(s, "218s");
            held(r);
            World.run(20_000);
            checkpoint(s, "238s");
        });
        sc("S55", "Dangbei: far away its link breaks twice before anybody could say something: its bond stays", s -> {
            World.Remote r = dangbei();
            s.start();
            World.run(12_000);
            r.sleeping = false;
            for (int link = 0; link < 3; link++) {
                World.linkUp(World.device(r.addr));
                World.device(r.addr).encrypted = false;
                World.run(2_900);
                World.linkDown(World.device(r.addr));
                World.run(5_000);
            }
            checkpoint(s, "36s");
        });
        sc("S56", "XGIMI: one silent link between good ones: its bond stays", s -> {
            World.setupDone(true);
            World.Remote r = World.bondedRemote("60:68:32:00:01:56", "XGIMI RC", V_XGIMI, 0x3840, false);
            s.start();
            World.run(12_000);
            for (int link = 0; link < 4; link++) {
                r.silent = link % 2 == 0;
                World.wake(r);
                World.run(9_000);
                World.linkDown(World.device(r.addr));
                World.run(1_000);
            }
            checkpoint(s, "52s");
        });
    }
}
