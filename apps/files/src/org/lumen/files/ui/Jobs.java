// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.files.R;
import org.lumen.files.model.Outcome;
import org.lumen.files.model.Sizes;
import org.lumen.ui.page.Ask;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** The long jobs (copy, move, delete, unpack), one at a time on their own thread, with a card that shows how far they are and has Cancel. */
final class Jobs {
    private static final int PROGRESS_MS = 150;

    /** The work itself, on the thread of the jobs. */
    interface Work {
        End run(BooleanSupplier stop) throws IOException;
    }

    /** How a job ended. */
    static final class End {
        final Outcome outcome;
        /** The row that has the focus afterwards, null for the first one. */
        final String focus;
        /** What is said when it is done, "" for nothing. */
        final String said;

        End(Outcome outcome, String focus, String said) {
            this.outcome = outcome;
            this.focus = focus;
            this.said = said;
        }
    }

    private final Context mContext;
    private final Handler mMain;
    private final Words mWords;
    private final Ask mCard;
    private final Consumer<End> mDone;
    private final ExecutorService mThread = Executors.newSingleThreadExecutor();
    private final AtomicBoolean mStop = new AtomicBoolean();
    private long mShown;
    private boolean mClosed;

    /** {@code done} hears of each end, when the card is gone. */
    Jobs(Context c, Handler main, Words words, Ask card, Consumer<End> done) {
        mContext = c;
        mMain = main;
        mWords = words;
        mCard = card;
        mDone = done;
    }

    void run(int title, Work work) {
        mStop.set(false);
        mShown = 0;
        mCard.progress(mContext.getString(title), mContext.getString(R.string.files_cancel), () -> mStop.set(true));
        mThread.execute(() -> {
            End end;
            try {
                end = work.run(mStop::get);
            } catch (IOException | RuntimeException x) {
                Log.w(FilesActivity.TAG, "job", x);
                end = new End(Outcome.FAILED, null, "");
            }
            final End e = end;
            mMain.post(() -> {
                if (mClosed) return;
                mCard.hide();
                mDone.accept(e);
            });
        });
    }

    /** From the job: {@code done} of {@code total} bytes, now at the file {@code name}. The card shows it some times a second. */
    void progress(long done, long total, String name) {
        long now = SystemClock.uptimeMillis();
        if (now - mShown < PROGRESS_MS && done < total) return;
        mShown = now;
        final int percent = total > 0 ? Sizes.percent(done, total) : -1;
        final String line = total > 0 ? name + "\n" + mContext.getString(R.string.files_of, mWords.size(done), mWords.size(total)) : name;
        mMain.post(() -> {
            if (mCard.busy()) mCard.update(percent, line);
        });
    }

    /** The screen is gone: the job stops and nobody hears of its end. */
    void close() {
        mClosed = true;
        mStop.set(true);
        mThread.shutdownNow();
    }
}
