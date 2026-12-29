// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.os.UpdateEngine;
import android.os.UpdateEngineCallback;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwSet;
import org.lumen.remote.keys.UpdateHold;
import org.lumen.testkit.AppProcess;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/**
 * The projector around the updater: the facts of its image, its boot gate, its update_engine and the releases it reads.
 * The updater itself is the real one, with its service, its store and its downloads. It is an HB, or a projector whose
 * update_engine copies every partition by itself, which the HB does not.
 */
final class Projector implements AutoCloseable {
    static final String HB = "G0130", COPIES_ALL = "G0082";
    static final String STABLE = "update-hb-nogms.json", BETA = "update-hb-test.json";
    private static final AppProcess PROCESS = new AppProcess(Engine.class, Store.class, Http.class, Ota.class, Newest.class,
            IdleInstall.class, UpdaterActivity.class);
    private static Projector now;

    final Application app = RuntimeEnvironment.getApplication();
    final FakeGitHub github = new FakeGitHub();
    final String model;
    /** What update_engine was asked for, in the order of the calls. */
    final List<String> engine = Collections.synchronizedList(new ArrayList<>());
    /** The boot gate's answer to the request for the last copy, and what it saw while it copied. */
    volatile String copyAnswer = "ok";
    final List<String> copies = Collections.synchronizedList(new ArrayList<>());
    /** update_engine does not know the signature of these metadata files. */
    final Set<String> unsigned = Collections.synchronizedSet(new TreeSet<>());
    /** While it is there, update_engine's cancel waits for it, as it does while it writes. */
    volatile CountDownLatch cancelHeld;
    volatile Thread cancelledOn;
    /** Its cancel comes back before it has told the end of the install; the test says when it tells it ({@link #ends}). */
    volatile boolean endsAfterCancel;
    /** Runs once in the middle of what the updater does with the end of an install, on update_engine's thread. */
    volatile Runnable whileItEnds;
    private volatile int status = Ota.UE_IDLE;
    private volatile UpdateEngineCallback callback;
    private volatile Handler handler;
    private volatile boolean open = true;
    private final Thread clock;
    private UpdateService service;

    Projector(String model) throws IOException {
        this.model = model;
        now = this;
        FwModel m = FwModel.of(model);
        set("ro.lumen.ota.device", "hb");
        set("ro.lumen.ota.manifest_url", github.release() + STABLE);
        runs("1.0.10");
        set("ro.boot.xgimi.modelname", model);
        set("ro.boot.slot_suffix", "_a");
        set("sys.lumen.vbmeta_other.flags", "2");
        set("ro.virtual_ab.enabled", "true");
        set("ro.virtual_ab.compression.enabled", "false");
        set("ro.vendor.build.ab_ota_partitions", "");
        set("ro.product.ab_ota_partitions", FwSet.updateList(m));
        set(Finish.LIST, FwSet.lastList(m));
        set("sys.lumen.ota", "none");
        set(Preflight.REQUEST, "");
        set(UpdateHold.PROP, "");
        set("ro.gsid.image_running", "");
        set(ViaAreas.SPARE, "");
        // Android's clock stands still in a test; the threads of the updater wait by it
        clock = new Thread(() -> {
            while (open) {
                ShadowSystemClock.advanceBy(Duration.ofMillis(500));
                pause(5);
            }
        }, "clock");
        clock.setDaemon(true);
        clock.start();
    }

    /** The version that runs. */
    void runs(String version) {
        set("ro.lumen.version", version);
        set("ro.lumen.version_code", String.valueOf(VersionScheme.O1.code(version)));
        set("ro.lumen.build_id", "lumen-" + version);
    }

    static void set(String key, String value) { ShadowSystemProperties.override(key, value); }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A release of the edition that this projector reads, not published yet. */
    FakeGitHub.Release release(String version, String from) { return github.release("hb", STABLE, version, from); }

    Store store() { return Store.get(app); }

    /** The files of the update that are on the projector. */
    Set<String> files() {
        String[] f = Ota.dir(app).list();
        return new TreeSet<>(Arrays.asList(f == null ? new String[0] : f));
    }

    // ------------------------------------------------------------------ the service
    /** Everything that asked for the service so far reaches it. */
    void deliver() {
        for (Intent i; (i = shadowOf(app).getNextStartedService()) != null; ) {
            if (service == null || shadowOf(service).isStoppedBySelf()) service = Robolectric.buildService(UpdateService.class).create().get();
            service.onStartCommand(i, 0, 1);
        }
    }

    void ask(String action, boolean thenInstall) {
        UpdateService.start(app, action, thenInstall);
        deliver();
    }

    /** From now on a job waits without end for the one before it, so that one that does not come back is seen. */
    void nobodyIsLeftBehind() { ReflectionHelpers.setField(ReflectionHelpers.getField(service, "jobs"), "joinMs", Long.MAX_VALUE / 2_000_000); }

    /** The service has done its work and is gone. */
    boolean idle() { return service == null || shadowOf(service).isStoppedBySelf(); }

    void until(String what, BooleanSupplier there) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!there.getAsBoolean()) {
            if (System.nanoTime() > end) {
                throw new AssertionError(what + ": not after 60 s. State " + store().state() + " " + store().errorRes() + ", update_engine " + engine
                        + ", asked for " + github.asked);
            }
            pause(5);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    /** The same for a thread of update_engine, which has no say over the main thread. */
    static void holdUntil(BooleanSupplier there) {
        for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60); !there.getAsBoolean() && System.nanoTime() < end; ) pause(1);
    }

    /** {@code ms} go by, and the main thread does what is due. */
    static void pass(long ms) {
        for (long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(ms); System.nanoTime() < end; pause(5)) shadowOf(Looper.getMainLooper()).idle();
    }

    void until(UpdateState s) { until(s.name(), () -> store().state() == s); }

    /** The app is stopped and started again: only what it stored is left. */
    void restartApp() {
        stopService();
        callback = null;
        PROCESS.end();
    }

    private void stopService() {
        if (service == null) return;
        service.onStartCommand(new Intent(UpdateService.ACTION_PAUSE), 0, 1);     // a worker that still waits ends
        JobRunner jobs = ReflectionHelpers.getField(service, "jobs");
        until("the end of the worker", () -> !jobs.busy());
        service = null;
    }

    @Override
    public void close() {
        stopService();
        open = false;
        github.close();
        Ota.deleteFiles(app);
        app.createDeviceProtectedStorageContext().getSharedPreferences("ota", 0).edit().clear().commit();
        try {
            clock.join();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        PROCESS.end();
        now = null;
    }

    // ------------------------------------------------------------------ update_engine
    boolean applying() { return status == Ota.UE_DOWNLOADING; }

    /** The published package whose payload lies where update_engine was told to read. */
    private String packageAt(AssetFileDescriptor file) {
        byte[] start = new byte[FakeGitHub.Release.METADATA];
        try (FileInputStream in = new FileInputStream(file.getFileDescriptor())) {
            in.skipNBytes(file.getStartOffset());
            in.readNBytes(start, 0, start.length);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return github.packageWith(start);
    }

    /** How often it was asked to write a package. */
    int applied() {
        int n = 0;
        synchronized (engine) {
            for (String s : engine) if (s.startsWith("apply ")) n++;
        }
        return n;
    }

    /** A USB stick with {@code files} of the release. */
    void stick(String... files) throws IOException {
        File root = java.nio.file.Files.createTempDirectory("stick").toFile();
        for (String f : files) java.nio.file.Files.write(new File(root, f).toPath(), github.get(f));
        org.robolectric.shadows.ShadowStorageManager drives = shadowOf(app.getSystemService(android.os.storage.StorageManager.class));
        drives.resetStorageVolumeList();
        drives.addStorageVolume(new org.robolectric.shadows.StorageVolumeBuilder("stick", root, "Stick", android.os.Process.myUserHandle(),
                android.os.Environment.MEDIA_MOUNTED).setIsRemovable(true).build());
    }

    void waitForInstall(int times) { until("install " + times, () -> applied() == times && applying()); }

    /** It ends what it does with {@code code}. */
    void ends(int code) {
        status = code == Ota.ERR_SUCCESS ? Ota.UE_NEED_REBOOT : Ota.UE_IDLE;
        report();
        UpdateEngineCallback c = callback;
        handler.post(() -> c.onPayloadApplicationComplete(code));
    }

    /** It dies in the middle of its work, and what it said last, also of an end, is heard after that. Init starts another one, which knows nothing of it. */
    void engineDies() {
        UpdateEngineCallback last = callback;
        status = Ota.UE_IDLE;
        callback = null;
        synchronized (Engine.get()) {                       // nobody asks the new one before the last word of the old one is there
            Engine.get().died();
            last.onStatusUpdate(Ota.UE_DOWNLOADING, 0.5f);
            last.onPayloadApplicationComplete(Ota.ERR_SUCCESS);
        }
    }

    /** What it has said so far has reached the updater. */
    void heard() {
        CountDownLatch told = new CountDownLatch(1);
        handler.post(told::countDown);
        try {
            if (!told.await(60, TimeUnit.SECONDS)) throw new AssertionError("the updater still works on what update_engine said");
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    void reports(int newStatus) {
        status = newStatus;
        report();
    }

    private void report() {
        UpdateEngineCallback c = callback;
        int s = status;
        if (c != null) handler.post(() -> c.onStatusUpdate(s, 0.5f));
    }

    @Implements(UpdateEngine.class)
    public static final class Update {
        @Implementation
        protected void __constructor__() { }

        @Implementation
        protected boolean bind(UpdateEngineCallback c, Handler h) {
            now.callback = c;
            now.handler = h;
            now.report();
            return true;
        }

        @Implementation
        protected boolean verifyPayloadMetadata(String file) { return !now.unsigned.contains(new File(file).getName()); }

        @Implementation
        protected UpdateEngine.AllocateSpaceResult allocateSpace(String file, String[] headers) {
            return ReflectionHelpers.callConstructor(UpdateEngine.AllocateSpaceResult.class);
        }

        @Implementation
        protected void applyPayload(AssetFileDescriptor file, String[] headers) {
            now.engine.add("apply " + now.packageAt(file) + " " + headers[headers.length - 1]);
            now.reports(Ota.UE_DOWNLOADING);
        }

        @Implementation
        protected void setShouldSwitchSlotOnReboot(String file) {
            now.engine.add("switch");
            now.ends(Ota.ERR_SUCCESS);
        }

        @Implementation
        protected void resetShouldSwitchSlotOnReboot() { now.engine.add("do not switch"); }

        @Implementation
        protected void resetStatus() {
            now.engine.add("reset");
            now.status = Ota.UE_IDLE;
        }

        @Implementation
        protected void cancel() {
            Projector p = now;
            p.cancelledOn = Thread.currentThread();
            CountDownLatch held = p.cancelHeld;
            try {
                if (held != null) held.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            p.engine.add("cancel");
            if (p.status == Ota.UE_NEED_REBOOT || p.endsAfterCancel) return;
            p.ends(Ota.ERR_USER_CANCELED);
            p.heard();
        }
    }

    // ------------------------------------------------------------------ the image: init with its boot gate, two files
    @Implements(value = SystemProperties.class, isInAndroidSdk = false)
    public static final class Init extends ShadowSystemProperties {
        @Implementation
        protected static void native_set(String key, String value) {
            ShadowSystemProperties.native_set(key, value);
            if (now != null && Preflight.REQUEST.equals(key)) now.gate(value);
        }

        /** Whether the image has a last copy is asked in the middle of the end of an install. */
        @Implementation
        protected static String native_get(String key, String def) {
            Runnable r = now == null ? null : now.whileItEnds;
            if (r != null && Finish.LIST.equals(key) && Thread.currentThread() == now.handler.getLooper().getThread()) {
                now.whileItEnds = null;
                r.run();
            }
            return ShadowSystemProperties.native_get(key, def);
        }
    }

    private void gate(String request) {
        if ("probe".equals(request)) {
            set("sys.lumen.ota.marked", "1");
            set("sys.lumen.ota.merge", "none");
            set("sys.lumen.ota.active", "_a");
            set(Preflight.HAL, "ok");
        } else if (Finish.REQUEST_VALUE.equals(request)) {
            for (int i = 0; i < 1000 && notices().isEmpty(); i++) pause(5);
            copies.add("notice " + notices().size() + ", remote held " + UpdateHold.active() + ", slot switched " + engine.contains("switch"));
            set(Finish.ANSWER, copyAnswer);
        }
    }

    /** The windows over everything else: the notice of the last copy. */
    static List<View> notices() {
        List<View> out = new ArrayList<>();
        for (Object v : new ArrayList<>((List<?>) ReflectionHelpers.getField(WindowManagerGlobal.getInstance(), "mViews"))) {
            WindowManager.LayoutParams p = (WindowManager.LayoutParams) ((View) v).getLayoutParams();
            if ("LumenUpdateFinishing".contentEquals(p.getTitle())) out.add((View) v);
        }
        return out;
    }

    @Implements(value = Preflight.class, isInAndroidSdk = false)
    public static final class Image {
        @Implementation
        protected static String buildList(File buildProp) { return FwSet.updateList(FwModel.of(now.model)); }
    }

    @Implements(value = Trust.class, isInAndroidSdk = false)
    public static final class Certificates {
        @Implementation
        protected static List<X509Certificate> otaCerts(String file) { return List.of(FakeGitHub.CERTIFICATE); }
    }
}
