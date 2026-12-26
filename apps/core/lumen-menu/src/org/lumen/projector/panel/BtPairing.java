// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.Manifest;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import org.lumen.menu.BtPairStep;
import org.lumen.projector.R;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.TextRow;
import org.lumen.projector.ui.PanelTheme;

import java.nio.charset.StandardCharsets;

/**
 * Bluetooth pairing requests while a panel of ours is on screen, on every model (one class, both window hosts): the
 * menu answers the request on its own page instead of leaving Android's prompt behind its window (rule and evidence:
 * org.lumen.menu.BtPairStep). The receiver runs right after lumen-remote's (its RemotePairing takes the remote it is
 * bonding at SYSTEM_HIGH_PRIORITY and stops the broadcast) and before the base's TvSettings receiver (priority 0); it
 * stops the broadcast only for a request the menu shows. Only the Bluetooth stack may send it (BLUETOOTH_PRIVILEGED).
 * The page: the stock title "«name» requests Bluetooth pairing", the code where there is one, Pair and Cancel (stock
 * newsettings BluInputPairDialog texts); BACK, HOME or the panel closing before Pair cancel the bond process, as the
 * base's prompt does when it is left. One listener for the life of the process: a menu that is built again takes the place
 * of the one before it.
 */
final class BtPairing {
    private static final String TAG = "LumenBtPair";
    /** Right after lumen-remote's RemotePairing (IntentFilter.SYSTEM_HIGH_PRIORITY), before TvSettings (0). */
    static final int PRIORITY = IntentFilter.SYSTEM_HIGH_PRIORITY - 1;

    /** The menu that shows the request. */
    interface Menu {
        /** it is on screen with its pages (not the brightness bar) */
        boolean shown();

        void push(Page p);

        /** pops {@code p} when it is the page shown */
        void back(Page p);
    }

    private static BtPairing sOne;

    private final Context app;
    private PanelHost windows;
    private Menu menu;
    private BtPairStep.Pending pending;
    private Page page;

    private BtPairing(Context app) { this.app = app; }

    /** {@code menu} answers from now on, {@code windows} holds the other panels of ours (game menu, power menu, brightness bar). */
    static void answer(Context c, PanelHost windows, Menu menu) {
        Context app = c.getApplicationContext();
        if (sOne == null || sOne.app != app) {
            sOne = new BtPairing(app);
            sOne.listen();
        }
        sOne.windows = windows;
        sOne.menu = menu;
    }

    /** {@code menu} is built no more; the panels of ours still give way to Android's prompt. */
    static void gone(Menu menu) { if (sOne != null && sOne.menu == menu) sOne.menu = null; }

    private void listen() {
        try {
            IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_PAIRING_REQUEST);
            f.setPriority(PRIORITY);
            app.registerReceiver(requests, f, Manifest.permission.BLUETOOTH_PRIVILEGED, null, Context.RECEIVER_EXPORTED);
            app.registerReceiver(bonds, new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
                    Manifest.permission.BLUETOOTH_PRIVILEGED, null, Context.RECEIVER_EXPORTED);
        } catch (RuntimeException e) {
            Log.w(TAG, "listen: " + e);
        }
    }

    private final BroadcastReceiver requests = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                int variant = i.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, BluetoothDevice.ERROR);
                int key = i.getIntExtra(BluetoothDevice.EXTRA_PAIRING_KEY, BluetoothDevice.ERROR);
                if (d == null) return;
                boolean here = menu != null && menu.shown();
                BtPairStep.Way w = BtPairStep.way(here, !here && windows.current() != null, variant, key);
                Log.i(TAG, "request " + d.getAddress() + " variant " + variant + ": " + w);
                if (w == BtPairStep.Way.MENU) {
                    show(d, BtPairStep.plan(variant, key));
                    if (isOrderedBroadcast()) abortBroadcast();          // no prompt behind the menu; after the page, a request without one is Android's
                } else if (w == BtPairStep.Way.CLOSE_PANEL) {
                    windows.dismissAll();                                // Android's prompt in front, with the keys
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "request: " + e);
            }
        }
    };

    private final BroadcastReceiver bonds = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
                int state = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
                BtPairStep.Pending p = pending;
                if (d == null || p == null || !p.ends(d.getAddress(), state)) return;
                Log.i(TAG, "bond " + d.getAddress() + " state " + state + ": page closes");
                close(p);
            } catch (RuntimeException e) {
                Log.w(TAG, "bond: " + e);
            }
        }
    };

    /** The request's page on top of the menu (a page of the same request before it is replaced, never cancelled). */
    private void show(BluetoothDevice d, BtPairStep.Plan plan) {
        BtPairStep.Pending old = pending;
        if (old != null) {
            old.replacedBy(d.getAddress());
            close(old);                    // another device's open request is cancelled by its page going
        }
        BtPairStep.Pending p = new BtPairStep.Pending(d.getAddress(), plan);
        BtPairStep.Bond bond = bond(d);
        String name = BtPage.name(d);
        Page pg = new Page(app.getString(R.string.lumen_m_bt_pair_request, name));
        if (plan.text == BtPairStep.Text.CHECK_CODE) pg.add(new TextRow(app, app.getString(R.string.lumen_m_bt_pair_confirm, name)));
        if (plan.text == BtPairStep.Text.TYPE_CODE) pg.add(new TextRow(app, app.getString(R.string.lumen_m_bt_pair_type)));
        if (!plan.code.isEmpty()) pg.add(new TextRow(app, plan.code, PanelTheme.PANEL_TITLE, PanelTheme.TEXT));
        if (plan.pairRow) {
            pg.add(new NavRow(app, app.getString(R.string.lumen_m_bt_pair), () -> {
                if (p.pair(bond)) close(p);
            }).setChevron(false));
        }
        pg.add(new NavRow(app, app.getString(R.string.lumen_m_cancel), () -> {
            p.cancel(bond);
            close(p);
        }).setChevron(false));
        pg.setInitialFocus(pg.rows().size() - (plan.pairRow ? 2 : 1));     // Pair, else the only row: Cancel
        pg.setOnShown(() -> p.shown(bond));
        pg.setOnHidden(() -> {
            p.left(bond);                  // BACK, HOME, auto-hide: unanswered = cancelled
            if (pending == p) {
                pending = null;
                page = null;
            }
        });
        pending = p;
        page = pg;
        menu.push(pg);
    }

    /** Closes the page of {@code p} when it is the page shown. */
    private void close(BtPairStep.Pending p) {
        if (pending != p || page == null) return;
        Page pg = page;
        pending = null;
        page = null;
        if (menu != null) menu.back(pg);
    }

    /** The stack calls of one device (system APIs; BLUETOOTH_PRIVILEGED for the confirmation and the cancel). */
    private static BtPairStep.Bond bond(BluetoothDevice d) {
        return new BtPairStep.Bond() {
            @Override public void confirm() {
                try {
                    Log.i(TAG, "confirm " + d.getAddress() + ": " + d.setPairingConfirmation(true));
                } catch (RuntimeException e) {
                    Log.w(TAG, "confirm " + d.getAddress() + ": " + e);
                }
            }

            @Override public void pin(String code) {
                try {                      // the base's setPin(String) sends the same UTF-8 bytes
                    Log.i(TAG, "pin " + d.getAddress() + ": " + d.setPin(code.getBytes(StandardCharsets.UTF_8)));
                } catch (RuntimeException e) {
                    Log.w(TAG, "pin " + d.getAddress() + ": " + e);
                }
            }

            @Override public void cancel() {
                try {
                    Log.i(TAG, "cancel " + d.getAddress() + ": " + d.cancelBondProcess());
                } catch (RuntimeException e) {
                    Log.w(TAG, "cancel " + d.getAddress() + ": " + e);
                }
            }
        };
    }
}
