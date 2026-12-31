// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.lumen.hdmiports.HdmiPort;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.projector.R;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.TextRow;
import org.lumen.source.SourceKey;
import org.lumen.ui.Newest;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * The input picker of every projector: what the quick menu's Input tile and All settings, Input source, Sources open
 * (stock newsettings signal page, signal_list: SignalRepository.getSignalSourceList lists the HDMI sources with their
 * connect state and OK goes to the one picked). Every HDMI port of the HDMI app with its state, the one on screen
 * marked; OK closes the menu and opens that port, the one already on screen only closes it. The remote's Source key
 * keeps its own step (lumen-source). The ports are read on a worker each time the page shows and on every port change
 * while it is up; the rows change on the main thread, and the page is repainted only when what it shows changed (a
 * repaint shows the page again, so an unchanged read must not ask for one).
 */
final class SourcePage {
    /** What the page needs from the menu. Main thread. */
    interface Host {
        /** Repaints {@code page} when it is shown, the focus on row {@code focus} (-1: where it is). */
        void refreshPage(Page page, int focus);

        /** True while the user has not moved since the page opened (the read may still place the focus). */
        boolean untouched();

        void closeThen(Runnable r);
    }

    /** org.lumen.tvinput's reason of an open from here: the viewer shows its own banner with the input's name. */
    static final String REASON = "source_page";

    private static final ExecutorService BG = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-source-page"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context app;
    private final Host host;
    final Page page;
    private final List<PortRow> rows = new ArrayList<>();
    private String sig;
    private String painted;
    private HdmiPorts.Watch watch;
    private final Newest reads = new Newest();

    SourcePage(Context c, Host host) {
        app = c.getApplicationContext();
        this.host = host;
        page = new Page(app.getString(R.string.lumen_m_source_list));
        page.setOnShown(this::shown);
        page.setOnHidden(() -> {
            reads.drop();                                      // a late one would count as painted
            painted = null;                                    // the next open places the focus again
            stopWatch();
        });
    }

    /** Shown: read now, and again on every port change while the page is up (stopped by the next change off it). */
    private void shown() {
        if (watch == null) watch = HdmiPorts.watch(app, MAIN, () -> {
            if (!page.rows().isEmpty() && page.rows().get(0).isAttachedToWindow()) reload();
            else stopWatch();
        });
        reload();
    }

    private void stopWatch() {
        if (watch != null) watch.close();
        watch = null;
    }

    /** Reads the ports again. */
    void reload() {
        Consumer<Runnable> newest = reads.only(Runnable::run);
        BG.execute(() -> {
            List<HdmiPort> ports = HdmiPorts.read(app);
            int[] open = HdmiPorts.shown(app);
            MAIN.post(() -> newest.accept(() -> apply(ports == null ? new ArrayList<>() : ports, open)));
        });
    }

    /** The row of the port on screen, else the first row (where the picker opens). */
    int focusIndex() {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).isChecked()) return i;
        return 0;
    }

    private void apply(List<HdmiPort> ports, int[] open) {
        String s = sig(ports);
        if (!s.equals(sig)) {
            sig = s;
            page.clear();
            rows.clear();
            for (HdmiPort p : ports) rows.add(page.add(new PortRow(app, p.port, p.line(), this::pick)));
            if (ports.isEmpty()) page.add(new TextRow(app, app.getString(R.string.lumen_m_hdmi_none)));
        }
        StringBuilder now = new StringBuilder(s);
        for (int i = 0; i < rows.size() && i < ports.size(); i++) {
            boolean on = onScreen(open, ports.get(i).port);
            rows.get(i).show(ports.get(i), on);
            now.append(ports.get(i).state).append(on ? '*' : '.');
        }
        if (now.toString().equals(painted)) return;
        painted = now.toString();
        host.refreshPage(page, host.untouched() ? focusIndex() : -1);
    }

    private void pick(PortRow r) { pick(app, host::closeThen, r.port, r.isChecked()); }

    /** The user chose the input {@code port}, here or on its own tile: the menu closes and the input opens. The one on screen stays there. */
    static void pick(Context c, Consumer<Runnable> closeThen, int port, boolean shown) {
        closeThen.accept(() -> { if (!shown) SourceKey.openPort(c, port, REASON); });
    }

    static boolean onScreen(int[] open, int port) {
        if (open != null) for (int p : open) if (p == port) return true;
        return false;
    }

    private static String sig(List<HdmiPort> ports) {
        StringBuilder b = new StringBuilder();
        for (HdmiPort p : ports) b.append(p.port).append('|').append(p.line()).append(';');
        return b.toString();
    }

    /** One HDMI port: its name, its state on the right with the signal dot, marked while it is on screen. */
    static final class PortRow extends CheckRow implements MenuRowFrame.Radio {
        final int port;
        private CharSequence state;
        private int dot = -1;

        PortRow(Context c, int port, CharSequence title, java.util.function.Consumer<PortRow> onPick) {
            super(c, title, false, null);
            this.port = port;
            setOnClick(() -> onPick.accept(this));
        }

        void show(HdmiPort p, boolean onScreen) {
            state = HdmiPorts.words(getContext(), p.state);           // the one wording of a port state
            dot = p.state == HdmiPort.ON ? 1 : 0;                      // the signal dot: on / picture only
            setChecked(onScreen);
        }

        @Override public boolean radioSelected() { return isChecked(); }

        @Override public CharSequence radioValue() { return state; }

        @Override public int radioDot() { return dot; }
    }
}
