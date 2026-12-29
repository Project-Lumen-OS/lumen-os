// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Which advertiser is a remote and may be bonded now (plain Java). The names come from the remote
 * table (RemoteCatalog): a remote matches when its advertised name CONTAINS one of the names of a BLE_REMOTE row,
 * ignoring case and reading '-' and '_' as spaces (the stock RcPair rule of every XGIMI model is String.contains of
 * "XGIMI RC" / "BLuetooth 4.0 RC", case-sensitive; Lumen OS 1.0 matched the prefix "XGIMI RC" ignoring case; both stay
 * accepted; some remotes advertise "Xgimi-RC-X50", "Xgimi-RC-Z9XHB"). A bonded device is
 * also the remote when its input device has the HID ids of a BLE_REMOTE row (isRemoteHid, RemotePairing).
 *
 * Unattended windows (first-run setup, no remote bonded, the remote-lost prompt, a bonded remote's reconnect window):
 * connectable, not this projector's own adapter name, and one of
 *  - the stock RcPair pairing advertisement (BluRemConService RC_PAIR_ADV_HEX): the HID service 0x1812 and the
 *    manufacturer data of company 0x000D starting 38 38 02 00 00, whatever the flags, with a table name or no name;
 *  - a table remote in pairing mode: the LE Limited (0x01) or General (0x02) Discoverable flag, or the HID service
 *    while no remote is bonded and either no flags AD or the first-run setup (stock checks no flags).
 * Another XGIMI product ("XGIMI X50 Ultra", "XGIMI Sound 2"), the music controller, a sleeping remote after the setup
 * or a stranger is never bonded.
 *
 * The user-started window (Pair remote): also a name with XGIMI plus RC / REMOTE / the HID service / the Limited
 * flag (Lumen OS 1.0), and any other Bluetooth LE remote or keyboard that advertises the HID service in pairing mode.
 */
public final class RemoteMatch {
    public static final int FLAG_LE_LIMITED = 0x01, FLAG_LE_GENERAL = 0x02;
    public static final String HID_UUID = "00001812-0000-1000-8000-00805f9b34fb";
    /** Bluetooth company id in the XGIMI remotes' manufacturer data (stock RcPair advert 09 FF 0D 00 ...). */
    public static final int ADV_COMPANY = 0x000D;
    /** The remote pairing mark after the company id (stock RC_PAIR_ADV_HEX ...0D00 3838 0200 00); X_Remote sends 39 38. */
    static final byte[] REMOTE_PAIRING_MARK = {0x38, 0x38, 0x02, 0x00, 0x00};

    /**
     * What the remote of Dangbei advertises to be paired, a part of its raw bytes (stock DB_RC_PAIR_ADV_HEX): the HID service, the appearance
     * of a remote control and its name. It has no mark of XGIMI, and the stock looks at no flags.
     */
    private static final byte[] DANGBEI_PAIRING = HexFormat.of().parseHex("0303121803198001080944616e67626569");

    /** Names that the projector itself gives (RemoteHost#remoteNames), as its maker writes them and as {@link #fold} has them. */
    private static volatile List<String> sOwn = Collections.emptyList(), sAlso = Collections.emptyList();

    private RemoteMatch() {}

    /** Once, before anything is looked for: a remote with one of these names is a remote of the table too. */
    static void also(String... names) {
        List<String> own = new ArrayList<>(), folded = new ArrayList<>();
        for (String n : names) {
            if (n.trim().isEmpty()) continue;
            own.add(n.trim());
            folded.add(fold(n.trim()));
        }
        sOwn = own;
        sAlso = folded;
    }

    /**
     * The table row of a BLE remote whose name the advertised name contains, ignoring case and reading '-' and '_' as
     * spaces (some remotes advertise "Xgimi-RC-&lt;model&gt;"); the longest such name wins,
     * else null.
     */
    public static RemoteCatalog.Row byName(String name) {
        if (name == null || name.isEmpty()) return null;
        String up = fold(name);
        RemoteCatalog.Row best = null;
        int bestLen = 0;
        for (RemoteCatalog.Row r : RemoteCatalog.ROWS) {
            if (r.kind != RemoteKind.BLE_REMOTE) continue;
            for (String n : r.names) {
                String f = fold(n);
                if (f.length() > bestLen && up.contains(f)) {
                    best = r;
                    bestLen = f.length();
                }
            }
        }
        return best;
    }

    /** A name as byName compares it: upper case, '-' and '_' read as spaces. */
    static String fold(String s) {
        return s.toUpperCase(Locale.ROOT).replace('-', ' ').replace('_', ' ');
    }

    /** A remote of the table or of this projector by its Bluetooth name. */
    public static boolean isRemoteName(String name) {
        if (byName(name) != null) return true;
        if (name != null) for (String own : sAlso) if (fold(name).contains(own)) return true;
        return false;
    }

    /** The input device {@code input} belongs to the Bluetooth device {@code remote}: Android gives it that name, some with a word behind it. */
    public static boolean isInputOf(String input, String remote) {
        return input != null && remote != null && !remote.isEmpty() && input.startsWith(remote);
    }

    /** The table row of a HID vendor / product, else null. */
    public static RemoteCatalog.Row byHid(int vendor, int product) {
        for (RemoteCatalog.Row r : RemoteCatalog.ROWS) if (r.vendor == vendor && r.product == product) return r;
        return null;
    }

    /** An input device with these HID ids is a BLE remote of the table (never the music controller, IR or keypad). */
    public static boolean isRemoteHid(int vendor, int product) {
        RemoteCatalog.Row r = vendor > 0 ? byHid(vendor, product) : null;
        return r != null && r.kind == RemoteKind.BLE_REMOTE;
    }

    /** HID vendor of an XGIMI remote (BLE remote or 2.4 GHz receiver rows; never the IR receiver or the keypad). */
    public static boolean isRemoteVendor(int vendor) {
        for (RemoteCatalog.Row r : RemoteCatalog.ROWS) {
            if ((r.kind == RemoteKind.BLE_REMOTE || r.kind == RemoteKind.USB_DONGLE) && r.vendor == vendor && vendor >= 0) {
                return true;
            }
        }
        return false;
    }

    /** The maker of a device of the table for which every image has a key layout: a remote, the infrared receiver, the keypad. No keyboard. */
    public static boolean isProjectorKeys(int vendor) {
        for (RemoteCatalog.Row r : RemoteCatalog.ROWS) if (r.layout && r.vendor == vendor) return true;
        return false;
    }

    /**
     * A remote of another maker says that its keys are held: the raw {@code bytes} are those of a Dangbei remote, or it is {@link #named}.
     */
    static boolean held(byte[] bytes, String name) { return dangbeiPairing(bytes) || named(name); }

    /**
     * The {@code name} that the advertisement itself has is exactly one that the maker of this projector gives. JMGO's stock takes that for a remote whose
     * keys are held, whatever its flags are, and takes the old bond away unless its HID link is up or coming up (hippo RemoteControlRepo,
     * RemoteControlService.onScanResult). It also looks for a service of its own and drops an advertisement from too far away, which Lumen does not.
     * Whether a remote that only wakes has its name in it too nobody has seen, so {@link RepairCandidate} waits longer for its link. A name that Android
     * remembers is no such sign.
     */
    static boolean named(String name) { return name != null && sOwn.contains(name); }

    /** The raw advertisement {@code bytes} is that of a Dangbei remote in pairing mode. */
    static boolean dangbeiPairing(byte[] bytes) {
        if (bytes == null) return false;
        for (int i = 0; i + DANGBEI_PAIRING.length <= bytes.length; i++) {
            if (Arrays.equals(bytes, i, i + DANGBEI_PAIRING.length, DANGBEI_PAIRING, 0, DANGBEI_PAIRING.length)) return true;
        }
        return false;
    }

    static boolean hasXgimi(String name) {
        return name != null && name.toUpperCase(Locale.ROOT).contains("XGIMI");
    }

    static boolean ownName(RemoteAdvert a, String ownName) {
        return a.name != null && ownName != null && a.name.equalsIgnoreCase(ownName);
    }

    static boolean pairingMode(RemoteAdvert a, boolean anyRemoteBonded, boolean firstRun) {
        if (a.hid && !anyRemoteBonded && (a.flags < 0 || firstRun)) return true;
        return a.discoverable();
    }

    /**
     * Binder thread pre-filter, before anything is posted: can this advertisement matter, or is it worth one log
     * line (every advert with the XGIMI company data or the HID service is judged and logged once per address)?
     */
    public static boolean worthPosting(RemoteAdvert a, boolean manual) {
        if (a.xgimiData != null || a.hid) return true;
        if (a.name != null) return hasXgimi(a.name) || isRemoteName(a.name);
        return manual && a.limited();
    }

    /** First look of the pairing thread: worth judging (the stock mark, an XGIMI name, a table remote, any HID when manual). */
    public static boolean candidate(RemoteAdvert a, boolean manual) {
        if (a.stockPairingMark()) return true;
        if (a.name == null) return false;
        return hasXgimi(a.name) || isRemoteName(a.name) || (manual && a.hid);
    }

    /** May this advertisement be bonded in an unattended window? firstRun = the first-run setup is not complete. */
    public static boolean automatic(RemoteAdvert a, String ownName, boolean anyRemoteBonded, boolean firstRun) {
        if (!a.connectable || ownName(a, ownName)) return false;
        if (a.stockPairingMark()) return a.name == null || isRemoteName(a.name);
        if (!isRemoteName(a.name)) return false;
        return pairingMode(a, anyRemoteBonded, firstRun);
    }

    /** May this advertisement be bonded in the user-started window? */
    public static boolean manual(RemoteAdvert a, String ownName) {
        if (!a.connectable || ownName(a, ownName)) return false;
        if (automatic(a, ownName, false, false)) return true;
        if (a.name == null) return false;
        String up = a.name.toUpperCase(Locale.ROOT);
        if (up.contains("XGIMI") && (up.contains("RC") || up.contains("REMOTE") || a.hid || a.limited())) return true;
        return a.hid && pairingMode(a, false, false);
    }
}
