// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.IntentSender;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.ProviderInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.bouncycastle.asn1.x509.X509Name;
import org.bouncycastle.x509.X509V3CertificateGenerator;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.Signers;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPackageInstaller;
import org.robolectric.util.ReflectionHelpers;

/**
 * An install of the Store from the signed catalog to Android's answer and back to the list: Engine, Installer and
 * InstallReceiver themselves. The tests stand in for the three places around them, the server (https), Lumen Core and
 * what Android does with a committed session.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = EngineInstallTest.HeldSession.class)
public final class EngineInstallTest {
    private static final String PKG = "org.lumen.module.sample";
    private static final String CATALOG = "https://store.invalid/catalog.json", FILE = "https://store.invalid/sample.apk";

    /** What the server has, by address; nothing at all while the unit is offline. */
    private static final Map<String, byte[]> SERVER = new ConcurrentHashMap<>();
    private static KeyPair key;
    private static X509Certificate cert;

    private Application app;
    private Engine engine;

    // ------------------------------------------------------------------ the server
    private static final class Https extends HttpURLConnection {
        Https(URL u) { super(u); }

        @Override public int getResponseCode() throws IOException {
            if (SERVER.isEmpty()) throw new IOException("offline");
            return SERVER.containsKey(url.toString()) ? 200 : 404;
        }

        @Override public InputStream getInputStream() throws IOException {
            byte[] b = SERVER.get(url.toString());
            if (b == null) throw new FileNotFoundException(url.toString());
            return new ByteArrayInputStream(b);
        }

        @Override public void connect() { }
        @Override public void disconnect() { }
        @Override public boolean usingProxy() { return false; }
    }

    // ------------------------------------------------------------------ Android's side of a session
    /** Robolectric's session forgets its bytes and answers at once: this one keeps both for the test. */
    @Implements(PackageInstaller.Session.class)
    public static class HeldSession extends ShadowPackageInstaller.ShadowSession {
        static ByteArrayOutputStream bytes;
        static IntentSender answer;

        @Implementation
        protected OutputStream openWrite(String name, long offset, long size) {
            bytes = new ByteArrayOutputStream();
            return bytes;
        }

        @Implementation
        protected void commit(IntentSender result) { answer = result; }
    }

    /** Lumen Core as the Store asks it: the unit's model and the version of Lumen OS. */
    public static final class Core extends ContentProvider {
        @Override public Bundle call(String method, String arg, Bundle extras) {
            Bundle b = new Bundle();
            b.putBoolean(CoreProtocol.KEY_OK, true);
            b.putString(CoreProtocol.KEY_MODEL, "g0111");
            b.putLong(CoreProtocol.KEY_LUMEN_CODE, 1_001_040);
            b.putInt(CoreProtocol.KEY_API, CoreProtocol.API);
            return b;
        }

        @Override public boolean onCreate() { return true; }
        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
        @Override public String getType(Uri u) { return null; }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    @BeforeClass
    @SuppressWarnings("deprecation")
    public static void once() throws Exception {
        URL.setURLStreamHandlerFactory(protocol -> !protocol.equals("https") ? null : new URLStreamHandler() {
            @Override protected URLConnection openConnection(URL u) { return new Https(u); }
        });
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        key = g.generateKeyPair();
        X509V3CertificateGenerator c = new X509V3CertificateGenerator();
        c.setSerialNumber(BigInteger.ONE);
        c.setIssuerDN(new X509Name("CN=Store test"));
        c.setSubjectDN(new X509Name("CN=Store test"));
        c.setNotBefore(new Date(0));
        c.setNotAfter(new Date(4_000_000_000_000L));
        c.setPublicKey(key.getPublic());
        c.setSignatureAlgorithm("SHA256withRSA");
        cert = c.generate(key.getPrivate());
    }

    @Before
    public void setUp() throws Exception {
        app = RuntimeEnvironment.getApplication();
        SERVER.clear();
        HeldSession.answer = null;
        // the two assets the recipe gives the app: the module key's certificate and the catalog's address
        File assets = new File(app.getCacheDir(), "assets.zip");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(assets))) {
            z.putNextEntry(new ZipEntry("assets/lumen_store/module.x509.pem"));
            z.write(("-----BEGIN CERTIFICATE-----\n" + java.util.Base64.getMimeEncoder().encodeToString(cert.getEncoded())
                    + "\n-----END CERTIFICATE-----\n").getBytes(StandardCharsets.US_ASCII));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("assets/lumen_store/catalog_url.txt"));
            z.write(CATALOG.getBytes(StandardCharsets.US_ASCII));
            z.closeEntry();
        }
        assertThat(app.getAssets().addAssetPath(assets.getPath())).isGreaterThan(0);
        shadowOf(app.getPackageManager()).getInternalMutablePackageInfo(app.getPackageName()).applicationInfo.flags
                |= ApplicationInfo.FLAG_SYSTEM;
        ProviderInfo core = new ProviderInfo();
        core.authority = CoreProtocol.AUTHORITY;
        core.name = Core.class.getName();
        core.packageName = app.getPackageName();
        core.applicationInfo = shadowOf(app.getPackageManager()).getInternalMutablePackageInfo(app.getPackageName()).applicationInfo;
        shadowOf(app.getPackageManager()).addOrUpdateProvider(core);
        Robolectric.setupContentProvider(Core.class, CoreProtocol.AUTHORITY);
        app.registerReceiver(new InstallReceiver(), new IntentFilter(Installer.ACTION), android.content.Context.RECEIVER_NOT_EXPORTED);
        start();
    }

    // ------------------------------------------------------------------ steps
    /** The Store's process starts: nothing in memory. */
    private void start() {
        ReflectionHelpers.setStaticField(Engine.class, "sInstance", null);
        engine = Engine.get(app);
    }

    private static byte[] apk(int version) { return ("the APK of version " + version).getBytes(StandardCharsets.UTF_8); }

    private PackageInfo info(int version) {
        PackageInfo p = new PackageInfo();
        p.packageName = PKG;
        p.setLongVersionCode(version);
        p.versionName = "1." + version;
        p.applicationInfo = new ApplicationInfo();
        p.applicationInfo.packageName = PKG;
        p.signingInfo = new SigningInfo();
        try {
            shadowOf(p.signingInfo).setSignatures(new Signature[] {new Signature(cert.getEncoded())});
        } catch (java.security.cert.CertificateEncodingException e) {
            throw new AssertionError(e);
        }
        return p;
    }

    /** The server offers {@code version} in a signed catalog and has {@code file} under its address. */
    private void offer(int version, byte[] file) throws Exception {
        String json = "{\"format\": 4, \"serial\": " + version + ", \"modules\": [{\"id\": \"sample\", \"package\": \"" + PKG
                + "\", \"kind\": \"module\", \"level\": \"optional\", \"name\": {\"en\": \"Sample\"}, \"builds\": [{\"version_code\": " + version
                + ", \"version_name\": \"1." + version + "\", \"url\": \"" + FILE + "\", \"sha256\": \"" + Signers.sha256Hex(apk(version))
                + "\", \"size\": " + apk(version).length + ", \"signer\": \"" + Signers.sha256Hex(cert.getEncoded())
                + "\", \"models\": [\"*\"], \"min_os\": \"1.0.10\", \"min_os_code\": 1001000}]}]}";
        byte[] catalog = json.getBytes(StandardCharsets.UTF_8);
        java.security.Signature s = java.security.Signature.getInstance("SHA256withRSA");
        s.initSign(key.getPrivate());
        s.update(catalog);
        SERVER.put(CATALOG, catalog);
        SERVER.put(CATALOG + ".sig", s.sign());
        SERVER.put(FILE, file);
        shadowOf(app.getPackageManager()).setPackageArchiveInfo(downloaded(version).getPath(), info(version));
        check(Engine.Phase.READY);
    }

    private File downloaded(int version) { return new File(app.getCacheDir(), PKG + "-" + version + ".apk"); }

    private void check(Engine.Phase end) {
        engine.refresh();
        until("the catalog check ends as " + end, () -> engine.phase() == end && item() != null);
    }

    /** The Store works on a thread of its own and tells its screens on the main one. */
    private static void until(String what, BooleanSupplier done) {
        long end = System.nanoTime() + 60_000_000_000L;
        while (!done.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("never: " + what);
            shadowOf(Looper.getMainLooper()).idle();
            Thread.yield();
        }
    }

    private StoreView.Item item() {
        StoreView v = engine.view();
        List<StoreView.Item> all = new java.util.ArrayList<>(v.installed);
        all.addAll(v.available);
        return all.isEmpty() ? null : all.get(0);
    }

    private void press() {
        engine.install(engine.confirmPage(item().offer));
    }

    /** The button of the page, up to the session Android holds. */
    private void install(int version) {
        press();
        until("the session is committed", () -> HeldSession.answer != null);
        assertThat(HeldSession.bytes.toByteArray()).isEqualTo(apk(version));
        assertThat(item().line).isEqualTo(StoreView.Line.INSTALLING);
        until("the downloaded file is gone", () -> !downloaded(version).exists());
    }

    /** Android's answer: the package is there from now on, or {@code failure} and nothing has changed. */
    private void answer(int version, int status) throws Exception {
        if (status == PackageInstaller.STATUS_SUCCESS) shadowOf(app.getPackageManager()).installPackage(info(version));
        IntentSender to = HeldSession.answer;
        HeldSession.answer = null;
        StoreView.Line before = item().line;
        to.sendIntent(app, 0, new Intent().putExtra(PackageInstaller.EXTRA_STATUS, status), null, null);
        until("the answer is on the list", () -> item().line != before);
    }

    private void shows(StoreView.Line line, String have) {
        until("the line " + line, () -> item().line == line);
        assertThat(item().have).isEqualTo(have);
    }

    private void neverRemoved() {
        assertThat(shadowOf(app.getPackageManager().getPackageInstaller()).getLastUninstalledVersion(PKG)).isNull();
    }

    // ------------------------------------------------------------------ the tests
    @Test
    public void aFreeModuleIsInstalledAndThenUpdated() throws Exception {
        offer(1, apk(1));
        assertThat(item().line).isEqualTo(StoreView.Line.AVAILABLE);
        assertThat(StoreView.actions(item())).contains(StoreView.Action.INSTALL);
        install(1);
        answer(1, PackageInstaller.STATUS_SUCCESS);
        shows(StoreView.Line.INSTALLED, "1.1");

        offer(2, apk(2));
        shows(StoreView.Line.UPDATE, "1.1");
        assertThat(StoreView.actions(item())).contains(StoreView.Action.UPDATE);
        install(2);
        answer(2, PackageInstaller.STATUS_SUCCESS);
        shows(StoreView.Line.INSTALLED, "1.2");
        neverRemoved();
    }

    /** No room for the update, twice: the old version stays and stays named, the button works again until it fits. */
    @Test
    public void aRefusedUpdateKeepsTheOldVersionAndCanBeTriedAgain() throws Exception {
        shadowOf(app.getPackageManager()).installPackage(info(7));
        offer(8, apk(8));
        shows(StoreView.Line.UPDATE, "1.7");
        for (int attempt = 0; attempt < 2; attempt++) {
            install(8);
            answer(8, PackageInstaller.STATUS_FAILURE_STORAGE);
            shows(StoreView.Line.FAILED, "1.7");
            assertThat(item().why).isEqualTo(StoreView.Op.Why.INSTALL);
            assertThat(item().offer.state).isEqualTo(Access.State.UPDATE);
        }
        install(8);
        answer(8, PackageInstaller.STATUS_SUCCESS);
        shows(StoreView.Line.INSTALLED, "1.8");
        neverRemoved();
    }

    /** What a failure left is only in memory: the next process reads the kept catalog, without a server, and the packages. */
    @Test
    public void theNextProcessKnowsWhatIsInstalledWithoutTheServer() throws Exception {
        shadowOf(app.getPackageManager()).installPackage(info(7));
        offer(8, apk(8));
        install(8);
        answer(8, PackageInstaller.STATUS_FAILURE_STORAGE);
        SERVER.clear();
        start();
        assertThat(engine.view().empty()).isTrue();
        check(Engine.Phase.OFFLINE);
        shows(StoreView.Line.UPDATE, "1.7");
        shadowOf(app.getPackageManager()).installPackage(info(8));
        start();
        check(Engine.Phase.OFFLINE);
        shows(StoreView.Line.INSTALLED, "1.8");
    }

    /** While the Store still works on something else the page says that the install is on its way, so nobody asks for it twice. */
    @Test
    public void anInstallThatWaitsIsNotAskedForTwice() throws Exception {
        offer(1, apk(1));
        CountDownLatch busy = new CountDownLatch(1);
        engine.entitle("no token", () -> {
            try {
                busy.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        press();
        assertThat(item().line).isEqualTo(StoreView.Line.DOWNLOADING);
        assertThat(StoreView.actions(item())).doesNotContain(StoreView.Action.INSTALL);
        busy.countDown();
        until("the session is committed", () -> HeldSession.answer != null);
        answer(1, PackageInstaller.STATUS_SUCCESS);
        shows(StoreView.Line.INSTALLED, "1.1");
    }

    /** A file that is not the one of the signed catalog never reaches Android, and is not kept. */
    @Test
    public void aDamagedFileIsNeverHandedToAndroid() throws Exception {
        byte[] damaged = apk(1);
        damaged[0] ^= 1;
        offer(1, damaged);
        press();
        shows(StoreView.Line.FAILED, "");
        assertThat(item().why).isEqualTo(StoreView.Op.Why.CHECK);
        assertThat(app.getPackageManager().getPackageInstaller().getMySessions()).isEmpty();
        assertThat(HeldSession.answer).isNull();
        until("the damaged file is gone", () -> !downloaded(1).exists());
    }

    /** Lumen OS Live restarts for an update only when it is certain to come back; an installed Lumen OS just restarts. */
    @Test
    public void theRestartForAnUpdateComesBackToLive() {
        java.util.List<String> did = new java.util.ArrayList<>();
        java.util.function.BooleanSupplier again = () -> did.add("again");
        Runnable undo = () -> did.add("undo"), restart = () -> did.add("restart"), broken = () -> { throw new IllegalStateException("no restart"); };
        assertThat(Restart.run(false, again, undo, restart)).isTrue();
        assertThat(did).containsExactly("restart");
        did.clear();
        assertThat(Restart.run(true, again, undo, restart)).isTrue();
        assertThat(did).containsExactly("again", "restart").inOrder();
        did.clear();
        assertThat(Restart.run(true, () -> false, undo, restart)).isFalse();          // the answer may be no although it was written down
        assertThat(did).containsExactly("undo");
        did.clear();
        for (boolean live : new boolean[] {true, false}) {
            try {
                Restart.run(live, again, undo, broken);
                throw new AssertionError("nobody heard of it");
            } catch (IllegalStateException e) {
                assertThat(e).hasMessageThat().isEqualTo("no restart");
            }
        }
        assertThat(did).containsExactly("again", "undo").inOrder();
        assertThat(Engine.whenOff(true)).isFalse();                                   // a turn-off ends Live, so it stays a turn-off there
        assertThat(Engine.whenOff(false)).isTrue();
    }
}
