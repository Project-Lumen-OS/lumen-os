// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.ui;

import android.content.Context;
import android.os.Handler;

import org.lumen.files.data.DlnaFinder;
import org.lumen.files.data.SmbFinder;
import org.lumen.files.model.Upnp;
import org.lumen.files.net.NetServers;
import org.lumen.files.net.Smb2;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The servers there are: those that the user has saved, those that announce themselves, and the media servers that answer a search. */
final class Network {
    private static final int DLNA_MS = 3000;

    private final Context mContext;
    private final Runnable mChanged;
    private final Errand mSearch, mConnect;
    private final SmbFinder mFinder;
    private List<Upnp.Device> mMedia = new ArrayList<>();

    /** {@code changed}: a server was found, or the search is over. */
    Network(Context c, Handler main, Runnable changed) {
        mContext = c;
        mChanged = changed;
        mSearch = new Errand(main);
        mConnect = new Errand(main);
        mFinder = new SmbFinder(c, f -> changed.run());
    }

    void find() {
        mFinder.start();
        if (mSearch.busy()) return;
        final Context app = mContext.getApplicationContext();
        mSearch.run(stop -> DlnaFinder.find(app, DLNA_MS), d -> {
            mMedia = d;
            mChanged.run();
        });
    }

    /** Whether {@code s} answers to its login: {@code then} hears what is wrong, null for nothing. {@link #forget} ends it. */
    void connect(NetServers.Server s, Consumer<IOException> then) {
        mConnect.run(stop -> {
            try (Smb2 conn = Smb2.connect(s.host, s.port, s.login, s.password)) {
                if (!s.share.isEmpty()) conn.treeConnect(s.share);
                return null;
            } catch (IOException x) {
                return x;
            }
        }, then);
    }

    /** The user has gone away from the server that is being asked. */
    void forget() {
        mConnect.drop();
    }

    /** The screen is gone. */
    void close() {
        mSearch.drop();
        mConnect.drop();
    }

    void stop() {
        mFinder.stop();
    }

    boolean searching() {
        return mSearch.busy();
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
