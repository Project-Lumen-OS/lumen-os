// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The pictures of the modules (catalog format 3) by their sha256: in memory, as files, and from the server on a thread of their own, so a download of an app never holds them. */
final class StoreArt {
    private final Context app;
    private final Runnable arrived;
    private final ExecutorService work = Executors.newSingleThreadExecutor(r -> new Thread(r, "store-art"));
    private final Map<String, Bitmap> pictures = new ConcurrentHashMap<>();
    private final Set<String> asked = ConcurrentHashMap.newKeySet();

    /** {@code arrived}: on the thread of this class, a picture that was asked for is there. */
    StoreArt(Context app, Runnable arrived) { this.app = app; this.arrived = arrived; }

    /**
     * The checked picture of {@code a}: from memory, else fetched once in the background (kept in files/art by sha256)
     * and {@code arrived} runs when it is there; null meanwhile, when none is named, or when it failed its check.
     */
    Bitmap get(Catalog.Art a) {
        if (a == null) return null;
        Bitmap b = pictures.get(a.sha256);
        if (b == null && asked.add(a.sha256)) work.execute(() -> load(a));
        return b;
    }

    private File file(String sha256) {
        return new File(new File(app.getFilesDir(), "art"), sha256 + ".png");
    }

    private void load(Catalog.Art a) {
        File f = file(a.sha256);
        try {
            byte[] data = f.isFile() ? Files.readAllBytes(f.toPath()) : null;
            if (data == null || a.problem(data) != null) {    // not kept yet (or the copy went bad): from the server
                data = StoreNet.fetch(a.url, (int) a.size);
                String why = a.problem(data);
                if (why != null) {
                    Log.w(Engine.TAG, "art " + a.url + " refused: " + why);
                    return;
                }
                Files.createDirectories(f.getParentFile().toPath());
                Files.write(f.toPath(), data);
            }
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (b == null) {
                Log.w(Engine.TAG, "art " + a.url + ": not a picture");
                return;
            }
            pictures.put(a.sha256, b);
            arrived.run();
        } catch (IOException e) {
            Log.w(Engine.TAG, "art " + a.url + ": " + e);
            asked.remove(a.sha256);                        // offline now: asked again when a screen shows it
        }
    }

    /** Drops the kept art files the catalog no longer names. */
    void prune(Catalog c) {
        Set<String> named = new HashSet<>();
        for (Catalog.Module m : c.modules) for (Catalog.Build b : m.builds) if (b.art != null) named.add(b.art.sha256 + ".png");
        File[] kept = new File(app.getFilesDir(), "art").listFiles();
        if (kept == null) return;
        for (File f : kept) if (!named.contains(f.getName()) && !f.delete()) Log.w(Engine.TAG, "art copy " + f + " stays");
    }
}
