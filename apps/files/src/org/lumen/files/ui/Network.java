// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.os.Handler;

import org.lumen.files.data.DlnaFinder;
import org.lumen.files.data.SmbFinder;
import org.lumen.files.model.Upnp;
import org.lumen.files.net.NetServers;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;

/** The servers there are: those that the user has saved, those that announce themselves, and the media servers that answer a search. */
final class Network {
    private static final int DLNA_MS = 3000;

    private final Context mContext;
    private final Handler mMain;
    private final ExecutorService mIo;
    private final Runnable mChanged;
    private final SmbFinder mFinder;
    private List<Upnp.Device> mMedia = new ArrayList<>();
    private boolean mSearching;

    /** {@code changed}: a server was found, or the search is over. */
    Network(Context c, Handler main, ExecutorService io, Runnable changed) {
        mContext = c;
        mMain = main;
        mIo = io;
        mChanged = changed;
        mFinder = new SmbFinder(c, f -> changed.run());
    }

    void find() {
        mFinder.start();
        if (mSearching) return;
        mSearching = true;
        final Context app = mContext.getApplicationContext();
        mIo.execute(() -> {
            List<Upnp.Device> d = DlnaFinder.find(app, DLNA_MS);
            mMain.post(() -> {
                mSearching = false;
                mMedia = d;
                mChanged.run();
            });
        });
    }

    void stop() {
        mFinder.stop();
    }

    boolean searching() {
        return mSearching;
    }

    List<NetServers.Server> saved() {
        return NetServers.all(mContext);
    }

    /** Announced servers that are not saved. */
    List<SmbFinder.Found> found(List<NetServers.Server> saved) {
        List<SmbFinder.Found> out = mFinder.found();
        out.removeIf(f -> saved.stream().anyMatch(s -> s.host.equalsIgnoreCase(f.host)));
        return out;
    }

    List<Upnp.Device> media() {
        return mMedia;
    }
}
