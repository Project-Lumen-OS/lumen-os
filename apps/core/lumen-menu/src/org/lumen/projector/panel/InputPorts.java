// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.lumen.hdmiports.HdmiPort;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.source.SourceKey;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/** The HDMI inputs for the list of them ({@link SourcePage}) and for their tiles ({@link InputTiles}): what the HDMI app says, and what choosing one does. */
final class InputPorts {
    /** {@code all}: null, the HDMI app did not answer. {@code open}: the numbers of those on screen, null while that is not known. */
    record Now(List<HdmiPort> all, int[] open) {
        boolean onScreen(int port) { return open != null && IntStream.of(open).anyMatch(p -> p == port); }
    }

    /** org.lumen.tvinput's reason of an open from here: the viewer shows its own banner with the input's name. */
    static final String REASON = "source_page";

    private static final ExecutorService BG = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-input-ports"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context app;
    private final Question<Now> ports;
    private HdmiPorts.Watch watch;

    /** {@code heard} gets each answer to {@link #read}. */
    InputPorts(Context app, Consumer<Now> heard) {
        this.app = app;
        this.ports = new Question<>(BG, heard);
    }

    void read() { ports.ask(() -> new Now(HdmiPorts.read(app), HdmiPorts.shown(app))); }

    void drop() { ports.drop(); }

    void settled(Runnable then) { ports.settled(then); }

    /** Runs {@code changed} whenever a port may have changed, null: no longer. */
    void follow(Runnable changed) {
        if (changed != null && watch == null) watch = HdmiPorts.watch(app, MAIN, changed);
        else if (changed == null && watch != null) {
            watch.close();
            watch = null;
        }
    }

    /**
     * The user chose the input {@code port}: the menu closes and the input opens. The one on screen stays as it is, and which one that is is asked
     * then: a menu that has just opened still shows what it knew the last time.
     */
    static void choose(Context app, Consumer<Runnable> closeThen, int port) {
        closeThen.accept(() -> BG.execute(() -> MenuController.safe("input " + port, () -> {
            if (!new Now(null, HdmiPorts.shown(app)).onScreen(port)) SourceKey.openPort(app, port, REASON);
        })));
    }
}
