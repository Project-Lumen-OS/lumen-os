// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.util.DisplayMetrics;
import android.util.Log;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The Photos screensaver's one running job in Home's process (a USB copy), so leaving the setup screen with HOME does
 * not lose it. One job at a time on its own thread; the screen listens (main thread) and reads the state. Also the
 * saved photos ({@link #store}) the screensaver shows.
 */
public final class PhotoJob {
    static final String TAG = "Z9xPhotos";
    /** JPEG quality of a USB photo's saved copy. */
    private static final int JPEG_QUALITY = 90;

    interface Listener {
        void onPhotosChanged();
    }

    private static PhotoJob sJob;

    public static synchronized PhotoJob get(Context c) {
        if (sJob == null) sJob = new PhotoJob(c.getApplicationContext());
        return sJob;
    }

    /** The saved photos of this projector (Home's files/photos). */
    static PhotoStore store(Context c) {
        return new PhotoStore(new File(c.getFilesDir(), "photos"));
    }

    private final Context app;
    private final PhotoStore store;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean cancel = new AtomicBoolean();
    private volatile PhotoView.State state = PhotoView.State.IDLE;
    private volatile int done, total, saved;
    private volatile PhotoView.Failure failure;
    private Thread worker;

    private PhotoJob(Context app) {
        this.app = app;
        store = store(app);
    }

    // ------------------------------------------------------------------ state (main thread reads)
    PhotoView.State state() { return state; }
    int done() { return done; }
    int total() { return total; }
    int saved() { return saved; }
    PhotoView.Failure failure() { return failure; }
    int count() { return store.count(); }

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    private void set(PhotoView.State s) {
        state = s;
        main.post(() -> { for (Listener l : listeners) l.onPhotosChanged(); });
    }

    synchronized boolean running() {
        return worker != null && worker.isAlive();
    }

    // ------------------------------------------------------------------ actions (main thread)
    synchronized void startUsb() {
        if (running()) return;
        begin();
        worker = new Thread(this::usbRun, "z9x-home-photos");
        worker.start();
    }

    private void begin() {
        cancel.set(false);
        done = total = saved = 0;
        failure = null;
    }

    void cancel() {
        cancel.set(true);
        Thread w = worker;
        if (w != null) w.interrupt();
    }

    /** Back to the start screen after a finished run. */
    void reset() {
        if (!running()) set(PhotoView.State.IDLE);
    }

    /** Removes every saved photo. */
    synchronized void removeAll() {
        if (running()) return;
        store.clear();
        Log.i(TAG, "all photos removed");
        set(PhotoView.State.IDLE);
    }

    private void finish(boolean cancelled, PhotoView.Failure f) {
        synchronized (this) {
            worker = null;
        }
        failure = f;
        set(cancelled ? PhotoView.State.IDLE : f != null ? PhotoView.State.FAILED : PhotoView.State.DONE);
    }

    /** The screen's size in real pixels, long side first (the screensaver's photos cover it). */
    private int[] screen() {
        DisplayMetrics dm = app.getResources().getDisplayMetrics();
        return new int[] {Math.max(dm.widthPixels, dm.heightPixels), Math.min(dm.widthPixels, dm.heightPixels)};
    }

    // ------------------------------------------------------------------ USB stick (and the projector's own storage)
    private void usbRun() {
        PhotoView.Failure f = null;
        try {
            if (!store.room()) {
                f = PhotoView.Failure.FULL;
            } else {
                set(PhotoView.State.SAVING);
                List<UsbPick.Found> all = new ArrayList<>();
                for (File root : drives()) walk(root, 0, all);
                List<UsbPick.Found> fresh = new ArrayList<>();
                for (UsbPick.Found x : all) if (!store.has(UsbPick.SOURCE, UsbPick.id(x))) fresh.add(x);
                List<UsbPick.Found> pick = UsbPick.choose(fresh, store.roomLeft());
                total = pick.size();
                Log.i(TAG, "usb: " + all.size() + " files looked at, " + total + " new photos");
                if (total == 0 && UsbPick.choose(all, Integer.MAX_VALUE).isEmpty()) f = PhotoView.Failure.NO_USB_PHOTOS;
                int[] scr = screen();
                for (int i = 0; i < pick.size() && !cancel.get(); i++) {
                    UsbPick.Found x = pick.get(i);
                    try {
                        byte[] jpg = copy(new File(x.path), scr);
                        if (store.save(UsbPick.SOURCE, UsbPick.id(x), x.modified, new ByteArrayInputStream(jpg)) != null) saved++;
                    } catch (Throwable t) {
                        Log.w(TAG, "usb: " + x.path + ": " + t);
                        if (!store.room()) break;
                    }
                    done = i + 1;
                    set(PhotoView.State.SAVING);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "usb: " + t);
            f = PhotoView.Failure.FAILED;
        }
        Log.i(TAG, "usb photos: saved " + saved + ", kept " + store.count());
        finish(cancel.get(), f);
    }

    /** Every mounted drive: USB sticks and cards, and the projector's own storage. */
    private List<File> drives() {
        List<File> out = new ArrayList<>();
        StorageManager sm = app.getSystemService(StorageManager.class);
        if (sm == null) return out;
        for (StorageVolume v : sm.getStorageVolumes()) {
            File d = v.getDirectory();
            if (d != null && Environment.MEDIA_MOUNTED.equals(v.getState()) && d.canRead()) out.add(d);
        }
        return out;
    }

    private void walk(File dir, int depth, List<UsbPick.Found> out) {
        if (depth > UsbPick.DEPTH || out.size() >= UsbPick.FILES || cancel.get()) return;
        File[] l = dir.listFiles();
        if (l == null) return;
        for (File f : l) {
            if (out.size() >= UsbPick.FILES) return;
            if (f.isDirectory()) {
                if (!UsbPick.skipDir(f.getName())) walk(f, depth + 1, out);
            } else if (UsbPick.image(f.getName())) {
                out.add(new UsbPick.Found(f.getAbsolutePath(), f.length(), f.lastModified()));
            }
        }
    }

    /** A USB photo as a JPEG just big enough for the screensaver, turned upright (ImageDecoder reads the EXIF turn). */
    private static byte[] copy(File f, int[] scr) throws IOException {
        Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (dec, info, src) -> {
            int[] sz = PhotoSize.cover(info.getSize().getWidth(), info.getSize().getHeight(), scr[0], scr[1], KenBurns.ZOOM);
            dec.setTargetSize(sz[0], sz[1]);
            dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            if (!b.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, o)) throw new IOException("jpeg");
            return o.toByteArray();
        } finally {
            b.recycle();
        }
    }
}
