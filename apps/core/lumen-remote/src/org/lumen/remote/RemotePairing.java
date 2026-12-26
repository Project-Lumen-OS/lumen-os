// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.ParcelUuid;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.R;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.ui.Notify;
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
 * whether a bonded one was reset of {@link RepairCandidate}. {@link BondedRemotes} knows the remotes that are bonded, {@link HidLink}
 * connects them, {@link RemoteReminder} asks for one that is lost. The app gives a {@link RemoteHost}.
 *
 * The XGIMI BLE remote advertises LE *limited* discoverable while in pairing mode (Back + Home held), so the stock Android TV
 * scanners (classic discovery) never list it. Proven on the device: unfiltered LE scan, connectable, createBond(TRANSPORT_LE),
 * confirm the pairing request. The app is persistent, so it also works during the first-run setup.
 *
 * <b>Scanning</b>: ONE long-running LE scan while a pairing window is open, so a remote put into pairing mode is seen within about a
 * second and bonded within ~3 s. It is started once per window and only restarted when its mode changes, after a bond attempt, after a
 * failure or every 25 min (Android moves a regular scan that runs longer than 30 min to opportunistic); starts are at least 7 s apart
 * (Android throttles more than 5 starts per 30 s). The scan has no ScanFilter: ScanFilter cannot match a name prefix and the remote's
 * advertisement is not verified to carry the HID UUID 0x1812; instead the binder callback posts only what RemoteMatch.worthPosting keeps
 * (an XGIMI or table name, the XGIMI company data, the HID service), and each address gets one "advert" log line with the match's verdict
 * per scan.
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

    private static final ParcelUuid HID = ParcelUuid.fromString(RemoteMatch.HID_UUID);

    private static final long FIRST_CHECK_MS = 3_000;
    private static final long BOOT_MAX_UPTIME_MS = 10 * 60_000;   // process start counts as boot
    private static final long SCAN_REFRESH_MS = 25 * 60_000;
    private static final long SCAN_RETRY_MS = 30_000;
    private static final long MIN_START_GAP_MS = 7_000;    // Android throttles >5 scan starts / 30 s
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
    private static RemoteReminder sReminder;

    // ---- state, lumen-remote thread only (except the volatile ones, read by the scan callback and by state())
    private static PairingWindow sWindow;
    private static BondPause sPause;
    /** The current window (PairingWindow.*); MANUAL also widens the binder-thread pre-filter. */
    private static volatile int sMode = PairingWindow.IDLE;
    private static volatile boolean sScanning;
    private static int sScanMode = -1;
    private static long sScanStartedAt;
    private static long sLastStart;
    private static volatile String sBondingAddr;
    private static volatile String sRepairAddr;
    /** Advertised name of the remote being bonded (State.found); read by binder threads. */
    private static volatile String sBondingName;
    /** A bonded remote that may have been reset, null = none. */
    private static RepairCandidate sCandidate;
    private static Boolean sLastAudio;
    private static String sLastIdle;
    private static final Set<String> sRecoverSkipped = new HashSet<>();
    private static final Set<String> sSeen = new HashSet<>();

    private static final Runnable EVALUATE = RemotePairing::evaluate;
    private static final Runnable BOND_TIMEOUT = RemotePairing::bondTimeout;
    private static final Runnable REPAIR_CHECK = RemotePairing::repairCheck;

    private RemotePairing() {}

    // =================================================================== entry points

    /** App.onCreate, main thread, once per process; host = the app's RemoteHost. */
    public static void install(Context ctx, RemoteHost host) {
        if (sApp != null) return;
        Context app = ctx.getApplicationContext();
        sHost = host;
        sH = SafeHandler.newThread("lumen-remote");
        sWindow = new PairingWindow();
        sPause = new BondPause();
        sBluetooth = new Bluetooth(app);
        sRemotes = new BondedRemotes(app);
        sHidLink = new HidLink(app, sH, sBluetooth, sRemotes);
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
     * User-requested pairing (Projector settings item): 120 s fast scan, shows the "Hold Back and Home" card. Any thread.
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
            notify(R.string.lumen_remote_pair_hint, R.string.lumen_remote_pair_window);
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
        st.scanning = sScanning;
        st.mode = PairingWindow.name(sMode);
        String bonding = sBondingAddr, repair = sRepairAddr;
        st.pairing = bonding != null || repair != null;
        if (bonding != null) {
            String n = sBondingName;
            st.found = n == null ? "" : n;
        }
        try {
            BluetoothAdapter a = sBluetooth.on();
            if (a != null) sRemotes.tell(st, a, repair);
        } catch (Throwable t) {
            Log.w(TAG, "state: " + t);
        }
        return st;
    }

    /** Main thread: a window or a notice of this module may be on screen now ({@link RemoteHost#promptGate}). */
    static boolean mayShow(Context app) {
        RemoteHost h = sHost;
        return h == null || h.promptGate(app, false) == RemoteHost.FREE;
    }

    /** A bond or a re-pair is under way. */
    static boolean busy() { return sBondingAddr != null || sRepairAddr != null; }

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
            notify(R.string.lumen_remote_pair_not_found, R.string.lumen_remote_pair_hint);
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
            if (w.idle != null) {
                setIdle(w.idle);
                if (w.next > 0) sH.postDelayed(EVALUATE, w.next);
                return;
            }
        }
        // a bonded remote that does not come back by itself is asked to connect again and again (X50 rule)
        if (w.mode == PairingWindow.RECOVER && sHidLink.sinceAsked(now) >= PairingWindow.CONNECT_RETRY_MS) sHidLink.connectAll("recover window");
        if (sMode != w.mode) Log.i(TAG, "pairing window " + PairingWindow.name(sMode) + " -> " + PairingWindow.name(w.mode));
        sMode = w.mode;
        sLastIdle = null;

        long next = w.next;
        int want = PairingWindow.LOW_LATENCY;
        if (w.mode != PairingWindow.MANUAL && !reminder && FirstSetup.done(sApp)) {
            want = sWindow.calmScan(w.mode, now, audio(a));
            long fast = w.mode == PairingWindow.NEW ? sWindow.fastLeft(now) : 0;
            if (fast > 0) next = Math.min(next, fast);
        }
        if (sScanning && (sScanMode != want || now - sScanStartedAt >= SCAN_REFRESH_MS)) {
            Log.i(TAG, sScanMode != want ? "scan mode " + sScanMode + " -> " + want : "refreshing the long-running scan");
            stopScan();
        }
        if (!sScanning) {
            long gap = now - sLastStart;
            if (sLastStart != 0 && gap < MIN_START_GAP_MS) {
                sH.postDelayed(EVALUATE, MIN_START_GAP_MS - gap);
                return;
            }
            startScan(a, want);
            if (!sScanning) {
                sH.postDelayed(EVALUATE, SCAN_RETRY_MS);
                return;
            }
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
        sMode = PairingWindow.IDLE;
        if (!why.equals(sLastIdle)) Log.i(TAG, why);
        sLastIdle = why;
    }

    // =================================================================== scanning

    private static final ScanCallback CB = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            if (sH != null && r != null && worthPosting(r)) sH.post(() -> handle(r));
        }

        @Override public void onBatchScanResults(List<ScanResult> rs) {
            if (sH == null || rs == null) return;
            for (ScanResult r : rs) if (r != null && worthPosting(r)) sH.post(() -> handle(r));
        }

        @Override public void onScanFailed(int err) {
            Log.w(TAG, "scan failed " + err);
            if (sH == null) return;
            sH.post(() -> {
                if (err == SCAN_FAILED_ALREADY_STARTED) return;   // our callback is still scanning
                sScanning = false;
                sScanMode = -1;
                evaluateIn(SCAN_RETRY_MS);
            });
        }
    };

    /**
     * Binder thread, for every advertisement of every device nearby: keep only what can be an XGIMI
     * remote, without IPC (no BluetoothDevice.getName()) and without posting the rest.
     */
    private static boolean worthPosting(ScanResult r) {
        if (!sScanning || !r.isConnectable()) return false;
        ScanRecord rec = r.getScanRecord();
        if (rec == null) return false;
        return RemoteMatch.worthPosting(advert(r, rec.getDeviceName()), sMode == PairingWindow.MANUAL);
    }

    /** The advertisement as RemoteMatch reads it; name = the advertised one or the cached device name. */
    private static RemoteAdvert advert(ScanResult r, String name) {
        ScanRecord rec = r.getScanRecord();
        int flags = rec != null ? rec.getAdvertiseFlags() : -1;
        List<ParcelUuid> uuids = rec != null ? rec.getServiceUuids() : null;
        byte[] xgimi = rec != null ? rec.getManufacturerSpecificData(RemoteMatch.ADV_COMPANY) : null;
        return new RemoteAdvert(name, r.isConnectable(), flags, uuids != null && uuids.contains(HID), xgimi, r.getRssi());
    }

    private static void startScan(BluetoothAdapter a, int mode) {
        BluetoothLeScanner s = a.getBluetoothLeScanner();
        if (s == null) {
            Log.w(TAG, "no LE scanner");
            return;
        }
        try {
            ScanSettings st = new ScanSettings.Builder()
                    .setScanMode(mode)
                    .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                    .setReportDelay(0)
                    .build();
            sSeen.clear();
            sScanning = true;      // before startScan: the binder pre-filter checks it
            s.startScan(null, st, CB);    // unfiltered (see the class comment), name pre-filter in CB
            sScanMode = mode;
            sLastStart = sScanStartedAt = SystemClock.elapsedRealtime();
            Log.i(TAG, "continuous scan started mode=" + mode + " window=" + PairingWindow.name(sMode));
        } catch (Throwable t) {
            Log.w(TAG, "startScan: " + t);
            sScanning = false;
            sScanMode = -1;
        }
    }

    private static void stopScan() {
        // a re-pair candidate can only be confirmed by the scan that saw it
        dropCandidate(null);
        if (!sScanning) return;
        sScanning = false;
        sScanMode = -1;
        try {
            BluetoothAdapter a = sBluetooth.adapter();
            BluetoothLeScanner s = a == null ? null : a.getBluetoothLeScanner();
            if (s != null) s.stopScan(CB);
            Log.i(TAG, "scan stopped after " + (SystemClock.elapsedRealtime() - sScanStartedAt) / 1000 + " s");
        } catch (Throwable t) {
            Log.w(TAG, "stopScan: " + t);
        }
    }

    // =================================================================== an advertisement

    private static void handle(ScanResult r) {
        if (!sScanning || sMode == PairingWindow.IDLE || busy()) return;
        BluetoothDevice d = r.getDevice();
        if (d == null) return;
        long now = SystemClock.elapsedRealtime();
        String addr = d.getAddress();
        ScanRecord rec = r.getScanRecord();
        String name = rec != null ? rec.getDeviceName() : null;
        if (name == null) name = BondedRemotes.name(d);
        RemoteAdvert a = advert(r, name);
        boolean candidate = RemoteMatch.candidate(a, sMode == PairingWindow.MANUAL);
        boolean manual = sMode == PairingWindow.MANUAL && sWindow.manual(now);
        if (sSeen.add(addr)) {
            // once per address and scan: what the first live boot of a new remote needs to tell which rule refused it
            Log.i(TAG, "advert " + addr + " " + a + " bond=" + d.getBondState() + " -> " + (!candidate ? "not a remote"
                    : inPairingMode(a, manual) ? "a remote in pairing mode" : "a remote, not in pairing mode"));
        }
        if (!candidate || !r.isConnectable()) return;
        if (name != null && name.equalsIgnoreCase(sBluetooth.ownName())) return;
        boolean pairing = a.limited() || a.stockPairingMark();
        if (!pairing && isCandidate(addr)) {
            dropCandidate("advertises without the Limited flag or the pairing mark (reconnecting, not pairing)");
            return;
        }
        if (!inPairingMode(a, manual) || sPause.pauses(addr, now)) return;

        int bond = d.getBondState();
        if (bond == BluetoothDevice.BOND_BONDING) return;
        if (bond == BluetoothDevice.BOND_BONDED) {
            // Maybe our own bonded remote, reset into pairing mode (lost our keys): re-pair, but only
            // after REPAIR_CHECK confirms it. Automatic mode already requires a table remote in pairing
            // mode above; the address must be an XGIMI remote.
            if (!pairing || BondedRemotes.linked(d) || !(manual || sRemotes.isRemote(d))) {
                if (isCandidate(addr)) dropCandidate("connected / not a re-pair candidate");
            } else if (isCandidate(addr)) {
                sCandidate.seen(now);
            } else if (sCandidate == null) {                 // one candidate at a time
                sCandidate = new RepairCandidate(addr, now, sScanMode == PairingWindow.LOW_LATENCY);
                Log.i(TAG, "bonded " + addr + " advertises pairing mode while not connected (" + PairingWindow.name(sMode)
                        + "): re-pair if it still does in " + sCandidate.confirmMs / 1000 + " s");
                sH.removeCallbacks(REPAIR_CHECK);
                sH.postDelayed(REPAIR_CHECK, sCandidate.confirmMs);
            }
            return;
        }
        if (sMode == PairingWindow.RECOVER && !manual && FirstSetup.done(sApp) && !sRemotes.known(addr)) {
            if (sRecoverSkipped.add(addr)) {
                Log.i(TAG, "recover window: " + addr + " (" + name + ") is in pairing mode but is not a bonded"
                        + " remote: not paired automatically ('Pair remote' pairs it)");
            }
            return;
        }
        bond(d, name);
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

    /** RepairCandidate.confirmMs after the first Limited advert of a bonded, not connected remote. */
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
        String keep = !sScanning || sMode == PairingWindow.IDLE || busy() || d == null ? "window closed"
                : c.waking(now, sMode == PairingWindow.MANUAL && sWindow.manual(now));
        if (keep == null && d.getBondState() != BluetoothDevice.BOND_BONDED) keep = "no longer bonded";
        if (keep == null && BondedRemotes.linked(d)) keep = "connected now";
        if (keep != null) {
            Log.i(TAG, "re-pair candidate " + addr + ": " + keep + "; bond kept");
            evaluateIn(1_000);
            return;
        }
        Log.i(TAG, "bonded " + addr + " kept advertising pairing mode for " + c.seenForMs() / 1000
                + " s while not connected: removeBond, then pair again (" + PairingWindow.name(sMode) + ")");
        sRemotes.remember(addr);   // the re-pair may finish as a new bond in a RECOVER window
        stopScan();
        sRepairAddr = addr;
        boolean ok = false;
        try { ok = d.removeBond(); } catch (Throwable t) { Log.w(TAG, "removeBond: " + t); }
        if (!ok) {
            sRepairAddr = null;
            failed(addr);
            sH.postDelayed(EVALUATE, 2_000);
            return;
        }
        sH.removeCallbacks(BOND_TIMEOUT);
        sH.postDelayed(BOND_TIMEOUT, BOND_TIMEOUT_MS);
    }

    // =================================================================== a bond

    private static void bond(BluetoothDevice d, String name) {
        stopScan();
        sBondingAddr = d.getAddress();
        boolean ok = false;
        try {
            ok = d.createBond(BluetoothDevice.TRANSPORT_LE);
        } catch (Throwable t) {
            Log.w(TAG, "createBond: " + t);
        }
        Log.i(TAG, "createBond(LE) " + sBondingAddr + " (" + name + ") -> " + ok);
        if (!ok) {
            failed(sBondingAddr);
            sBondingAddr = null;
            sH.postDelayed(EVALUATE, 2_000);
            return;
        }
        sBondingName = name;
        // the remote-lost prompt shows the same state itself ("Found <name>")
        if (!sReminder.open()) notify(R.string.lumen_remote_pairing, 0);
        stateChanged();
        sH.removeCallbacks(BOND_TIMEOUT);
        sH.postDelayed(BOND_TIMEOUT, BOND_TIMEOUT_MS);
    }

    private static void bondTimeout() {
        BluetoothAdapter a = sBluetooth.adapter();
        String addr = sBondingAddr != null ? sBondingAddr : sRepairAddr;
        if (addr == null) return;
        Log.w(TAG, "bonding " + addr + " timed out");
        if (sBondingAddr != null && a != null) {
            try {
                BluetoothDevice d = a.getRemoteDevice(addr);
                if (d.getBondState() == BluetoothDevice.BOND_BONDING) d.cancelBondProcess();
            } catch (Throwable t) {
                Log.w(TAG, "cancelBondProcess: " + t);
            }
        }
        failed(addr);
        sBondingAddr = null;
        sRepairAddr = null;
        sH.postDelayed(EVALUATE, 2_000);
    }

    private static void failed(String addr) {
        if (sPause.failed(addr, SystemClock.elapsedRealtime())) Log.i(TAG, addr + " failed " + BondPause.FAILS + " times: cooldown");
    }

    private static void onBondState(BluetoothDevice d, String addr, int s) {
        boolean ours = addr.equals(sBondingAddr);
        boolean repair = addr.equals(sRepairAddr);
        if (!ours && !repair) {
            if (!sRemotes.isRemote(d)) return;
            Log.i(TAG, "bond state " + addr + " -> " + s + " (not started by us)");
            if (s == BluetoothDevice.BOND_NONE) {
                newBudget("a remote's bond was removed");
                sReminder.unbonded();
            }
            evaluateIn(2_000);
            return;
        }
        Log.i(TAG, "bond state " + addr + " -> " + s + (repair ? " (re-pair)" : ""));
        if (repair) {
            if (s == BluetoothDevice.BOND_NONE) {
                sRepairAddr = null;
                sH.removeCallbacks(BOND_TIMEOUT);
                bond(d, BondedRemotes.name(d));
            }
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (s == BluetoothDevice.BOND_BONDED) {
            sH.removeCallbacks(BOND_TIMEOUT);
            sBondingAddr = null;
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
            sBondingAddr = null;
            failed(addr);
            if (sWindow.manual(now)) notify(R.string.lumen_remote_pair_failed, R.string.lumen_remote_pair_hint);
            sH.postDelayed(EVALUATE, 2_000);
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
                if (d == null || sBondingAddr == null || !sBondingAddr.equals(d.getAddress())) return;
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
                    if (sMode != PairingWindow.IDLE) evaluateIn(1_000);
                    return;
                }
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                if (d == null) return;
                String addr = d.getAddress();
                if (ACTION_BATTERY.equals(a)) {
                    int level = i.getIntExtra(EXTRA_BATTERY, -1);
                    if (sRemotes.isRemote(d)) {
                        sRemotes.battery(addr, level);
                        Log.i(TAG, "battery " + addr + " " + level + " %");
                        stateChanged();
                    }
                    return;
                }
                if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(a) && isCandidate(addr)) {
                    Log.i(TAG, "re-pair candidate " + addr + ": ACL connected");
                    sCandidate.linked();
                }
                if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(a)) {
                    onBondState(d, addr, i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1));
                    if (sRemotes.isRemote(d)) stateChanged();
                } else if (sRemotes.isRemote(d)) {
                    // ACL connected / disconnected of the remote: re-check the policy
                    evaluateIn(1_000);
                    stateChanged();
                    if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(a)) {
                        // the HID input device comes up a moment after the ACL link: report it again
                        sH.postDelayed(RemotePairing::stateChanged, 2_500);
                        sReminder.linkedSoon(2_500);
                    }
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
            sBondingAddr = null;
            sRepairAddr = null;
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

    private static void notify(int titleRes, int descRes) {
        try {
            Notify.show(sApp, sApp.getString(titleRes), descRes != 0 ? sApp.getString(descRes) : null);
        } catch (Throwable t) {
            Log.w(TAG, "notify: " + t);
        }
    }
}
