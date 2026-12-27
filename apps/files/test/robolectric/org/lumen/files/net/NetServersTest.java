// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.net;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.files.net.NetServers.Kept;
import org.lumen.testkit.FakeKeystore;
import org.lumen.testkit.PrefsDisk;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

/** The saved servers: whoever saves one hears what the next start of Files will know of it. */
@RunWith(RobolectricTestRunner.class)
public final class NetServersTest {
    private static final String KEY = "lumen_files_net_pw";

    private final Application app = RuntimeEnvironment.getApplication();

    @Before public void keys() {
        FakeKeystore.install();
        forgetSession();
    }

    @After public void close() {
        FakeKeystore.remove();
        forgetSession();
    }

    private static void forgetSession() { ((Map<?, ?>) ReflectionHelpers.getStaticField(NetServers.class, "sSession")).clear(); }

    private static void startAnew() {
        PrefsDisk.powerCut();
        forgetSession();
    }

    private static NetServers.Server server(String id, String password) {
        NetServers.Server s = NetServers.create();
        s.id = id;
        s.host = id + ".local";
        s.password = password;
        return s;
    }

    private String password(String id) { return NetServers.get(app, id).password; }

    @Test public void aSavedServerIsThereAfterAPowerCut() {
        assertThat(NetServers.save(app, server("nas", "secret"))).isEqualTo(Kept.ALL);
        assertThat(NetServers.save(app, server("guest", ""))).isEqualTo(Kept.ALL);
        startAnew();
        assertThat(password("nas")).isEqualTo("secret");
        assertThat(password("guest")).isEmpty();
        assertThat(NetServers.delete(app, "nas")).isTrue();
        startAnew();
        assertThat(NetServers.get(app, "nas")).isNull();
        assertThat(NetServers.all(app)).hasSize(1);
    }

    @Test public void aPasswordThatNothingSealsIsSaidAndKnownUntilTheEnd() {
        FakeKeystore.refuses = true;
        assertThat(NetServers.save(app, server("nas", "secret"))).isEqualTo(Kept.NO_PASSWORD);
        assertThat(password("nas")).isEqualTo("secret");
        assertThat(NetServers.save(app, server("guest", ""))).isEqualTo(Kept.ALL);     // it has none that could be lost
        assertThat(password("nas")).isEqualTo("secret");
        FakeKeystore.refuses = false;
        NetServers.save(app, server("pc", "other"));                                   // the next change of the list seals it too
        startAnew();
        assertThat(password("nas")).isEqualTo("secret");
        FakeKeystore.refuses = true;
        NetServers.save(app, server("late", "x"));
        startAnew();
        assertThat(password("late")).isNull();
    }

    @Test public void aDiskThatRefusesIsSaid() throws Exception {
        NetServers.save(app, server("nas", "secret"));
        PrefsDisk disk = new PrefsDisk(app).refuses();
        assertThat(NetServers.save(app, server("pc", "other"))).isEqualTo(Kept.NOTHING);
        assertThat(password("pc")).isEqualTo("other");
        assertThat(NetServers.delete(app, "nas")).isFalse();
        disk.accepts();
        startAnew();
        assertThat(password("nas")).isEqualTo("secret");
        assertThat(NetServers.get(app, "pc")).isNull();
    }

    /** The key service does not answer for a moment, and just then another server is saved. The password that nobody can read stays sealed. */
    @Test public void aPasswordThatCannotBeReadNowIsNotLost() {
        NetServers.save(app, server("nas", "secret"));
        FakeKeystore.refuses = true;
        startAnew();
        assertThat(password("nas")).isNull();
        NetServers.save(app, server("guest", ""));
        NetServers.delete(app, "guest");
        FakeKeystore.refuses = false;
        startAnew();
        assertThat(password("nas")).isEqualTo("secret");
    }

    /** The key is gone for good. The user types the password again, and that one counts. */
    @Test public void aNewPasswordTakesThePlaceOfOneThatNobodyCanRead() {
        NetServers.save(app, server("nas", "secret"));
        FakeKeystore.lose(KEY);
        startAnew();
        assertThat(password("nas")).isNull();
        NetServers.Server s = NetServers.get(app, "nas").copy();
        s.password = "typed";
        assertThat(NetServers.save(app, s)).isEqualTo(Kept.ALL);
        startAnew();
        assertThat(password("nas")).isEqualTo("typed");
    }

    /** What cannot be read is put aside and not thrown away, and new servers can be saved. */
    @Test public void aBrokenListIsPutAside() {
        SharedPreferences p = app.getSharedPreferences("net_servers", Context.MODE_PRIVATE);
        p.edit().putString("servers", "[{\"id\":\"nas\"").commit();
        assertThat(NetServers.all(app)).isEmpty();
        assertThat(NetServers.save(app, server("pc", "other"))).isEqualTo(Kept.ALL);
        startAnew();
        assertThat(password("pc")).isEqualTo("other");
        assertThat(app.getSharedPreferences("net_servers", Context.MODE_PRIVATE).getString("servers_unreadable", "")).isEqualTo("[{\"id\":\"nas\"");
    }
}
