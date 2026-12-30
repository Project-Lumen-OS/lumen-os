// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;

/** One download of the Google services package with its own end. A screen that is gone, or that has begun another one, calls {@link #end} and never hears of this one again. */
final class GoogleDownload extends Thread implements Fetch.Progress {
    interface Screen {
        void at(long done, long total);

        /** null = the package is there, else what {@link Fetch#get} says */
        void ended(String why);
    }

    private static final long EVERY_MS = 300;

    private final Context c;
    private final Google.Zip zip;
    private final Handler h;
    private final Screen screen;
    private volatile boolean cancelled;
    private long last;

    GoogleDownload(Context c, Google.Zip zip, Handler h, Screen screen) {
        super("google-download");
        this.c = c.getApplicationContext();
        this.zip = zip;
        this.h = h;
        this.screen = screen;
        Fetch.noContact = () -> org.lumen.privacy.NoContact.on(this.c);
    }

    /** It ends at its next step and says nothing more to the screen. */
    void end() { cancelled = true; }

    @Override public void run() {
        String why = Fetch.get(zip, c.getFilesDir(), this);
        h.post(() -> { if (!cancelled) screen.ended(why); });
    }

    @Override public void at(long done, long total) {
        long now = SystemClock.uptimeMillis();
        if (now - last < EVERY_MS) return;
        last = now;
        h.post(() -> { if (!cancelled) screen.at(done, total); });
    }

    @Override public boolean cancelled() { return cancelled; }
}
