// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.content.Context;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * An install on a projector with one half, from the app's side. The root side is played: it hears what init hears, and says what AreaMain says
 * (its own work is asked in :lumen-areas).
 */
public final class ViaAreasTest extends OnAProjector implements ServiceHost {
    private final ViaAreas way = new ViaAreas();
    private final List<Integer> ends = Collections.synchronizedList(new ArrayList<>());
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean stop, over;
    private volatile Consumer<String> root = what -> { };
    private Thread init;
    private UpdateManifest manifest;
    private UpdateManifest.Pkg pack;

    @Before
    public void aDownloadedUpdate() throws Exception {
        for (String name : List.of(ViaAreas.REQUEST, ViaAreas.STATE, ViaAreas.WHY, ViaAreas.BEAT, ViaAreas.STOP, ViaAreas.PERCENT)) Projector.set(name, "");
        Projector.set(ViaAreas.SPARE, "cache");
        manifest = new UpdateManifest(p.release("1.0.11", null).json());
        pack = manifest.full();
        Files.write(Ota.zip(p.app, pack).toPath(), new byte[1]);
        Files.write(Ota.metadata(p.app, pack).toPath(), new byte[1]);
        Store st = p.store();
        st.setFirmwareConsent(true);
        st.setState(UpdateState.DOWNLOADED);
        init = new Thread(() -> {
            while (!over) {
                String what = Ota.prop(ViaAreas.REQUEST);
                if (!what.isEmpty()) {
                    Projector.set(ViaAreas.REQUEST, "");
                    asked.add(what);
                    root.accept(what);
                }
                Projector.holdUntil(() -> over || !Ota.prop(ViaAreas.REQUEST).isEmpty());
            }
        }, "init");
        init.start();
    }

    @After
    public void theEndOfInit() throws Exception {
        over = true;
        init.join();
    }

    private static void says(String state, String why) {
        Projector.set(ViaAreas.WHY, why);
        Projector.set(ViaAreas.STATE, state);
    }

    private void install() { way.install(this, p.store(), manifest, pack); }

    @Test
    public void theNewSystemWaitsForTheRestart() throws Exception {
        List<String> orders = new ArrayList<>();
        root = what -> {
            try {
                orders.add(Files.readString(new File(Ota.dir(p.app), ViaAreas.ORDER).toPath()));
            } catch (java.io.IOException e) {
                orders.add(e.toString());
            }
            assertThat(p.store().state()).isEqualTo(UpdateState.INSTALLING);
            says("working", "");
            Projector.set(ViaAreas.PERCENT, "42");
            Projector.holdUntil(() -> p.store().progress() > 0.4f);
            says("done", "");
        };
        install();
        assertThat(ends).containsExactly(Ota.ERR_SUCCESS);
        assertThat(asked).containsExactly("update");
        assertThat(orders).containsExactly("package=" + Ota.zip(p.app, pack) + "\nsize=0\nsha256=\nbuild=lumen-1.0.11\nspare=cache\n");
        assertThat(p.store().progress()).isWithin(0.001f).of(0.42f);
        assertThat(p.store().pendingTarget()).isEqualTo("lumen-1.0.11");
        assertThat(way.status()).isEqualTo(Ota.UE_NEED_REBOOT);
        // the user does not want it any more
        root = what -> says("undone", "");
        way.revertReady();
        assertThat(asked).containsExactly("update", "undo").inOrder();
        assertThat(way.status()).isEqualTo(Ota.UE_IDLE);
    }

    @Test
    public void whatTheRootSideRefuses() {
        root = what -> says("failed", "room");
        install();
        assertThat(ends).containsExactly(Ota.ERR_NOT_ENOUGH_SPACE);
    }

    /** The table that starts was touched and could not be put back: the updater takes it back itself, once, and only then says how it stands. */
    @Test
    public void aSwitchThatStoppedHalfway() {
        root = what -> says(what.equals("undo") ? "undone" : "failed", what.equals("undo") ? "" : "half");
        install();
        assertThat(asked).containsExactly("update", "undo").inOrder();
        assertThat(ends).containsExactly(-1);
        assertWithMessage("the running version starts again").that(p.store().errorRes()).isNotEqualTo("err_install_half");
        // nobody may read that the current version keeps working
        for (String why : List.of("half", "state")) {
            ends.clear();
            asked.clear();
            p.store().setState(UpdateState.DOWNLOADED);
            root = what -> says("failed", what.equals("undo") ? why : "half");
            install();
            assertWithMessage(why).that(asked).containsExactly("update", "undo").inOrder();
            assertThat(ends).containsExactly(-1);
            assertWithMessage(why).that(p.store().errorRes()).isEqualTo("err_install_half");
        }
    }

    /** It never came, or it died in the middle: the user does not wait for ever, and should it live after all it ends before its first table. */
    @Test
    public void aRootSideThatSaysNothing() {
        install();
        assertThat(ends).containsExactly(-1);
        assertThat(Ota.prop(ViaAreas.STOP)).isEqualTo("1");
        // one that works for longer than that is heard
        ends.clear();
        p.store().setState(UpdateState.DOWNLOADED);
        root = what -> {
            says("working", "");
            for (int i = 0; i < 12; i++) {
                Projector.set(ViaAreas.BEAT, "" + i);
                long from = Ota.CLOCK.now();
                Projector.holdUntil(() -> Ota.CLOCK.now() - from > ViaAreas.SILENT_MS / 4);
            }
            says("done", "");
        };
        install();
        assertThat(ends).containsExactly(Ota.ERR_SUCCESS);
    }

    @Test
    public void cancel() {
        says("working", "");
        Thread worker = new Thread(() -> {
            Projector.holdUntil(() -> "1".equals(Ota.prop(ViaAreas.STOP)));
            says("failed", "stopped");
        });
        worker.start();
        way.cancel();
        assertThat(Ota.prop(ViaAreas.STATE)).isEqualTo("failed");
        assertThat(ViaAreas.code(Ota.prop(ViaAreas.WHY))).isEqualTo(Ota.ERR_USER_CANCELED);
    }

    /** The app was stopped while the root side worked. */
    @Test
    public void anInstallIsFollowedAgain() {
        p.store().setState(UpdateState.INSTALLING);
        says("done", "");
        way.watch(this, p.store());
        assertThat(ends).containsExactly(Ota.ERR_SUCCESS);
        // a restart has taken it away
        says("", "");
        way.watch(this, p.store());
        assertThat(p.store().state()).isEqualTo(UpdateState.ERROR);
        assertThat(ends).hasSize(1);
        // it is finished, and nobody has noted that
        p.store().setState(UpdateState.IDLE);
        says("done", "");
        way.watch(this, p.store());
        assertThat(p.store().state()).isEqualTo(UpdateState.READY);
    }

    @Test
    public void nothingBeginsWithoutTheWordOfTheUser() {
        p.store().setFirmwareConsent(false);
        install();
        assertThat(ends).isEmpty();
        assertWithMessage("the root side hears nothing").that(asked).isEmpty();
        assertThat(p.store().state()).isEqualTo(UpdateState.DOWNLOADED);
    }

    // ---- ServiceHost

    @Override public Context context() { return p.app; }

    @Override public boolean stopRequested() { return stop; }

    @Override public void sleep(long ms) {
        long from = Ota.CLOCK.now();
        Projector.holdUntil(() -> Ota.CLOCK.now() - from >= ms);
    }

    @Override public void progress(String title, int pct) { }

    @Override public void acquireWake() { }

    @Override public void releaseWake() { }

    @Override public void complete(int code) { ends.add(code); }

    @Override public boolean repeat(ServiceJob kind) { return false; }

    @Override public boolean busy() { return false; }

    @Override public String version() { return "1.0.11"; }
}
