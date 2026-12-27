// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.files.data;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.files.net.NetServers;
import org.lumen.testkit.FakeKeystore;
import org.lumen.testkit.PrefsDisk;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.util.ReflectionHelpers;

/**
 * The servers of Home's former panel on their way to Files: whatever refuses, breaks or ends in between, Home keeps them until every one of
 * them lies on the disk of Files with its password, and what the user has done with them in Files meanwhile stays.
 */
@RunWith(RobolectricTestRunner.class)
public final class ServersMoveTest {
    /** Home: the servers it has, and what it is asked. */
    public static final class Home extends ContentProvider {
        /** Id, then name, host, login, password, share. A password of null: Home has none. */
        final Map<String, String[]> servers = new LinkedHashMap<>();
        final List<String> locked = new ArrayList<>(), calls = new ArrayList<>();
        /** It answers without a list; not with all of it; breaks; does not get rid of them; the power goes when it has. */
        boolean says = true, whole = true, breaks, stuck, cut;

        @Override public boolean onCreate() { return true; }

        @Override public Bundle call(String method, String arg, Bundle extras) {
            calls.add(method);
            if (breaks) throw new IllegalStateException("Home breaks");
            Bundle b = new Bundle();
            if (ServersMove.TAKEN.equals(method)) {
                assertThat(Arrays.asList(extras.getStringArray("id"))).containsExactlyElementsIn(servers.keySet()).inOrder();
                if (!stuck) servers.clear();
                b.putBoolean(ServersMove.OK, !stuck);
                if (cut) throw new IllegalStateException("no power");
                return b;
            }
            if (!says) return b;
            for (int i = 0; i < ServersMove.KEYS.length; i++) {
                int n = i;
                b.putStringArray(ServersMove.KEYS[i], servers.entrySet().stream()
                        .map(e -> n == 0 ? e.getKey() : n == 4 && locked.contains(e.getKey()) ? null : e.getValue()[n - 1]).toArray(String[]::new));
            }
            int[] ports = new int[servers.size()];
            Arrays.fill(ports, 445);
            b.putIntArray(ServersMove.PORT, ports);
            boolean[] no = new boolean[servers.size()];
            int i = 0;
            for (String id : servers.keySet()) no[i++] = locked.contains(id);
            b.putBooleanArray(ServersMove.LOCKED, no);
            b.putBoolean(ServersMove.WHOLE, whole);
            return b;
        }

        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
        @Override public String getType(Uri u) { return null; }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private Home home;

    @Before public void twoServersInHome() {
        FakeKeystore.install();
        forgetSession();
        home = Robolectric.setupContentProvider(Home.class, ServersMove.AUTHORITY);
        ShadowContentResolver.registerProviderInternal(ServersMove.AUTHORITY, home);
        home.servers.put("nas", new String[] {"Basement", "192.0.2.5", "anna", "secret", "films"});
        home.servers.put("pc", new String[] {"", "pc.local", "", "", ""});
    }

    @After public void close() {
        FakeKeystore.remove();
        forgetSession();
    }

    private static void forgetSession() { ((Map<?, ?>) ReflectionHelpers.getStaticField(NetServers.class, "sSession")).clear(); }

    private void start() { ServersMove.once(app); }

    /** The power goes, and Files is opened again. */
    private void startAnew() {
        PrefsDisk.powerCut();
        forgetSession();
        start();
    }

    /** What Files has: "id host login password share", a password that it does not know as null. */
    private List<String> here() {
        return NetServers.all(app).stream().map(s -> s.id + " " + s.host + " " + s.login + " " + s.password + " " + s.share).collect(Collectors.toList());
    }

    /** The same after a power cut. */
    private List<String> onDisk() {
        PrefsDisk.powerCut();
        forgetSession();
        return here();
    }

    private static final String NAS = "nas 192.0.2.5 anna secret films", PC = "pc pc.local   ";

    private boolean over() { return app.getSharedPreferences("files", Context.MODE_PRIVATE).getBoolean("servers_taken", false); }

    @Test public void allOfThemMoveAndHomeForgetsThem() {
        start();
        assertThat(home.servers).isEmpty();
        assertThat(onDisk()).containsExactly(NAS, PC).inOrder();
        assertThat(over()).isTrue();
        assertThat(NetServers.all(app).get(0).name).isEqualTo("Basement");
        startAnew();
        assertThat(home.calls).containsExactly("take", "taken").inOrder();
    }

    @Test public void thePasswordIsNotOnTheDiskInClear() {
        start();
        String text = app.getSharedPreferences("net_servers", Context.MODE_PRIVATE).getString("servers", "");
        assertThat(text).contains("192.0.2.5");
        assertThat(text).doesNotContain("secret");
    }

    /** No list, an exception and a Home that is not there are no empty list: Files asks again. */
    @Test public void noAnswerIsNoEnd() {
        home.says = false;
        start();
        assertThat(home.calls).containsExactly("take");
        assertThat(over()).isFalse();
        home.says = true;
        home.breaks = true;
        startAnew();
        assertThat(over()).isFalse();
        home.breaks = false;
        startAnew();
        assertThat(home.servers).isEmpty();
        assertThat(here()).containsExactly(NAS, PC).inOrder();
    }

    @Test public void anEmptyListIsTheEnd() {
        home.servers.clear();
        start();
        assertThat(over()).isTrue();
        assertThat(here()).isEmpty();
        startAnew();
        assertThat(home.calls).containsExactly("take", "taken").inOrder();
    }

    /** One entry of Home's list is broken: the others can be used at once, and Home keeps everything. */
    @Test public void aBrokenListComesAsFarAsItCanBeRead() {
        home.whole = false;
        start();
        assertThat(here()).containsExactly(NAS, PC).inOrder();
        assertThat(home.calls).containsExactly("take");
        assertThat(home.servers).hasSize(2);
        startAnew();
        assertThat(here()).containsExactly(NAS, PC).inOrder();
        assertThat(over()).isFalse();
    }

    @Test public void aDiskThatRefusesLeavesThemInHome() throws Exception {
        PrefsDisk disk = new PrefsDisk(app).refuses();
        start();
        assertThat(home.calls).containsExactly("take");
        disk.accepts();
        assertThat(onDisk()).isEmpty();
        startAnew();
        assertThat(home.servers).isEmpty();
        assertThat(onDisk()).containsExactly(NAS, PC).inOrder();
    }

    /** Nothing seals the password: the server can be used until Files ends, Home keeps the password, and the next start brings it again. */
    @Test public void aKeystoreThatRefusesLeavesThemInHome() {
        FakeKeystore.refuses = true;
        start();
        assertThat(here()).containsExactly(NAS, PC).inOrder();
        assertThat(home.calls).containsExactly("take");
        assertThat(onDisk()).containsExactly(NAS.replace("secret", "null"), PC).inOrder();
        startAnew();
        assertThat(here()).containsExactly(NAS, PC).inOrder();
        assertThat(home.servers).hasSize(2);
        FakeKeystore.refuses = false;
        startAnew();
        assertThat(home.servers).isEmpty();
        assertThat(onDisk()).containsExactly(NAS, PC).inOrder();
    }

    /** Home has a password that it cannot read: the server is there, Home keeps its own, and it is over once the user has typed the password. */
    @Test public void aPasswordThatHomeCannotReadIsNotDropped() {
        home.locked.add("nas");
        start();
        assertThat(here()).containsExactly(NAS.replace("secret", "null"), PC).inOrder();
        assertThat(home.servers).hasSize(2);
        startAnew();
        assertThat(here()).hasSize(2);
        assertThat(home.servers).hasSize(2);
        NetServers.Server typed = NetServers.get(app, "nas").copy();
        typed.password = "secret";
        assertThat(NetServers.save(app, typed)).isEqualTo(NetServers.Kept.ALL);
        startAnew();
        assertThat(home.servers).isEmpty();
        assertThat(onDisk()).containsExactly(NAS, PC).inOrder();
    }

    /** The power goes when Files has them and Home does not know it, then when Home has forgotten them and Files does not know it. */
    @Test public void aPowerCutAtEachStep() {
        home.stuck = true;
        start();
        assertThat(home.calls).containsExactly("take", "taken").inOrder();
        assertThat(over()).isFalse();
        home.stuck = false;
        home.cut = true;
        startAnew();
        assertThat(home.servers).isEmpty();
        assertThat(over()).isFalse();
        assertThat(here()).containsExactly(NAS, PC).inOrder();
        home.cut = false;
        startAnew();
        assertThat(over()).isTrue();
        assertThat(onDisk()).containsExactly(NAS, PC).inOrder();
    }

    /** Home could not forget them. Until it can, the user changes one in Files, deletes the other and adds a third. */
    @Test public void whatTheUserDoesInFilesIsNewer() {
        home.stuck = true;
        start();
        NetServers.Server s = NetServers.get(app, "nas").copy();
        s.host = "192.0.2.9";
        s.password = "newer";
        NetServers.save(app, s);
        assertThat(NetServers.delete(app, "pc")).isTrue();
        NetServers.Server own = NetServers.create();
        own.id = "own";
        own.host = "198.51.100.2";
        own.password = "mine";
        NetServers.save(app, own);
        for (boolean stuck : new boolean[] {true, false}) {
            home.stuck = stuck;
            startAnew();
            assertWithMessage("Home forgets them: %s", !stuck).that(here())
                    .containsExactly("nas 192.0.2.9 anna newer films", "own 198.51.100.2  mine ").inOrder();
        }
        assertThat(over()).isTrue();
    }

    /** A password of Home goes only to the server that it was for. */
    @Test public void aServerWithAnotherAddressDoesNotGetThePassword() {
        FakeKeystore.refuses = true;
        start();
        PrefsDisk.powerCut();
        forgetSession();
        NetServers.Server s = NetServers.get(app, "nas").copy();
        s.host = "192.0.2.9";
        NetServers.save(app, s);
        FakeKeystore.refuses = false;
        startAnew();
        assertThat(here()).contains("nas 192.0.2.9 anna null films");
    }

    /** The first releases set their mark also when Home had not answered. Whatever is still there comes now. */
    @Test public void theMarkOfTheFirstReleasesSaysNothing() {
        app.getSharedPreferences("files", Context.MODE_PRIVATE).edit().putBoolean("servers_moved", true).commit();
        start();
        assertThat(here()).containsExactly(NAS, PC).inOrder();
        assertThat(home.servers).isEmpty();
        assertThat(app.getSharedPreferences("files", Context.MODE_PRIVATE).contains("servers_moved")).isFalse();
    }
}
