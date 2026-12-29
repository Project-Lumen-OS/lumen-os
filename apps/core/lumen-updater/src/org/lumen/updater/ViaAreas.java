// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

import org.lumen.system.WholeFile;

/**
 * A projector with one half: the image's own root side (module lumen-areas, started by init on a request, release/ota/image/lumen_areas.rc) writes the system out
 * of a whole package into the area that does not run, asks it, and makes it the one that starts. This side downloads, orders and follows. The order names the
 * package and what the signed manifest says about the system in it. The boot gate judges the new version at its first start, as on every other projector.
 */
final class ViaAreas implements InstallWay {
    static final String REQUEST = "sys.lumen.area.request", STATE = "sys.lumen.area.state", PERCENT = "sys.lumen.area.pct",
            WHY = "sys.lumen.area.why", MESSAGE = "sys.lumen.area.msg", BEAT = "sys.lumen.area.beat", STOP = "sys.lumen.area.stop";
    /** the partition of the maker beside super that a system can lie on */
    static final String SPARE = "ro.lumen.ota.spare";
    /** the order lies beside the package. The init file of the image names this place of it */
    static final String ORDER = "order";
    /** a root side that says nothing for so long is gone, or never came */
    static final long SILENT_MS = 60_000;
    private static final long CANCEL_MS = 55_000, UNDO_MS = 30_000, STEP_MS = 500;

    @Override
    public void listen(Engine.Listener l, boolean on) {}

    @Override
    public int status() {
        switch (Ota.prop(STATE)) {
            case "working": return Ota.UE_DOWNLOADING;
            case "done": return Ota.UE_NEED_REBOOT;
            default: return Ota.UE_IDLE;
        }
    }

    /** It ends before its first table. One that is already behind it ends as done, and the clean-up of a Cancel takes that back (UpdateService). */
    @Override
    public void cancel() {
        Ota.setProp(STOP, "1");
        await(CANCEL_MS, () -> status() != Ota.UE_DOWNLOADING);
    }

    @Override
    public void revertReady() { undone(); }

    /** The root side makes the running version the one that starts. False: it did not say so. */
    private static boolean undone() {
        if (!ask("undo")) return false;
        await(UNDO_MS, () -> !"working".equals(Ota.prop(STATE)) && !Ota.prop(STATE).isEmpty());
        Log.i(Ota.TAG, "the new version is taken back: " + Ota.prop(STATE) + " " + Ota.prop(MESSAGE));
        return "undone".equals(Ota.prop(STATE));
    }

    /** The digest of the package was that of the signed manifest, which names the system in it too. The root side holds what it writes to that. */
    @Override
    public boolean verifyDownload(Store st, File src, UpdateManifest.Pkg p, File meta) { return true; }

    @Override
    public boolean dropsInstall(ServiceHost h) { return h.repeat(ServiceJob.INSTALL); }

    @Override
    public void install(ServiceHost h, Store st, UpdateManifest m, UpdateManifest.Pkg p) {
        Context c = h.context();
        File src = Ota.payload(c, st, p);
        if (!InstallWay.mayInstall(c, st, src)) return;
        try {
            if (st.fromUsb()) src = fromStick(h, st, src, p);
            if (src == null) return;
            WholeFile.write(new File(Ota.dir(c), ORDER), order(src.getPath(), m.buildId, p, Ota.prop(SPARE)).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.w(Ota.TAG, "install not started", e);
            st.setError("err_install_unknown", "");
            return;
        }
        if (!InstallWay.begin(h, st, m, UpdateState.INSTALLING, 0f)) return;
        Ota.setBusy(c, true, "installing");
        h.acquireWake();
        if (!ask("update")) {
            h.complete(-1);
            return;
        }
        Log.i(Ota.TAG, "the root side writes " + p.fileName());
        follow(h, st);
    }

    /** Apps alone see a USB stick at its place, so the package comes to the projector first. Null: the state says why not. */
    private static File fromStick(ServiceHost h, Store st, File src, UpdateManifest.Pkg p) throws IOException {
        Context c = h.context();
        Preflight.Block b = Preflight.downloadSpace(c, p, 0);
        if (b != null) {
            st.setError(b.res, b.arg);
            return null;
        }
        h.progress(c.getString(R.string.inst_title, h.version()), -1);
        File to = Ota.zip(c, p);
        Files.copy(src.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (Trust.sha256(to, -1, h::stopRequested).equals(p.sha256)) return to;
        to.delete();
        if (!h.stopRequested()) st.setError("err_hash", "");
        return null;
    }

    /** what the root side reads: AreaOrder of lumen-areas */
    static String order(String pack, String build, UpdateManifest.Pkg p, String spare) {
        return "package=" + pack + "\nsize=" + p.imageSize + "\nsha256=" + p.imageSha256 + "\nbuild=" + build + "\nspare=" + spare + "\n";
    }

    /** False: a property was refused. Init hears a request only when its property changes. */
    private static boolean ask(String what) {
        return Ota.setProp(STOP, "") && Ota.setProp(STATE, "") && Ota.setProp(WHY, "") && Ota.setProp(PERCENT, "")
                && Ota.setProp(REQUEST, "") && Ota.setProp(REQUEST, what);
    }

    /** Until the root side has ended, or nobody wants to know any more. Its end is told as update_engine tells one. */
    private static void follow(ServiceHost h, Store st) {
        String beat = "";
        long heard = Ota.CLOCK.now();
        while (st.state() == UpdateState.INSTALLING && !h.stopRequested()) {
            switch (Ota.prop(STATE)) {
                case "done":
                    h.complete(Ota.ERR_SUCCESS);
                    return;
                case "failed":
                    Log.w(Ota.TAG, "the root side: " + Ota.prop(MESSAGE));
                    int code = code(Ota.prop(WHY));
                    // the switch was begun and could not be put back. A new try would be refused in that state, so it is taken back here, once
                    boolean open = "half".equals(Ota.prop(WHY)) && !undone();
                    h.complete(code);
                    if (open) st.setError("err_install_half", "");   // nobody may read that the current version keeps working
                    return;
                default:
                    progress(h, st);
            }
            String now = Ota.prop(BEAT);
            if (!now.equals(beat)) {
                beat = now;
                heard = Ota.CLOCK.now();
            } else if (Ota.CLOCK.now() - heard > SILENT_MS) {
                Log.w(Ota.TAG, "the root side says nothing");
                Ota.setProp(STOP, "1");      // should it only be slow: it ends before its first table
                h.complete(-1);
                return;
            }
            h.sleep(STEP_MS);
        }
    }

    /** a word of AreaFailure.Why as the code of update_engine for the same */
    static int code(String why) {
        switch (why) {
            case "room": return Ota.ERR_NOT_ENOUGH_SPACE;
            case "stopped": return Ota.ERR_USER_CANCELED;
            default: return -1;
        }
    }

    private static void progress(ServiceHost h, Store st) {
        String said = Ota.prop(PERCENT);
        if (!said.matches("[0-9]{1,3}")) return;
        int pct = Integer.parseInt(said);
        st.setProgress(pct / 100f);
        h.progress(h.context().getString(R.string.inst_title, h.version()), pct);
    }

    private interface Holds { boolean now(); }

    private static void await(long ms, Holds what) {
        try {
            for (long end = Ota.CLOCK.now() + ms; !what.now() && Ota.CLOCK.now() < end; ) Ota.CLOCK.pause(STEP_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The app was stopped in the middle, or the screen is opened again: the root side went on. Its properties are gone with a restart, and an install with them. */
    @Override
    public void watch(ServiceHost h, Store st) {
        int s = status();
        if (st.state() == UpdateState.INSTALLING) {
            if (s == Ota.UE_IDLE && !"failed".equals(Ota.prop(STATE))) {
                st.clearPending();
                st.setError("err_install_unknown", "");
                Ota.setBusy(h.context(), false, "error");
                return;
            }
            Ota.setBusy(h.context(), true, "installing");
            h.acquireWake();
            follow(h, st);
        } else if (s == Ota.UE_NEED_REBOOT && st.state() != UpdateState.READY && st.state() != UpdateState.AVAILABLE) {
            st.setState(UpdateState.READY);
            Ota.setBusy(h.context(), false, "ready");
        }
    }

    @Override
    public String dryRun(ServiceHost h, Store st, UpdateManifest.Pkg p) {
        Preflight.Block b = Preflight.install(h.context());
        return "verify-only: preflight=" + (b == null ? "ok" : b.res + ":" + b.arg) + " system=" + p.imageSize + " consent=" + st.firmwareConsent() + " (nothing written)";
    }
}
