// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.ui.Notify;
import org.lumen.remote.PairingWindow.Mode;
import org.lumen.remote.art.PairKeys;
import org.lumen.system.FirstSetup;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * lumen-remote (README.md): the ONE remote pairing of every Lumen projector. It scans, bonds a remote in pairing mode, pairs one again that
 * was reset, and has the links and the battery of the bonded ones. What it did in each scenario is recorded in test/pairing/trace.txt.
 *
 * When it looks for a remote is the rule of {@link PairingWindow}, which advertiser is one of {@link RemoteMatch} over the remote table,
 * whether a bonded one was reset of {@link RepairCandidate}. {@link RemoteScan} has the radio, {@link BondedRemotes} knows the remotes that
 * are bonded, {@link HidLink} connects them, {@link RemoteFirmware} asks what kind the one in use is, {@link RemoteReminder} asks for one that
 * is lost. The app gives a {@link RemoteHost}. What stays here is one machine: the window, the bond in it and what Bluetooth tells of both.
 *
 * The XGIMI BLE remote advertises LE *limited* discoverable while in pairing mode (Back + Home held), so the stock Android TV
 * scanners (classic discovery) never list it. Proven on the device: unfiltered LE scan, connectable, createBond(TRANSPORT_LE),
 * confirm the pairing request. The app is persistent, so it also works during the first-run setup.
 *
 * <b>Unattended</b> (NEW, RECOVER) a candidate must be a connectable advertiser, not our own adapter name, a remote of the table AND in
 * pairing mode, so another XGIMI projector or a sleeping device is never bonded. After the setup RECOVER never bonds anything new: only an
 * address that is bonded or that we bonded earlier; a new / second remote is left to NEW and MANUAL. During the setup it does, because the
 * user is on the step of the remote. No other bond is ever removed.
 *
 * <b>Pairing request</b>: for the device we are bonding, variant CONSENT (3) or
 * PASSKEY_CONFIRMATION (2) -> setPairingConfirmation(true) (needs BLUETOOTH_CONNECT +
 * BLUETOOTH_PRIVILEGED, VERIFIED AdapterService.java:3666-3680; BLUETOOTH_PRIVILEGED is
 * signature|privileged, granted by the platform key). The broadcast is ordered
 * (BondStateMachine.java:494 sendOrderedBroadcast, permission BLUETOOTH_CONNECT), so after a
 * successful confirm it is aborted and no TvSettings dialog shows over the setup.
 *
 * Threading: everything runs on "lumen-remote" (receivers are registered with that handler, scan
 * callbacks are pre-filtered on the binder thread and hop onto it). Nothing here touches the
 * gmpf HAL.
 */
public final class RemotePairing {
    static final String TAG = "LumenRemote";

    private static final long FIRST_CHECK_MS = 3_000;
    private static final long BOOT_MAX_UPTIME_MS = 10 * 60_000;   // process start counts as boot
    private static final long BOND_TIMEOUT_MS = 45_000;
    private static final long PERM_RETRY_MS = 5 * 60_000;

    private static final String ACTION_BATTERY = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    private static final String EXTRA_BATTERY = "android.bluetooth.device.extra.BATTERY_LEVEL";

    private static Context sApp;
    private static SafeHandler sH;
    private static RemoteHost sHost;
    private static Bluetooth sBluetooth;
    private static BondedRemotes sRemotes;
    private static HidLink sHidLink;
    private static RemoteScan sScan;
    private static RemoteFirmware sFirmware;
    private static RemoteReminder sReminder;

    // ---- state, lumen-remote thread only (except the volatile ones, read by the scan and by state())
    private static PairingWindow sWindow;
    private static BondPause sPause;
    private static SilentLinks sSilent;
    /** The remote whose link came up last. */
    private static BluetoothDevice sLinked;
    /** The current window; MANUAL also widens what the scan lets through. */
    private static volatile Mode sMode = Mode.IDLE;
    private static volatile Bond sBond;
    /** A bonded remote that may have been reset, null = none. */
    private static RepairCandidate sCandidate;
    private static Boolean sLastAudio;
    private static String sLastIdle;
    private static final Set<String> sRecoverSkipped = new HashSet<>();

    /** What is under way: a remote with its advertised name is bonded, or ({@code repair}) the old bond of one goes first. Null = nothing. */
    private record Bond(String addr, String name, boolean repair) { }

    private static final Runnable EVALUATE = RemotePairing::evaluate;
    private static final Runnable BOND_TIMEOUT = RemotePairing::bondTimeout;
    private static final Runnable REPAIR_CHECK = RemotePairing::repairCheck;
    private static final Runnable LINK_CHECK = RemotePairing::linkCheck;

    private RemotePairing() {}

    // =================================================================== entry points

    /** App.onCreate, main thread, once per process; host = the app's RemoteHost. */
    public static void install(Context ctx, RemoteHost host) {
        if (sApp != null) return;
        Context app = ctx.getApplicationContext();
        sHost = host;
        RemoteMatch.also(host.remoteNames());
        sH = SafeHandler.newThread("lumen-remote");
        sWindow = new PairingWindow();
        sPause = new BondPause();
        sSilent = new SilentLinks();
        sBluetooth = new Bluetooth(app);
        sRemotes = new BondedRemotes(app);
        sHidLink = new HidLink(app, sH, sBluetooth, sRemotes);
        sScan = new RemoteScan(sH, sBluetooth, () -> sMode == Mode.MANUAL, RemotePairing::handle, RemotePairing::evaluateIn);
        sFirmware = new RemoteFirmware(app, sH);
        sReminder = new RemoteReminder(app, sH, host, sBluetooth, sRemotes);
        sApp = app;
        sH.post(() -> {
            sBluetooth.takePermissions();
            registerReceivers();
            sHidLink.bind();
            newBudget("process start");
            // The app is persistent: a process start soon after boot is the boot. A later restart
            // (crash) does not open the boot window again, and does not start the remote-lost 60 s
            // rule either: a restart mid-film with the remote asleep is not a wake.
            if (SystemClock.elapsedRealtime() >= BOOT_MAX_UPTIME_MS) return;
            openBootWindow("boot");
            if (interactive(sApp)) sReminder.booted();
        });
        sH.postDelayed(EVALUATE, FIRST_CHECK_MS);
    }

    /**
     * User-requested pairing (Projector settings item): 120 s fast scan, shows the card with the keys to hold. Any thread.
     */
    public static void startPairing(Context ctx) {
        if (sApp == null) return;
        sH.post(() -> {
            sBluetooth.takePermissions();
            if (sBluetooth.on() == null) {
                notify(R.string.lumen_remote_bt_off, 0);
                return;
            }
            Log.i(TAG, "pairing window opened by the user (" + PairingWindow.MANUAL_MS / 1000 + " s)");
            sWindow.openManual(SystemClock.elapsedRealtime());
            sPause.clear();
            newBudget("Pair remote");
            notify(pairHint(), R.string.lumen_remote_pair_window);
            evaluate();   // keeps a running LOW_LATENCY scan, no restart (scan start throttling)
        });
    }

    /**
     * Current remote state (bonded count, connected = linked AND its HID input device up, name, scanning, window
     * mode, battery) for the SetupBridge remote_state and the menus. Any thread; before install: an idle snapshot.
     */
    public static RemoteState state(Context ctx) {
        RemoteState st = new RemoteState();
        if (sApp == null) return st;
        st.missingPermission = !sBluetooth.permitted();
        st.scanning = sScan.on();
        st.mode = sMode.toString();
        Bond b = sBond;
        st.pairing = b != null;
        if (b != null && !b.repair) st.found = b.name == null ? "" : b.name;
        try {
            BluetoothAdapter a = sBluetooth.on();
            if (a != null) sRemotes.tell(st, a, b != null && b.repair ? b.addr : null);
        } catch (Throwable t) {
            Log.w(TAG, "state: " + t);
        }
        return st;
    }

    /** Main thread: nothing is on the screen that a window or a notice of this module must not cover ({@link RemoteHost#promptGate}). */
    static boolean mayShow(Context app) {
        RemoteHost h = sHost;
        return h == null || (h.promptGate(app) != RemoteHost.LATER && !h.inStandby());
    }

    /** The keys of this remote reach Android ({@link RemoteReminder} has looked). */
    static void used(BluetoothDevice d) { sFirmware.used(d); }

    /** A bond or a re-pair is under way. */
    static boolean busy() { return sBond != null; }

    // =================================================================== policy

    private static void openBootWindow(String why) {
        sWindow.openBoot(SystemClock.elapsedRealtime());
        Log.i(TAG, "recover window (" + why + "): " + PairingWindow.BOOT_WINDOW_MS / 1000 + " s from +" + PairingWindow.BOOT_GRACE_MS / 1000
                + " s if the bonded remote does not connect");
    }

    private static void newBudget(String why) {
        sWindow.newBudget(SystemClock.elapsedRealtime());
        sRecoverSkipped.clear();
        Log.i(TAG, "new-remote scan budget restarted (" + why + ")");
    }

    private static void evaluateIn(long ms) {
        sH.removeCallbacks(EVALUATE);
        sH.postDelayed(EVALUATE, ms);
    }

    /** The user is asked to hold the keys: an address that failed before counts again. */
    static void reminded() {
        sPause.clear();
        evaluateNow();
    }

    static void evaluateNow() {
        sH.removeCallbacks(EVALUATE);
        sH.post(EVALUATE);
    }

    private static void evaluate() {
        sH.removeCallbacks(EVALUATE);
        long now = SystemClock.elapsedRealtime();
        if (sWindow.manualOver(now) && !busy()) {
            // the user-requested window ended without a bond
            sWindow.closeManual();
            Log.i(TAG, "pairing window closed without a new remote");
            notify(R.string.lumen_remote_pair_not_found, pairHint());
        }
        if (!sBluetooth.permitted()) {
            sBluetooth.takePermissions();
            if (!sBluetooth.permitted()) {
                Log.w(TAG, "Bluetooth permissions missing, retry later");
                setIdle("no permissions");
                sH.postDelayed(EVALUATE, PERM_RETRY_MS);
                return;
            }
        }
        BluetoothAdapter a = sBluetooth.on();
        if (a == null) {
            setIdle("Bluetooth off: waiting for STATE_ON");
            return;
        }
        if (busy()) return;                                  // bond receiver / timeout re-evaluates
        if (!interactive(sApp)) {
            setIdle("screen off: waiting for SCREEN_ON");
            return;
        }
        boolean reminder = sReminder.open();
        PairingWindow.Now w;
        if (sWindow.manual(now)) {
            w = sWindow.manualNow(now);
        } else {
            List<BluetoothDevice> bonded = sRemotes.bonded(a);
            boolean setupDone = FirstSetup.done(sApp);
            if (BondedRemotes.anyLinked(bonded)) {
                sWindow.closeBoot();
                sReminder.linkedSoon(0);                     // usable (HID up)? then the reminder calms down
                setIdle("idle: an XGIMI remote is connected");
                return;
            }
            w = sWindow.automatic(now, reminder, setupDone, !bonded.isEmpty());
            if (w.idle() != null) {
                setIdle(w.idle());
                if (w.next() > 0) sH.postDelayed(EVALUATE, w.next());
                return;
            }
        }
        // a bonded remote that does not come back by itself is asked to connect again and again (X50 rule)
        if (w.mode() == Mode.RECOVER && sHidLink.sinceAsked(now) >= PairingWindow.CONNECT_RETRY_MS) sHidLink.connectAll("recover window");
        if (sMode != w.mode()) Log.i(TAG, "pairing window " + sMode + " -> " + w.mode());
        sMode = w.mode();
        sLastIdle = null;

        long next = w.next();
        int want = PairingWindow.LOW_LATENCY;
        if (w.mode() != Mode.MANUAL && !reminder && FirstSetup.done(sApp)) {
            want = sWindow.calmScan(w.mode(), now, audio(a));
            long fast = w.mode() == Mode.NEW ? sWindow.fastLeft(now) : 0;
            if (fast > 0) next = Math.min(next, fast);
        }
        if (sScan.outdated(want, now)) stopScan();
        long wait = sScan.start(a, want, now);
        if (wait > 0) {
            sH.postDelayed(EVALUATE, wait);
            return;
        }
        sH.postDelayed(EVALUATE, Math.max(1_000, next));
    }

    /** Bluetooth audio shares the radio. */
    private static boolean audio(BluetoothAdapter a) {
        boolean audio = Bluetooth.audioConnected(a);
        if (sLastAudio == null || sLastAudio != audio) {
            Log.i(TAG, audio ? "Bluetooth audio connected: automatic scan capped at LOW_POWER" : "no Bluetooth audio connected");
            sLastAudio = audio;
        }
        return audio;
    }

    private static void setIdle(String why) {
        stopScan();
        sMode = Mode.IDLE;
        if (!why.equals(sLastIdle)) Log.i(TAG, why);
        sLastIdle = why;
    }

    /** A re-pair candidate can only be confirmed by the scan that saw it. */
    private static void stopScan() {
        dropCandidate(null);
        sScan.stop();
    }

    // =================================================================== an advertisement

    private static void handle(ScanResult r) {
        if (!sScan.on() || sMode == Mode.IDLE || busy()) return;
        BluetoothDevice d = r.getDevice();
        if (d == null) return;
        long now = SystemClock.elapsedRealtime();
        String addr = d.getAddress();
        ScanRecord rec = r.getScanRecord();
        String name = rec != null ? rec.getDeviceName() : null;
        if (name == null) name = BondedRemotes.name(d);
        RemoteAdvert a = RemoteScan.advert(r, name);
        boolean candidate = RemoteMatch.candidate(a, sMode == Mode.MANUAL), manual = manual(now);
        if (sScan.first(addr)) {
            // once per address and scan: what the first live boot of a new remote needs to tell which rule refused it
            Log.i(TAG, "advert " + addr + " " + a + " bond=" + d.getBondState() + " -> " + (!candidate ? "not a remote"
                    : inPairingMode(a, manual) ? "a remote in pairing mode" : "a remote, not in pairing mode"));
        }
        if (!candidate || !r.isConnectable()) return;
        if (name != null && name.equalsIgnoreCase(sBluetooth.ownName())) return;
        boolean marked = a.stockPairingMark(), pairing = a.limited() || marked;
        if (!pairing && isCandidate(addr)) {
            dropCandidate("advertises without the Limited flag or the pairing mark (reconnecting, not pairing)");
            return;
        }
        if (!inPairingMode(a, manual) || sPause.pauses(addr, now)) return;
        switch (d.getBondState()) {
            case BluetoothDevice.BOND_BONDING -> { }
            // Maybe our own bonded remote, reset into pairing mode (lost our keys). Automatic mode already requires a table
            // remote in pairing mode above; the address must be an XGIMI remote.
            case BluetoothDevice.BOND_BONDED -> bondedInPairingMode(addr, now, marked, rec != null && RemoteMatch.named(rec.getDeviceName()),
                    pairing && (marked || !BondedRemotes.linked(d)) && (manual || sRemotes.isRemote(d)));
            default -> {
                if (manual || mayBondAlone(addr, name)) bond(d, name);
            }
        }
    }

    private static boolean manual(long now) { return sMode == Mode.MANUAL && sWindow.manual(now); }

    /** A bonded remote advertises pairing mode: it is paired again, but only after REPAIR_CHECK confirms it. {@code reset}: it may have been reset. */
    private static void bondedInPairingMode(String addr, long now, boolean marked, boolean named, boolean reset) {
        if (!reset) {
            if (isCandidate(addr)) dropCandidate("connected / not a re-pair candidate");
        } else if (isCandidate(addr)) {
            sCandidate.seen(now);
        } else if (sCandidate == null) {                 // one candidate at a time
            sCandidate = new RepairCandidate(addr, now, sScan.fast(), named);
            Log.i(TAG, "bonded " + addr + " advertises pairing mode while not connected (" + sMode
                    + "): re-pair if it still does in " + sCandidate.confirmMs / 1000 + " s");
            sH.removeCallbacks(REPAIR_CHECK);
            sH.postDelayed(REPAIR_CHECK, sCandidate.confirmMs);
        }
        if (marked && isCandidate(addr)) sCandidate.marked();
    }

    /** Without the user: a recover window after the setup bonds only a remote that was bonded before. */
    private static boolean mayBondAlone(String addr, String name) {
        if (sMode != Mode.RECOVER || !FirstSetup.done(sApp) || sRemotes.known(addr)) return true;
        if (sRecoverSkipped.add(addr)) {
            Log.i(TAG, "recover window: " + addr + " (" + name + ") is in pairing mode but is not a bonded"
                    + " remote: not paired automatically ('Pair remote' pairs it)");
        }
        return false;
    }

    /**
     * Automatic (unattended) windows: only a remote of the table or the stock pairing advert (RemoteMatch.automatic).
     * The broader match (an XGIMI name with RC / REMOTE / HID / limited, any HID remote or keyboard in pairing mode)
     * is kept for the user-started startPairing() window only.
     */
    private static boolean inPairingMode(RemoteAdvert a, boolean manual) {
        if (manual) return RemoteMatch.manual(a, sBluetooth.ownName());
        BluetoothAdapter b = sBluetooth.adapter();
        return RemoteMatch.automatic(a, sBluetooth.ownName(), b != null && !sRemotes.bonded(b).isEmpty(), !FirstSetup.done(sApp));
    }

    private static boolean isCandidate(String addr) { return sCandidate != null && sCandidate.addr.equals(addr); }

    private static void dropCandidate(String why) {
        if (sCandidate == null) return;
        if (why != null) Log.i(TAG, "re-pair candidate " + sCandidate.addr + ": " + why + "; bond kept");
        sCandidate = null;
        sH.removeCallbacks(REPAIR_CHECK);
    }

    /** RepairCandidate.confirmMs after the first advert in pairing mode of a bonded, not connected remote. */
    private static void repairCheck() {
        RepairCandidate c = sCandidate;
        if (c == null) return;
        sCandidate = null;
        String addr = c.addr;
        long now = SystemClock.elapsedRealtime();
        BluetoothAdapter a = sBluetooth.adapter();
        BluetoothDevice d = null;
        try { d = a == null ? null : a.getRemoteDevice(addr); } catch (Throwable ignored) {
            // no device: the candidate is dropped below
        }
        String keep = !sScan.on() || sMode == Mode.IDLE || busy() || d == null ? "window closed"
                : c.waking(now, manual(now));
        if (keep == null && d.getBondState() != BluetoothDevice.BOND_BONDED) keep = "no longer bonded";
        if (keep == null && !c.certain() && BondedRemotes.linked(d)) keep = "connected now";
        if (keep == null && c.named && BondedRemotes.linked(d)) {
            // a remote in use falls silent now, one that has the keys of another system loses this link and goes on
            Log.i(TAG, "re-pair candidate " + addr + ": connected now, looked at again in " + c.settleMs() + " ms");
            sCandidate = c;
            sH.postDelayed(REPAIR_CHECK, c.settleMs());
            return;
        }
        if (keep != null) {
            Log.i(TAG, "re-pair candidate " + addr + ": " + keep + "; bond kept");
            evaluateIn(1_000);
            return;
        }
        Log.i(TAG, "bonded " + addr + " kept advertising pairing mode for " + c.seenForMs() / 1000
                + " s while not connected: removeBond, then pair again (" + sMode + ")");
        sRemotes.remember(addr);   // the re-pair may finish as a new bond in a RECOVER window
        stopScan();
        sBond = new Bond(addr, null, true);
        boolean ok = false;
        try { ok = d.removeBond(); } catch (Throwable t) { Log.w(TAG, "removeBond: " + t); }
        if (!ok) {
            failed(addr);
            return;
        }
        sH.removeCallbacks(BOND_TIMEOUT);
        sH.postDelayed(BOND_TIMEOUT, BOND_TIMEOUT_MS);
    }

    /** SilentLinks.LOOK_MS after the link of a bonded remote came up: one with the keys of another system loses its bond, and the scan sees it then. */
    private static void linkCheck() {
        BluetoothDevice d = sLinked;
        if (d == null || busy() || d.getBondState() != BluetoothDevice.BOND_BONDED || !BondedRemotes.linked(d)) return;
        String addr = d.getAddress();
        boolean encrypted = BondedRemotes.encrypted(d);
        if (!encrypted) Log.i(TAG, "the link of " + addr + " is up for " + SilentLinks.LOOK_MS / 1000 + " s and not encrypted");
        if (!sSilent.dead(addr, encrypted)) return;
        sSilent.forget();
        sRemotes.remember(addr);   // it may come back in a RECOVER window
        boolean ok = false;
        try { ok = d.removeBond(); } catch (Throwable t) { Log.w(TAG, "removeBond: " + t); }
        Log.i(TAG, "bonded " + addr + " does not answer our keys, it was paired with another system: removeBond -> " + ok);
        if (ok && !sReminder.open()) notify(pairHint(), 0);
    }

    // =================================================================== a bond

    private static void bond(BluetoothDevice d, String name) {
        stopScan();
        String addr = d.getAddress();
        sBond = new Bond(addr, name, false);
        boolean ok = false;
        try {
            ok = d.createBond(BluetoothDevice.TRANSPORT_LE);
        } catch (Throwable t) {
            Log.w(TAG, "createBond: " + t);
        }
        Log.i(TAG, "createBond(LE) " + addr + " (" + name + ") -> " + ok);
        if (!ok) {
            failed(addr);
            return;
        }
        // the remote-lost prompt shows the same state itself ("Found <name>")
        if (!sReminder.open()) notify(R.string.lumen_remote_pairing, 0);
        stateChanged();
        sH.removeCallbacks(BOND_TIMEOUT);
        sH.postDelayed(BOND_TIMEOUT, BOND_TIMEOUT_MS);
    }

    private static void bondTimeout() {
        BluetoothAdapter a = sBluetooth.adapter();
        Bond b = sBond;
        if (b == null) return;
        Log.w(TAG, "bonding " + b.addr + " timed out");
        if (!b.repair && a != null) {
            try {
                BluetoothDevice d = a.getRemoteDevice(b.addr);
                if (d.getBondState() == BluetoothDevice.BOND_BONDING) d.cancelBondProcess();
            } catch (Throwable t) {
                Log.w(TAG, "cancelBondProcess: " + t);
            }
        }
        failed(b.addr);
    }

    /** The bond of {@code addr} came to nothing: the windows go on in a moment. */
    private static void failed(String addr) {
        if (sPause.failed(addr, SystemClock.elapsedRealtime())) Log.i(TAG, addr + " failed " + BondPause.FAILS + " times: cooldown");
        sBond = null;
        sH.postDelayed(EVALUATE, 2_000);
    }

    private static void onBondState(BluetoothDevice d, String addr, int s) {
        Bond b = sBond;
        if (b == null || !b.addr.equals(addr)) {
            if (!sRemotes.isRemote(d)) return;
            Log.i(TAG, "bond state " + addr + " -> " + s + " (not started by us)");
            if (s == BluetoothDevice.BOND_NONE) {
                newBudget("a remote's bond was removed");
                sFirmware.forget(addr);
                sReminder.unbonded();
            }
            evaluateIn(2_000);
            return;
        }
        Log.i(TAG, "bond state " + addr + " -> " + s + (b.repair ? " (re-pair)" : ""));
        if (b.repair) {
            if (s == BluetoothDevice.BOND_NONE) {
                sH.removeCallbacks(BOND_TIMEOUT);
                bond(d, BondedRemotes.name(d));
            }
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (s == BluetoothDevice.BOND_BONDED) {
            sH.removeCallbacks(BOND_TIMEOUT);
            sBond = null;
            sWindow.closeManual();
            sPause.bonded(addr, now);
            sRemotes.remember(addr);
            String name = BondedRemotes.name(d);
            Log.i(TAG, "remote bonded: " + addr + " " + name);
            sHidLink.connect(d, "bonded");
            if (!sReminder.open()) Notify.show(sApp, sApp.getString(R.string.lumen_remote_connected), name);
            sH.postDelayed(EVALUATE, 2_000);
        } else if (s == BluetoothDevice.BOND_NONE) {
            sH.removeCallbacks(BOND_TIMEOUT);
            failed(addr);
            if (sWindow.manual(now)) notify(R.string.lumen_remote_pair_failed, pairHint());
        }
    }

    /** Bond / connection of a remote changed: tell the first-run setup (lossy event, it also polls). */
    private static void stateChanged() {
        try {
            if (sHost != null) sHost.remoteChanged(sApp);
        } catch (Throwable t) {
            Log.w(TAG, "setup event: " + t);
        }
        sReminder.changed();
    }

    // =================================================================== receivers

    private static void registerReceivers() {
        try {
            IntentFilter pf = new IntentFilter(BluetoothDevice.ACTION_PAIRING_REQUEST);
            pf.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
            sApp.registerReceiver(PAIRING, pf, null, sH, Context.RECEIVER_EXPORTED);

            IntentFilter bf = new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
            bf.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
            bf.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
            bf.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
            for (String audio : Bluetooth.AUDIO_CHANGED) bf.addAction(audio);
            bf.addAction(ACTION_BATTERY);
            sApp.registerReceiver(BT, bf, null, sH, Context.RECEIVER_EXPORTED);

            IntentFilter sf = new IntentFilter(Intent.ACTION_SCREEN_ON);
            sf.addAction(Intent.ACTION_SCREEN_OFF);
            sApp.registerReceiver(SCREEN, sf, null, sH, Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.e(TAG, "registerReceivers", t);
        }
    }

    private static final BroadcastReceiver PAIRING = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                int v = i.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1);
                Bond b = sBond;
                if (d == null || b == null || b.repair || !b.addr.equals(d.getAddress())) return;
                Log.i(TAG, "pairing request " + d.getAddress() + " variant=" + v);
                if (v != BluetoothDevice.PAIRING_VARIANT_PASSKEY_CONFIRMATION
                        && v != 3 /* PAIRING_VARIANT_CONSENT */) {
                    Log.w(TAG, "variant " + v + " needs user input; left to the system dialog");
                    return;
                }
                boolean ok = d.setPairingConfirmation(true);
                Log.i(TAG, "setPairingConfirmation(true) -> " + ok);
                if (ok && isOrderedBroadcast()) abortBroadcast();
            } catch (Throwable t) {
                Log.w(TAG, "pairing request: " + t);
            }
        }
    };

    private static final BroadcastReceiver BT = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                String a = i.getAction();
                if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(a)) {
                    onAdapterState(i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1));
                    return;
                }
                if (Arrays.asList(Bluetooth.AUDIO_CHANGED).contains(a)) {
                    // Bluetooth audio came / went: the automatic scan mode depends on it
                    if (sMode != Mode.IDLE) evaluateIn(1_000);
                    return;
                }
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                if (d == null) return;
                String addr = d.getAddress();
                boolean remote = sRemotes.isRemote(d);
                switch (a) {
                    case ACTION_BATTERY -> {
                        if (!remote) return;
                        int level = i.getIntExtra(EXTRA_BATTERY, -1);
                        sRemotes.battery(addr, level);
                        Log.i(TAG, "battery " + addr + " " + level + " %");
                        stateChanged();
                    }
                    case BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        onBondState(d, addr, i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1));
                        if (sRemotes.isRemote(d)) stateChanged();
                    }
                    case BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        if (isCandidate(addr)) {
                            Log.i(TAG, "re-pair candidate " + addr + ": ACL connected");
                            sCandidate.linked();
                        }
                        if (!remote) return;
                        sLinked = d;
                        sH.removeCallbacks(LINK_CHECK);
                        sH.postDelayed(LINK_CHECK, SilentLinks.LOOK_MS);
                        evaluateIn(1_000);                    // the policy again
                        stateChanged();
                        // the HID input device comes up a moment after the ACL link: report it again
                        sH.postDelayed(RemotePairing::stateChanged, 2_500);
                        sReminder.linkedSoon(2_500);
                    }
                    case BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        if (!remote) return;
                        if (d.equals(sLinked)) sH.removeCallbacks(LINK_CHECK);
                        evaluateIn(1_000);
                        stateChanged();
                    }
                    default -> { }
                }
            } catch (Throwable t) {
                Log.w(TAG, "bt receiver: " + t);
            }
        }
    };

    private static void onAdapterState(int s) {
        Log.i(TAG, "adapter state " + s);
        if (s == BluetoothAdapter.STATE_ON) {
            sHidLink.bind();
            newBudget("Bluetooth on");
            evaluateIn(3_000);
        } else if (s == BluetoothAdapter.STATE_TURNING_OFF || s == BluetoothAdapter.STATE_OFF) {
            setIdle("Bluetooth turning off");
            sBond = null;
            sH.removeCallbacks(BOND_TIMEOUT);
        }
    }

    private static final BroadcastReceiver SCREEN = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                    setIdle("screen off: waiting for SCREEN_ON");
                    sReminder.stop();
                } else {
                    // waking from standby is the user's "power on": same recover window as at boot
                    openBootWindow("screen on");
                    sHidLink.connectAll("screen on");
                    newBudget("screen on");
                    evaluateIn(2_000);
                    sReminder.woke();
                }
            } catch (Throwable t) {
                Log.w(TAG, "screen receiver: " + t);
            }
        }
    };

    // =================================================================== helpers

    static boolean interactive(Context app) {
        try {
            PowerManager pm = app.getSystemService(PowerManager.class);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    private static int pairHint() { return PairKeys.text(R.string.lumen_remote_pair_hint, R.string.lumen_remote_pair_hint_menu); }

    private static void notify(int titleRes, int descRes) {
        try {
            Notify.show(sApp, sApp.getString(titleRes), descRes != 0 ? sApp.getString(descRes) : null);
        } catch (Throwable t) {
            Log.w(TAG, "notify: " + t);
        }
    }
}
