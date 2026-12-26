// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.net;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.os.HandlerThread;
import android.system.ErrnoException;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

/** A file of a server that a player reads. */
@RunWith(RobolectricTestRunner.class)
public final class ReaderTest {
    /** A player looks at the start of a file and closes it. The blocks behind that were still to be read ahead open no connection that nobody closes. */
    @Test public void afterTheEndNothingIsOpenedAnyMore() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            NetServers.Server s = new NetServers.Server();
            s.host = "127.0.0.1";
            s.port = server.getLocalPort();
            s.login = s.password = "";
            HandlerThread t = new HandlerThread("file");
            t.start();
            NetFilesProvider.Reader r = new NetFilesProvider.Reader(s, "share", "film.mkv", 100, t);
            r.onRelease();
            assertThrows(ErrnoException.class, () -> r.onRead(0, 10, new byte[10]));
            server.setSoTimeout(200);
            assertThrows(SocketTimeoutException.class, server::accept);
            assertThat(server.isClosed()).isFalse();
        }
    }
}
