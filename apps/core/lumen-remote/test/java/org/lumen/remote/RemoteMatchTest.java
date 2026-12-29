// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.Arrays;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;

/** Which advertisement is a remote to pair, by the table of the remotes: unattended, in the first setup, and in the window that the user opens. */
final class RemoteMatchTest {
    /** Manufacturer data of company 0x000D in the stock RcPair pairing advert (09 FF 0D 00 38 38 02 00 00 0x). */
    static final byte[] MARK = {0x38, 0x38, 0x02, 0x00, 0x00, 0x00};
    static final byte[] MUSIC = {0x39, 0x38, 0x02, 0x00, 0x00, 0x00};

    private static void ok(String what, boolean c) {
        assertWithMessage(what).that(c).isTrue();
    }

    static RemoteAdvert adv(String name, boolean connectable, int flags, boolean hid) {
        return new RemoteAdvert(name, connectable, flags, hid, null, false, -50);
    }

    static RemoteAdvert mark(String name, int flags, boolean hid, byte[] data) {
        return new RemoteAdvert(name, true, flags, hid, data, false, -50);
    }

    static boolean auto(RemoteAdvert a, String own, boolean bonded) {
        return RemoteMatch.automatic(a, own, bonded, false);
    }

    static boolean firstRun(RemoteAdvert a, boolean bonded) {
        return RemoteMatch.automatic(a, "X", bonded, true);
    }

    @Test void everyRemoteOfTheTable() {
        int remotes = 0;
        for (RemoteCatalog.Row r : RemoteCatalog.ROWS) {
            if (r.kind != RemoteKind.BLE_REMOTE) continue;
            remotes++;
            for (String n : r.names) {
                // any XGIMI remote pairs on any projector: every table name, in pairing mode, unattended
                ok(r.id + " " + n + ": limited flag bonds", auto(adv(n, true, 0x05, true), "XGIMI Z9X", false));
                ok(r.id + " " + n + ": general flag bonds", auto(adv(n, true, 0x06, false), "XGIMI Z9X", true));
                ok(r.id + " " + n + ": no flags + HID, nothing bonded", auto(adv(n, true, -1, true), "X", false));
                ok(r.id + " " + n + ": no flags + HID, a remote bonded: no", !auto(adv(n, true, -1, true), "X", true));
                ok(r.id + " " + n + ": flags without discoverable after the setup: no", !auto(adv(n, true, 0x04, true), "X", false));
                ok(r.id + " " + n + ": flags without discoverable, first-run setup, nothing bonded (stock checks no flags)",
                        firstRun(adv(n, true, 0x04, true), false));
                ok(r.id + " " + n + ": flags without discoverable, first-run setup, a remote bonded: no",
                        !firstRun(adv(n, true, 0x04, true), true));
                ok(r.id + " " + n + ": first-run setup without HID and without discoverable: no", !firstRun(adv(n, true, 0x04, false), false));
                ok(r.id + " " + n + ": not connectable: no", !auto(adv(n, false, 0x05, true), "X", false));
                ok(r.id + " " + n + ": not connectable, first-run: no", !firstRun(adv(n, false, 0x04, true), false));
                ok(r.id + " " + n + ": own adapter name: no", !auto(adv(n, true, 0x05, true), n, false));
                ok(r.id + " " + n + ": contained in a longer name", RemoteMatch.isRemoteName("Remote " + n + " 2"));
                ok(r.id + " " + n + ": case ignored", RemoteMatch.isRemoteName(n.toLowerCase(java.util.Locale.ROOT)));
                ok(r.id + " " + n + ": binder pre-filter keeps it", RemoteMatch.worthPosting(adv(n, true, 0x05, false), false));
                ok(r.id + " " + n + ": manual window too", RemoteMatch.manual(adv(n, true, 0x05, true), "X"));
                ok(r.id + " " + n + ": stock pairing mark, flags without discoverable, a remote bonded",
                        auto(mark(n, 0x04, true, MARK), "X", true));
            }
            ok(r.id + ": has the pairing keys", !r.combo.isEmpty());
        }
        ok("at least 8 BLE remotes in the table", remotes >= 8);
    }

    @Test void theNamesOfOlderVersionsAndOfTheStock() {
        ok("XGIMI RC2 (Z9X 1.0 prefix rule)", auto(adv("XGIMI RC2", true, 0x05, false), "X", false));
        ok("xgimi rc (Z9X 1.0 ignored case)", auto(adv("xgimi rc", true, 0x05, false), "X", false));
        // X50 stock names stay accepted (exact list of com.xgimi.bluetoothservice)
        for (String n : new String[] {"BLuetooth 4.0 RC", "Aladdin RC", "XGIMI RC", "Dangbei"}) {
            ok("X50 stock name " + n, auto(adv(n, true, 0x05, true), "X", false));
        }
    }

    /** Other XGIMI products, the music controller, strangers. */
    @Test void whatIsNeverPairedUnattended() {
        for (String n : new String[] {"XGIMI X50 Ultra", "XGIMI Sound 2", "XGIMI C4 MIC", "XGIMI X_Remote", "Logitech K380",
                "MTK BLE Remote", "LE-XGIMI SoundGo", "XGIMI", ""}) {
            ok("not a remote: " + n, !auto(adv(n, true, 0x05, true), "X", false));
            ok("not a remote in the first-run setup: " + n, !firstRun(adv(n, true, 0x04, true), false));
        }
        ok("no name: no", !auto(adv(null, true, 0x05, true), "X", false));
        ok("no name, first-run: no", !firstRun(adv(null, true, 0x05, true), false));
    }

    /** RcPair of the stock of Dangbei (DB_RC_PAIR_ADV_HEX): the HID service, the appearance of a remote and its name, in this order. */
    @Test void theRemoteOfDangbei() {
        byte[] held = HexFormat.of().parseHex("0201060303121803198001080944616e67626569050a00000000");
        ok("behind the flags", RemoteMatch.dangbeiPairing(held));
        ok("alone", RemoteMatch.dangbeiPairing(Arrays.copyOfRange(held, 3, 20)));
        ok("cut off", !RemoteMatch.dangbeiPairing(Arrays.copyOf(held, 19)));
        held[19] = 'I';
        ok("another name", !RemoteMatch.dangbeiPairing(held));
        ok("nothing", !RemoteMatch.dangbeiPairing(null) && !RemoteMatch.dangbeiPairing(new byte[0]));
        RemoteAdvert a = new RemoteAdvert("Dangbei", true, -1, true, null, true, -50);
        ok("a new one, though another is bonded", auto(a, "Dangbei S9 Ultra Max", true));
        ok("it is no reset one without that", !adv("Dangbei", true, -1, true).stockPairingMark());
        ok("the projector itself", !auto(a, "Dangbei", false));
    }

    /** RcPair of the stock (BluRemConService RC_PAIR_ADV_HEX): HID + 0x000D 38 38 02 00 00, flags ignored. */
    @Test void theMarkOfThePairingMode() {
        ok("mark: no name in the advert bonds", auto(mark(null, -1, true, MARK), "X", false));
        ok("mark: no name, flags without discoverable, a remote bonded", auto(mark(null, 0x04, true, MARK), "X", true));
        ok("mark: a table name bonds", auto(mark("XGIMI RC", 0x00, true, MARK), "X", false));
        ok("mark: another XGIMI product's name: no", !auto(mark("XGIMI X50 Ultra", 0x04, true, MARK), "X", false));
        ok("mark: a stranger's name: no", !auto(mark("Logitech K380", 0x04, true, MARK), "X", false));
        ok("mark: own adapter name: no", !auto(mark("XGIMI RC", 0x04, true, MARK), "XGIMI RC", false));
        ok("mark: without the HID service: no", !auto(mark(null, 0x04, false, MARK), "X", false));
        ok("mark: not connectable: no", !RemoteMatch.automatic(new RemoteAdvert(null, false, 0x04, true, MARK, false, -50), "X", false, true));
        ok("music controller mark 39 38 02: no", !auto(mark(null, 0x05, true, MUSIC), "X", false)
                && !firstRun(mark(null, 0x04, true, MUSIC), false));
        ok("music controller with its name and mark: no", !auto(mark("XGIMI X_Remote", 0x05, true, MUSIC), "X", false));
        ok("a short mark (38 38 02) is not the stock one", !auto(mark(null, 0x05, true, new byte[] {0x38, 0x38, 0x02}), "X", false));
        ok("another 0x000D device: no", !auto(mark("TI SensorTag", 0x06, false, new byte[] {0x01, 0x02}), "X", false));
        ok("mark: candidate without a name", RemoteMatch.candidate(mark(null, -1, true, MARK), false));
        ok("mark: the manual window takes it too", RemoteMatch.manual(mark(null, 0x04, true, MARK), "X"));
    }

    /** Any XGIMI name with a word of a remote, and any remote or keyboard in pairing mode. */
    @Test void theWindowThatTheUserOpens() {
        ok("manual: XGIMI Remote", RemoteMatch.manual(adv("XGIMI Remote", true, 0x05, false), "X"));
        ok("manual: XGIMI something with HID", RemoteMatch.manual(adv("XGIMI Box", true, -1, true), "X"));
        ok("manual: a BLE keyboard in pairing mode", RemoteMatch.manual(adv("Logitech K380", true, 0x05, true), "X"));
        ok("manual: a keyboard not discoverable: no", !RemoteMatch.manual(adv("Logitech K380", true, 0x04, true), "X"));
        ok("manual: a keyboard without flags", RemoteMatch.manual(adv("Logitech K380", true, -1, true), "X"));
        ok("manual: a speaker without HID: no", !RemoteMatch.manual(adv("JBL Flip", true, 0x06, false), "X"));
        ok("manual: own name: no", !RemoteMatch.manual(adv("XGIMI Remote", true, 0x05, true), "XGIMI Remote"));
        ok("manual: not connectable: no", !RemoteMatch.manual(adv("XGIMI RC", false, 0x05, true), "X"));
        ok("manual: no name, no mark: no", !RemoteMatch.manual(adv(null, true, 0x05, true), "X"));
    }

    /** What can matter, plus one log line for every advert of XGIMI or of an input device. */
    @Test void whatIsLookedAt() {
        ok("auto pre-filter: a keyboard is posted for the log", RemoteMatch.worthPosting(adv("Logitech K380", true, 0x05, true), false));
        ok("auto pre-filter: but never a candidate", !RemoteMatch.candidate(adv("Logitech K380", true, 0x05, true), false));
        ok("manual: the keyboard is a candidate", RemoteMatch.candidate(adv("Logitech K380", true, 0x05, true), true));
        ok("auto pre-filter: a 0x000D advert without a name is posted", RemoteMatch.worthPosting(mark(null, -1, false, MUSIC), false));
        ok("auto pre-filter: a speaker without name or HID is not", !RemoteMatch.worthPosting(adv(null, true, 0x06, false), false));
        ok("auto pre-filter: a stranger's name without HID is not", !RemoteMatch.worthPosting(adv("JBL Flip", true, 0x06, false), false));
        ok("manual pre-filter: no name with the Limited flag is posted", RemoteMatch.worthPosting(adv(null, true, 0x05, false), true));
        ok("auto pre-filter: no name with the Limited flag is not", !RemoteMatch.worthPosting(adv(null, true, 0x05, false), false));
        // the log line names every field the rules read
        String line = mark("XGIMI RC", 4, true, MARK).toString();
        ok("advert log line " + line, line.equals("name=XGIMI RC rssi=-50 flags=4 hid=true connectable=true xgimi=383802000000"));
        ok("advert log line without data", adv(null, true, -1, false).toString().endsWith(" xgimi=-"));
    }

    @Test void aRemoteByItsInputDevice() {
        ok("vendor 000d", RemoteMatch.isRemoteVendor(0x000d));
        ok("vendor 1d5a", RemoteMatch.isRemoteVendor(0x1d5a));
        ok("vendor 26e3 (2.4 GHz receiver)", RemoteMatch.isRemoteVendor(0x26e3));
        ok("IR 3697 is not a remote vendor", !RemoteMatch.isRemoteVendor(0x3697));
        ok("Logitech 046d is not", !RemoteMatch.isRemoteVendor(0x046d));
        ok("X50 remote by HID", RemoteMatch.byHid(0x000d, 0x3840) != null && "xgimi_rc_3840".equals(RemoteMatch.byHid(0x000d, 0x3840).id));
        ok("Z9X remote by HID", "xgimi_rc_3841".equals(RemoteMatch.byHid(0x000d, 0x3841).id));
        ok("unknown HID", RemoteMatch.byHid(0x1234, 0x5678) == null);
    }

    @Test void theNamesWithTheModelInThem() {
        // the remotes in use on the X50 and HB families advertise Xgimi-RC-<model> (Xgimi-RC-X50 on
        // the X50, Xgimi-RC-Z9XHB on the HB, both HID 000d:3843): names of the 000d:3843 row
        for (String n : new String[] {"Xgimi-RC-X50", "Xgimi-RC-Z9XHB", "Xgimi-RC-S3R"}) {
            ok(n + " is a remote", RemoteMatch.isRemoteName(n));
            ok(n + " is the 000d:3843 row", "xgimi_rc_s3r".equals(RemoteMatch.byName(n).id));
            ok(n + ": the stock pairing mark bonds it", auto(mark(n, 0x04, true, MARK), "X", true));
        }
        ok("the 000d:3843 row by HID", "xgimi_rc_s3r".equals(RemoteMatch.byHid(0x000d, 0x3843).id));
        // a remote name no row has yet: '-' and '_' read as spaces, so Xgimi-RC-<model> is an XGIMI RC
        for (String n : new String[] {"Xgimi-RC-TN", "XGIMI_RC_RS30", "xgimi-rc", "Xgimi-RC-Z9X"}) {
            ok(n + ": an XGIMI RC with separators", RemoteMatch.isRemoteName(n));
            ok(n + ": in pairing mode it bonds", auto(adv(n, true, 0x05, true), "X", false));
        }
        ok("Xgimi-RC-TN is the XGIMI RC row", "xgimi_rc_3838".equals(RemoteMatch.byName("Xgimi-RC-TN").id));
        ok("XGIMI RC stays the first XGIMI RC row", "xgimi_rc_3838".equals(RemoteMatch.byName("XGIMI RC").id));
        for (String n : new String[] {"XGIMI-X50-Ultra", "XGIMI_X_Remote", "Xgimi-Sound-2", "XGIMI-RA-C", "RC-X50"}) {
            ok("not a remote with separators: " + n, !RemoteMatch.isRemoteName(n));
        }
    }

    @Test void theNamesOfEveryStock() {
        // the remote names of the stock Bluetooth service of each family (com.xgimi.bluetoothservice, array
        // bluetooth_remote_control, aapt dump of the stock BluetoothService.apk; vendors/xgimi/remotes/README.md)
        String[][] stock = {
            {"Z9X G0082", "BLuetooth 4.0 RC", "Aladdin RC", "XGIMI RC", "Dangbei"},
            {"HB G0130 / G0148", "BLuetooth 4.0 RC", "Aladdin RC", "XGIMI RC", "Dangbei"},
            {"X50 G0111, TITAN H0062 / H0063, RS30 G0155 / G0170", "BLuetooth 4.0 RC", "Aladdin RC", "XGIMI RC", "Dangbei"},
            {"RS 20 1.6.55", "BLuetooth 4.0 RC", "Aladdin RC", "XGIMI RC", "Dangbei"},
            {"Play 6 G0058", "BLuetooth 4.0 RC", "Aladdin RC", "XGIMI RC"},
        };
        for (String[] f : stock) {
            for (int k = 1; k < f.length; k++) ok(f[0] + " stock remote name " + f[k], RemoteMatch.isRemoteName(f[k]));
        }
    }

    /** RemoteControlRepo of JMGO's stock: the exact name in the advertisement is the sign, whatever else it says. */
    @Test void theNameThatSaysThatTheKeysAreHeld() {
        ok("not on another projector", !RemoteMatch.held(null, "JMGO Controller"));
        RemoteMatch.also("RemoteControl", "JMGO Controller", "");
        try {
            ok("its name", RemoteMatch.held(null, "JMGO Controller") && RemoteMatch.held(new byte[] {2, 1, 4}, "RemoteControl"));
            ok("a longer name, another case, none", !RemoteMatch.held(null, "JMGO Controller 2") && !RemoteMatch.held(null, "remotecontrol")
                    && !RemoteMatch.held(null, "") && !RemoteMatch.held(null, null));
            RemoteAdvert a = new RemoteAdvert("JMGO Controller", true, 0x04, false, null, true, -50);
            ok("no flag, no service, another one bonded", auto(a, "JMGO N5S Ultra", true));
            ok("the window that the user opens", RemoteMatch.manual(a, "JMGO N5S Ultra"));
        } finally {
            RemoteMatch.also();
        }
    }

    /** The first setup and the reminder know a remote that is in no table by the name of its input device. */
    @Test void theInputDeviceOfTheConnectedRemote() {
        ok("the same name", RemoteMatch.isInputOf("JMGO Controller", "JMGO Controller"));
        ok("a word behind it", RemoteMatch.isInputOf("JMGO Controller Consumer Control", "JMGO Controller"));
        ok("another device", !RemoteMatch.isInputOf("Logitech K380", "JMGO Controller"));
        ok("no name", !RemoteMatch.isInputOf(null, "JMGO Controller") && !RemoteMatch.isInputOf("Logitech K380", "") && !RemoteMatch.isInputOf("Logitech K380", null));
    }

    /** The remotes of another maker are remotes on its projectors only. */
    @Test void aNameThatTheProjectorGives() {
        ok("not a name of the table", !RemoteMatch.isRemoteName("RemoteControl"));
        RemoteMatch.also("RemoteControl", "JMGO Controller", "");
        try {
            ok("in pairing mode it is paired", auto(adv("RemoteControl", true, 0x05, true), "JMGO N5S", false));
            ok("asleep it is not", !auto(adv("JMGO Controller", true, 0x04, true), "JMGO N5S", true));
            ok("no other name", !RemoteMatch.isRemoteName("Keyboard") && !RemoteMatch.isRemoteName(""));
        } finally {
            RemoteMatch.also();
        }
        ok("and not without it", !RemoteMatch.isRemoteName("RemoteControl"));
    }

    /** Only these devices move a motor. */
    @Test void theKeysOfTheProjector() {
        for (int vendor : new int[] {0x000d, 0x1d5a, 0x26e3, 0x3697}) ok("a remote, the receiver, the keypad " + vendor, RemoteMatch.isProjectorKeys(vendor));
        for (int vendor : new int[] {0x046d, 0x0046, -1, 0}) ok("a keyboard, an unknown device " + vendor, !RemoteMatch.isProjectorKeys(vendor));
    }

    /** A bond is the remote by the ids of its input device too. */
    @Test void aBondByItsInputDevice() {
        ok("HID 000d:3843 (X50 / HB remote) is a remote", RemoteMatch.isRemoteHid(0x000d, 0x3843));
        ok("HID 000d:3840 (X50 Ultra remote) is a remote", RemoteMatch.isRemoteHid(0x000d, 0x3840));
        ok("HID 1d5a:c081 (AI remote) is a remote", RemoteMatch.isRemoteHid(0x1d5a, 0xc081));
        ok("HID 000d:3839 (music controller) is not", !RemoteMatch.isRemoteHid(0x000d, 0x3839));
        ok("HID 26e3:af02 (2.4 GHz receiver, no bond) is not", !RemoteMatch.isRemoteHid(0x26e3, 0xaf02));
        ok("HID 3697:0001 (IR receiver) is not", !RemoteMatch.isRemoteHid(0x3697, 0x0001));
        ok("HID 0046:3838 (MTK reference remote) is not", !RemoteMatch.isRemoteHid(0x0046, 0x3838));
        ok("HID ids unknown (-1) are not", !RemoteMatch.isRemoteHid(-1, -1));
        ok("HID 046d:b342 (a keyboard) is not", !RemoteMatch.isRemoteHid(0x046d, 0xb342));
    }
}
