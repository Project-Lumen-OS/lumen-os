// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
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
import android.os.Environment;
import android.os.Looper;
import android.os.Process;
import android.os.storage.StorageManager;
import android.view.ViewGroup;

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
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.bouncycastle.asn1.x509.X509Name;
import org.bouncycastle.x509.X509V3CertificateGenerator;
import org.junit.After;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.Signers;
import org.lumen.privacy.NoContact;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPackageInstaller;
import org.robolectric.shadows.ShadowStorageManager;
import org.robolectric.shadows.StorageVolumeBuilder;
import org.robolectric.util.ReflectionHelpers;

/**
 * An install of the Store from the signed catalog to Android's answer and back to the list: Engine, Installer and
 * InstallReceiver themselves. The tests stand in for the three places around them, the server (https), Lumen Core and
 * what Android does with a committed session.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {EngineInstallTest.HeldSession.class, EngineInstallTest.AskedInstaller.class})
public final class EngineInstallTest {
    private static final String PKG = "org.lumen.module.sample";
    private static final String CATALOG = "https://store.invalid/catalog.json", FILE = "https://store.invalid/sample.apk";

    /** What the server has, by address; nothing at all while the unit is offline. */
    private static final Map<String, byte[]> SERVER = new ConcurrentHashMap<>();
    /** Where the parts of the file began that were asked for. */
    private static final List<Integer> PARTS = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    /** What the server says of the time of its files, by address, and each time that it was asked. */
    private static final Map<String, String> DATES = new ConcurrentHashMap<>();
    private static final List<String> ASKED = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    /** The server says nothing about a time before this ends; how many wait for it. */
    private static volatile CountDownLatch quiet;
    private static final AtomicInteger WAITING = new AtomicInteger();
    /** The byte of the file at which the line goes dead, -1 when it is good; and what ends the wait of those who read then. */
    private static volatile int cutAt;
    private static volatile CountDownLatch dead;
    private static KeyPair key;
    private static X509Certificate cert;

    private Application app;
    private Engine engine;

    // ------------------------------------------------------------------ the server
    /** It gives parts of a file and says when the file came, as the server of the Store does. */
    private static final class Https extends HttpURLConnection {
        /** The part that is asked for, from here to there. */
        private int from, to = -1;

        Https(URL u) { super(u); }

        @Override public void setRequestProperty(String key, String value) {
            if (!key.equals("Range")) return;
            String[] part = value.substring("bytes=".length()).split("-");
            from = Integer.parseInt(part[0]);
            to = Integer.parseInt(part[1]) + 1;
        }

        @Override public int getResponseCode() throws IOException {
            if (SERVER.isEmpty()) throw new IOException("offline");
            return !SERVER.containsKey(url.toString()) ? 404 : to < 0 ? 200 : 206;
        }

        @Override public String getHeaderField(String name) {
            byte[] b = SERVER.get(url.toString());
            if (name.equalsIgnoreCase("Last-Modified")) return date();
            if (name.equals("Content-Range") && b != null && to >= 0) return "bytes " + from + "-" + (to - 1) + "/" + b.length;
            return name.equals("ETag") ? "\"one\"" : null;
        }

        private String date() {
            assertThat(from + "-" + to).isEqualTo("0-1");                              // one byte is asked for, never the file
            ASKED.add(url.toString());
            WAITING.incrementAndGet();
            try {
                assertThat(quiet.await(60, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                WAITING.decrementAndGet();
            }
            return DATES.get(url.toString());
        }

        @Override public InputStream getInputStream() throws IOException {
            byte[] b = SERVER.get(url.toString());
            if (b == null) throw new FileNotFoundException(url.toString());
            if (to < 0) return new ByteArrayInputStream(b);
            if (from > 0 || to > 1) PARTS.add(from);
            if (cutAt < 0 || to <= 1) return new ByteArrayInputStream(b, from, to - from);
            // the line goes dead in the middle of the file, until the test says otherwise
            CountDownLatch line = dead;
            InputStream first = new ByteArrayInputStream(b, from, Math.max(0, cutAt - from));
            return new InputStream() {
                @Override public int read() { throw new UnsupportedOperationException(); }

                @Override public int read(byte[] to, int at, int most) throws IOException {
                    int n = first.read(to, at, most);
                    if (n > 0) return n;
                    try {
                        line.await(60, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    throw new IOException("the line is dead");
                }
            };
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

    /** Keeps what the Store asked Android for. */
    @Implements(PackageInstaller.class)
    public static class AskedInstaller extends ShadowPackageInstaller {
        static PackageInstaller.SessionParams asked;

        @Implementation
        protected int createSession(PackageInstaller.SessionParams p) throws IOException {
            asked = p;
            return super.createSession(p);
        }
    }

    /** Lumen Core as the Store asks it: the unit's model and the version of Lumen OS. */
    public static final class Core extends ContentProvider {
        @Override public Bundle call(String method, String arg, Bundle extras) {
            Bundle b = new Bundle();
            b.putBoolean(CoreProtocol.KEY_OK, true);
            b.putString(CoreProtocol.KEY_MODEL, "g0111");
            b.putLong(CoreProtocol.KEY_LUMEN_CODE, 1_001_040);
            b.putInt(CoreProtocol.KEY_API, CoreProtocol.API);
            b.putString(Engine.CORE_UNIT, "3fa9");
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
        PARTS.clear();
        DATES.clear();
        ASKED.clear();
        quiet = new CountDownLatch(0);
        cutAt = -1;
        dead = new CountDownLatch(1);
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

    @After
    public void aStorageWithRoomAndTheRealClock() {
        Room.free = File::getUsableSpace;
        StoreDates.now = System::currentTimeMillis;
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
        SERVER.put(FILE, file);
        publish(list(version));
    }

    /** The list that offers {@code version}, whose file Android can read when it is there. */
    private String list(int version) throws Exception {
        shadowOf(app.getPackageManager()).setPackageArchiveInfo(downloaded(version).getPath(), info(version));
        return list(version, "", FILE);
    }

    private static String list(int version, String more, String file) throws Exception {
        return "{\"format\": 4, \"serial\": " + version + ", \"modules\": [{\"id\": \"sample\", \"package\": \"" + PKG
                + "\", \"kind\": \"module\", \"level\": \"optional\"" + more + ", \"name\": {\"en\": \"Sample\"}, \"builds\": [{\"version_code\": " + version
                + ", \"version_name\": \"1." + version + "\", \"url\": \"" + file + "\", \"sha256\": \"" + Signers.sha256Hex(apk(version))
                + "\", \"size\": " + apk(version).length + ", \"signer\": \"" + Signers.sha256Hex(cert.getEncoded())
                + "\", \"models\": [\"*\"], \"min_os\": \"1.0.10\", \"min_os_code\": 1001000}]}]}";
    }

    private static byte[] signature(byte[] of) throws Exception {
        java.security.Signature s = java.security.Signature.getInstance("SHA256withRSA");
        s.initSign(key.getPrivate());
        s.update(of);
        return s.sign();
    }

    private void publish(String json) throws Exception {
        byte[] catalog = json.getBytes(StandardCharsets.UTF_8);
        SERVER.put(CATALOG, catalog);
        SERVER.put(CATALOG + ".sig", signature(catalog));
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

    private Card item() { return engine.shelf().card(PKG); }

    private void press() {
        engine.install(engine.confirmPage(item().offer));
    }

    /** The button of the page, up to the session Android holds. */
    private void install(int version) {
        press();
        until("the session is committed", () -> HeldSession.answer != null);
        assertThat(HeldSession.bytes.toByteArray()).isEqualTo(apk(version));
        // Android switches on what it installs, unless it is told that an update leaves the user's switch alone
        assertThat(ReflectionHelpers.<Boolean>getField(AskedInstaller.asked, "applicationEnabledSettingPersistent")).isTrue();
        assertThat(item().state).isEqualTo(Card.State.INSTALLING);
        until("the downloaded file is gone", () -> !downloaded(version).exists());
    }

    /** Android's answer: the package is there from now on, or {@code failure} and nothing has changed. */
    private void answer(int version, int status) throws Exception {
        if (status == PackageInstaller.STATUS_SUCCESS) shadowOf(app.getPackageManager()).installPackage(info(version));
        IntentSender to = HeldSession.answer;
        HeldSession.answer = null;
        Card.State before = item().state;
        to.sendIntent(app, 0, new Intent().putExtra(PackageInstaller.EXTRA_STATUS, status), null, null);
        until("the answer is on the list", () -> item().state != before);
    }

    private void shows(Card.State state, String have) {
        until("the state " + state, () -> item().state == state);
        assertThat(item().have).isEqualTo(have);
    }

    private void neverRemoved() {
        assertThat(shadowOf(app.getPackageManager().getPackageInstaller()).getLastUninstalledVersion(PKG)).isNull();
    }

    // ------------------------------------------------------------------ the tests
    @Test
    public void aFreeModuleIsInstalledAndThenUpdated() throws Exception {
        offer(1, apk(1));
        assertThat(item().state).isEqualTo(Card.State.AVAILABLE);
        assertThat(Actions.of(item(), Actions.Facts.NONE)).contains(Actions.Action.INSTALL);
        install(1);
        answer(1, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.1");

        offer(2, apk(2));
        shows(Card.State.UPDATE, "1.1");
        assertThat(Actions.of(item(), Actions.Facts.NONE)).contains(Actions.Action.UPDATE);
        install(2);
        answer(2, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.2");
        neverRemoved();
    }

    /** No room for the update, twice: the old version stays and stays named, the button works again until it fits. */
    @Test
    public void aRefusedUpdateKeepsTheOldVersionAndCanBeTriedAgain() throws Exception {
        shadowOf(app.getPackageManager()).installPackage(info(7));
        offer(8, apk(8));
        shows(Card.State.UPDATE, "1.7");
        for (int attempt = 0; attempt < 2; attempt++) {
            install(8);
            answer(8, PackageInstaller.STATUS_FAILURE_STORAGE);
            shows(Card.State.FAILED, "1.7");
            assertThat(item().why).isEqualTo(Card.Why.INSTALL);
            assertThat(item().offer.state).isEqualTo(Access.State.UPDATE);
        }
        install(8);
        answer(8, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.8");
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
        assertThat(engine.shelf().cards.isEmpty()).isTrue();
        check(Engine.Phase.OFFLINE);
        shows(Card.State.UPDATE, "1.7");
        shadowOf(app.getPackageManager()).installPackage(info(8));
        start();
        check(Engine.Phase.OFFLINE);
        shows(Card.State.INSTALLED, "1.8");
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
        assertThat(item().state).isEqualTo(Card.State.DOWNLOADING);
        assertThat(Actions.of(item(), Actions.Facts.NONE)).doesNotContain(Actions.Action.INSTALL);
        busy.countDown();
        until("the session is committed", () -> HeldSession.answer != null);
        answer(1, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.1");
    }

    private File part(int version) { return new File(downloaded(version).getPath() + ".part"); }

    /** The user changes his mind while the server says nothing: the page is as before at once, nothing of the file stays, and Android hears nothing. */
    @Test
    public void aDownloadThatIsCancelled() throws Exception {
        offer(1, apk(1));
        cutAt = 5;
        press();
        until("a part of the file is here", () -> part(1).length() == 5);
        assertThat(Actions.of(item(), Actions.Facts.NONE)).containsExactly(Actions.Action.BACK, Actions.Action.CANCEL).inOrder();
        engine.cancel(item().offer);
        assertThat(item().state).isEqualTo(Card.State.AVAILABLE);
        until("nothing of the file stays", () -> !part(1).exists() && !downloaded(1).exists());
        assertThat(item().state).isEqualTo(Card.State.AVAILABLE);
        cutAt = -1;
        install(1);                                                                  // and it can be asked for again
        engine.cancel(item().offer);                                                 // too late: it is Android's now
        assertThat(item().state).isEqualTo(Card.State.INSTALLING);
        answer(1, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.1");
        dead.countDown();
    }

    /** Cancelled while it waits for another one, and asked for once more: only the second wish counts. */
    @Test
    public void anInstallThatIsCancelledBeforeItsTurn() throws Exception {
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
        engine.cancel(item().offer);
        assertThat(item().state).isEqualTo(Card.State.AVAILABLE);
        press();
        busy.countDown();
        until("the session is committed", () -> HeldSession.answer != null);
        answer(1, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.1");
        assertThat(app.getPackageManager().getPackageInstaller().getMySessions()).hasSize(1);
    }

    /** The power goes in the middle of a download: the next process goes on where the file ends, and a file that no catalog names any more goes away. */
    @Test
    public void anInterruptedDownloadGoesOn() throws Exception {
        offer(1, apk(1));
        File old = new File(app.getCacheDir(), PKG + "-0.apk.part");
        assertThat(old.createNewFile()).isTrue();
        // what the process has left: 7 bytes, and the note of what is missing
        java.nio.file.Files.write(part(1).toPath(), Arrays.copyOf(apk(1), 7));
        java.nio.file.Files.writeString(new File(part(1).getPath() + ".state").toPath(),
                "lumen-download 1\n" + Signers.sha256Hex(apk(1)) + "\n" + apk(1).length + "\n\"one\"\n7 " + apk(1).length + "\n");
        start();
        check(Engine.Phase.READY);
        assertThat(old.exists()).isFalse();
        install(1);
        assertThat(PARTS).containsExactly(7);
        answer(1, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.1");
    }

    /** A copy of the catalog that is not whole is none: neither its text nor its signature is believed alone. */
    @Test
    public void aKeptCatalogThatIsNotWholeIsNone() throws Exception {
        offer(1, apk(1));
        java.nio.file.Path copy = new File(app.getFilesDir(), "catalog.signed").toPath();
        byte[] whole = java.nio.file.Files.readAllBytes(copy);
        SERVER.clear();
        for (int length : new int[] {0, 3, 200, whole.length - 1, whole.length}) {
            java.nio.file.Files.write(copy, Arrays.copyOf(whole, length));
            start();
            engine.refresh();
            until("the check is over", () -> engine.phase() == Engine.Phase.OFFLINE);
            assertThat(engine.shelf().cards.isEmpty()).isEqualTo(length < whole.length);
        }
    }

    /** A package on the projector, signed by {@code signer}. */
    private static SigningInfo signed(String signer) {
        SigningInfo by = new SigningInfo();
        shadowOf(by).setSignatures(new Signature[] {new Signature(signer.getBytes(StandardCharsets.UTF_8))});
        return by;
    }

    /** The module has the key of this image, and the catalog builds it for other models only: its own signature says what it is, and a foreign one what it is not. */
    @Test
    public void aModuleOfTheImagesKeyIsKnownByItsSignature() throws Exception {
        String image = "the key of this image", other = "somebody else";
        shadowOf(app.getPackageManager()).getInternalMutablePackageInfo(app.getPackageName()).signingInfo = signed(image);
        String json = "{\"format\": 4, \"serial\": 1, \"modules\": [{\"id\": \"sample\", \"package\": \"" + PKG
                + "\", \"kind\": \"app\", \"level\": \"optional\", \"name\": {\"en\": \"Sample\"}, \"builds\": [{\"version_code\": 1"
                + ", \"version_name\": \"1.1\", \"url\": \"" + FILE + "\", \"sha256\": \"" + Signers.sha256Hex(apk(1))
                + "\", \"size\": " + apk(1).length + ", \"signer\": \"" + Signers.sha256Hex(image.getBytes(StandardCharsets.UTF_8))
                + "\", \"models\": [\"g0082\"], \"min_os\": \"1.0.10\", \"min_os_code\": 1001000}]}]}";
        for (String signer : new String[] {image, other}) {
            PackageInfo there = info(1);
            there.signingInfo = signed(signer);
            shadowOf(app.getPackageManager()).installPackage(there);
            start();
            publish(json);
            assertThat(item().offer.state).isEqualTo(signer.equals(image) ? Access.State.INSTALLED : Access.State.REFUSED);
            assertThat(item().offer.switchable).isEqualTo(signer.equals(image));
        }
    }

    /** A file that is not the one of the signed catalog never reaches Android, and is not kept. */
    @Test
    public void aDamagedFileIsNeverHandedToAndroid() throws Exception {
        byte[] damaged = apk(1);
        damaged[0] ^= 1;
        offer(1, damaged);
        press();
        shows(Card.State.FAILED, "");
        assertThat(item().why).isEqualTo(Card.Why.CHECK);
        assertThat(app.getPackageManager().getPackageInstaller().getMySessions()).isEmpty();
        assertThat(HeldSession.answer).isNull();
        until("the damaged file is gone", () -> !downloaded(1).exists());
    }

    /** The list is read again while the page of a module is open: it stays the same page, and the button in the focus keeps the focus and its size. */
    @Test
    @Config(qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
    public void anOpenPageStaysWhileTheListIsReadAgain() throws Exception {
        NamedResources.use(R.class);
        shadowOf(app.getPackageManager()).installPackage(info(7));
        offer(8, apk(8));
        StoreActivity store = Robolectric.buildActivity(StoreActivity.class).setup().get();
        read(Engine.Phase.READY, Stick.Shown.NONE);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        ViewGroup screen = store.findViewById(android.R.id.content);
        FrontPageTest.all(screen, CardView.class, new java.util.ArrayList<>()).get(0).performClick();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        List<PillButton> buttons = FrontPageTest.all(screen, PillButton.class, new java.util.ArrayList<>());
        PillButton first = buttons.get(0), last = buttons.get(buttons.size() - 1);
        assertThat(first.isFocused()).isTrue();
        assertThat(last).isNotSameInstanceAs(first);
        last.requestFocus();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        int[] told = {0};
        engine.addListener(() -> {
            told[0]++;
            assertWithMessage("the page").that(FrontPageTest.all(screen, PillButton.class, new java.util.ArrayList<>())).containsExactlyElementsIn(buttons).inOrder();
            assertWithMessage("the focus").that(last.isFocused()).isTrue();
            assertWithMessage("the size").that(last.getScaleX()).isWithin(0.001f).of(Theme.Focus.BUTTON);
        });
        read(Engine.Phase.READY, Stick.Shown.NONE);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(told[0]).isAtLeast(2);
    }

    // ------------------------------------------------------------------ a USB stick
    /** Sticks in the projector, each with these files in the folder of the Store. */
    @SafeVarargs
    private final void sticks(Map<String, byte[]>... all) throws Exception {
        ShadowStorageManager drives = shadowOf(app.getSystemService(StorageManager.class));
        drives.resetStorageVolumeList();
        for (Map<String, byte[]> files : all) {
            File root = java.nio.file.Files.createTempDirectory("stick").toFile(), folder = new File(root, "lumen-store");
            assertThat(folder.mkdir()).isTrue();
            for (Map.Entry<String, byte[]> f : files.entrySet()) java.nio.file.Files.write(new File(folder, f.getKey()).toPath(), f.getValue());
            drives.addStorageVolume(new StorageVolumeBuilder(root.getName(), root, "Stick", Process.myUserHandle(), Environment.MEDIA_MOUNTED).setIsRemovable(true).build());
        }
    }

    private static Map<String, byte[]> files(String list, byte[] apk) throws Exception {
        byte[] json = list.getBytes(StandardCharsets.UTF_8);
        return new java.util.HashMap<>(Map.of("catalog.json", json, "catalog.json.sig", signature(json), "sample.apk", apk));
    }

    /** The end of a check that may find no list at all. */
    private void read(Engine.Phase end, Stick.Shown stick) {
        engine.refresh();
        CountDownLatch over = new CountDownLatch(1);
        engine.entitle("no token", over::countDown);                                           // the thread of the Store does one after the other
        until("the check is over", () -> over.getCount() == 0);
        assertThat(engine.phase()).isEqualTo(end);
        assertThat(engine.stick()).isEqualTo(stick);
    }

    /** No server at all: the list and the package come from the stick, and the list is there without it from then on. */
    @Test
    public void aStickInstallsWithoutTheInternet() throws Exception {
        sticks(files(list(3), apk(3)));
        read(Engine.Phase.READY, Stick.Shown.LIST);
        assertThat(item().state).isEqualTo(Card.State.AVAILABLE);
        install(3);
        answer(3, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.3");
        assertThat(PARTS).isEmpty();
        sticks();
        read(Engine.Phase.OFFLINE, Stick.Shown.NONE);
        shows(Card.State.INSTALLED, "1.3");
    }

    /** A list of the stick that somebody has changed, that is cut or has no signature is none, and one that is older than the last one does not come back. */
    @Test
    public void aDamagedOrOlderListOfAStickIsNotUsed() throws Exception {
        Map<String, byte[]> changed = files(list(3), apk(3)), cut = files(list(3), apk(3)), unsigned = files(list(3), apk(3)), large = files(list(3), apk(3));
        changed.put("catalog.json", list(4).getBytes(StandardCharsets.UTF_8));
        cut.put("catalog.json", Arrays.copyOf(cut.get("catalog.json"), 100));
        unsigned.remove("catalog.json.sig");
        byte[] much = Arrays.copyOf(list(3).getBytes(StandardCharsets.UTF_8), 2 * 1024 * 1024 + 1);
        Arrays.fill(much, list(3).length(), much.length, (byte) ' ');
        large.put("catalog.json", much);
        large.put("catalog.json.sig", signature(much));
        for (Map<String, byte[]> bad : List.of(changed, cut, unsigned, large)) {
            sticks(bad);
            read(Engine.Phase.OFFLINE, Stick.Shown.REFUSED);
            assertThat(engine.shelf().cards).isEmpty();
        }
        offer(5, apk(5));
        SERVER.clear();
        sticks(files(list(4), apk(4)));
        read(Engine.Phase.OFFLINE, Stick.Shown.REFUSED);
        assertThat(item().version).isEqualTo("1.5");
        assertThat(app.getSharedPreferences("store", 0).getLong("serial", 0)).isEqualTo(5);
        sticks(files(list(6), apk(6)), files(list(4), apk(4)), changed);                       // the good one of three sticks
        read(Engine.Phase.READY, Stick.Shown.LIST);
        assertThat(item().version).isEqualTo("1.6");
    }

    /** The list of the server wins, also over the same one on a stick, and the package is taken from the stick all the same. An older list of the server does not. */
    @Test
    public void theServerIsNotHiddenByAStick() throws Exception {
        sticks(files(list(3), apk(3)));
        offer(4, apk(4));
        assertThat(engine.stick()).isEqualTo(Stick.Shown.NONE);
        assertThat(item().version).isEqualTo("1.4");
        sticks(files(list(4), apk(4)));
        read(Engine.Phase.READY, Stick.Shown.NONE);
        install(4);
        assertThat(PARTS).isEmpty();
        answer(4, PackageInstaller.STATUS_SUCCESS);
        sticks(files(list(5), apk(5)));
        read(Engine.Phase.READY, Stick.Shown.LIST);
        assertThat(item().version).isEqualTo("1.5");
    }

    /** A package on the stick that is not the one of the list never reaches Android: the server is asked for it, and without one the page says why. */
    @Test
    public void aDamagedPackageOfAStickIsNotUsed() throws Exception {
        byte[] damaged = apk(3);
        damaged[0] ^= 1;
        for (byte[] bad : new byte[][] {damaged, Arrays.copyOf(apk(3), 5), Arrays.copyOf(apk(3), 100)}) {
            sticks(files(list(3), bad));
            read(Engine.Phase.READY, Stick.Shown.LIST);
            press();
            until("it has failed", () -> item().state == Card.State.FAILED);
            assertThat(item().why).isEqualTo(Card.Why.STICK);
            assertThat(app.getPackageManager().getPackageInstaller().getMySessions()).isEmpty();
            assertThat(downloaded(3).exists()).isFalse();
        }
        offer(3, apk(3));
        install(3);
        assertThat(PARTS).isNotEmpty();
        answer(3, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.3");
    }

    /** The projector is full, before the copy or in the middle of it: the page says that, and not that the stick or the server is to blame. With room it goes on. */
    @Test
    public void aFullStorageIsNotTheFaultOfTheStick() throws Exception {
        sticks(files(list(3), apk(3)));
        read(Engine.Phase.READY, Stick.Shown.LIST);
        Room.free = folder -> apk(3).length - 1;
        noRoom();
        byte[] damaged = apk(3);
        damaged[0] ^= 1;
        sticks(files(list(3), damaged));                                                       // a copy that has not worked, and no room is left behind it
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        Room.free = folder -> asked.getAndIncrement() == 0 ? apk(3).length : 0;
        noRoom();
        sticks();
        offer(3, apk(3));
        Room.free = folder -> 0;
        noRoom();
        assertThat(PARTS).isEmpty();                                                           // the server is not asked for what has no room
        Room.free = folder -> apk(3).length;
        install(3);
        answer(3, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.3");
    }

    private void noRoom() {
        press();
        until("it has failed", () -> item().state == Card.State.FAILED);
        assertThat(item().why).isEqualTo(Card.Why.SPACE);
        assertThat(app.getPackageManager().getPackageInstaller().getMySessions()).isEmpty();
        assertThat(downloaded(3).exists()).isFalse();
    }

    /** What only this projector may have comes from the server alone, also when the file lies on the stick. */
    @Test
    public void anEntitledPackageIsNotTakenFromAStick() throws Exception {
        String list = list(3, ", \"access\": \"entitled\"", "https://store.invalid/entitled/sample/sample.apk");
        sticks(files(list, apk(3)));
        read(Engine.Phase.READY, Stick.Shown.LIST);
        assertThat(engine.shelf().cards).isEmpty();                                            // no entitlement, no entry
        CountDownLatch kept = new CountDownLatch(1);
        byte[] payload = "lumen-entitlement 1\nitem sample\nunit 3fa9\nmodel g0111\nexpires 99999999999".getBytes(StandardCharsets.UTF_8);
        java.util.Base64.Encoder b64 = java.util.Base64.getUrlEncoder().withoutPadding();
        engine.entitle(b64.encodeToString(payload) + "." + b64.encodeToString(signature(payload)), kept::countDown);
        until("the entitlement is kept", () -> kept.getCount() == 0 && item() != null);
        press();
        until("it has failed", () -> item().state == Card.State.FAILED);
        assertThat(item().why).isEqualTo(Card.Why.DOWNLOAD);
        assertThat(app.getPackageManager().getPackageInstaller().getMySessions()).isEmpty();
    }

    // ------------------------------------------------------------------ when a version came out
    private static final String SAID = "Thu, 31 Dec 2026 11:24:19 GMT";

    private static void itIs(String time) { StoreDates.now = () -> Instant.parse(time).toEpochMilli(); }

    private Released day(String pkg) { return engine.released(engine.shelf().card(pkg).offer); }

    private Set<String> known() { return app.getSharedPreferences("dates", 0).getAll().keySet(); }

    /** The list is read until the server is asked for a day once more: a question before that is over then. */
    private void askedAgain() {
        int before = ASKED.size();
        while (ASKED.size() == before) read(Engine.Phase.READY, Stick.Shown.NONE);
    }

    /** The list is there while the server still says nothing about its files. What it says then is kept: nobody asks for it again, and it is there without the server. */
    @Test
    public void theDayOfAVersionIsAskedForOnceAndBehindTheList() throws Exception {
        itIs("2026-12-31T12:00:00Z");
        DATES.put(FILE, SAID);
        quiet = new CountDownLatch(1);
        offer(1, apk(1));
        until("the server is asked", () -> WAITING.get() == 1);
        read(Engine.Phase.READY, Stick.Shown.NONE);
        assertThat(item().state).isEqualTo(Card.State.AVAILABLE);
        assertThat(day(PKG)).isNull();
        quiet.countDown();
        until("the day is there", () -> day(PKG) != null);
        assertThat(Instant.ofEpochMilli(day(PKG).at()).toString()).isEqualTo("2026-12-31T11:24:19Z");
        assertThat(day(PKG).recent()).isTrue();
        shadowOf(app.getPackageManager()).installPackage(info(1));
        start();
        read(Engine.Phase.READY, Stick.Shown.NONE);
        shows(Card.State.INSTALLED, "1.1");
        assertThat(day(PKG)).isNotNull();                                                      // also of what is installed in its newest version
        assertThat(ASKED).containsExactly(FILE);
        SERVER.clear();
        start();
        read(Engine.Phase.OFFLINE, Stick.Shown.NONE);
        assertThat(day(PKG)).isNotNull();
        itIs("2027-01-14T11:24:19Z");
        assertThat(day(PKG).recent()).isFalse();
    }

    /** A new version has an address of its own: its day is asked for, and the one of a package that no list names any more is forgotten. */
    @Test
    public void aNewVersionHasADayOfItsOwn() throws Exception {
        itIs("2026-12-31T12:00:00Z");
        DATES.put(FILE, "Fri, 25 Dec 2026 00:48:40 GMT");
        offer(1, apk(1));
        until("the first day is there", () -> day(PKG) != null);
        String next = "https://store.invalid/sample-2.apk";
        SERVER.put(next, apk(2));
        DATES.put(next, SAID);
        publish(list(2, "", next));
        read(Engine.Phase.READY, Stick.Shown.NONE);
        assertThat(item().version).isEqualTo("1.2");
        until("the next day is there", () -> day(PKG) != null);
        assertThat(Instant.ofEpochMilli(day(PKG).at()).toString()).isEqualTo("2026-12-31T11:24:19Z");
        assertThat(known()).containsExactly(next);
        assertThat(ASKED).containsExactly(FILE, next).inOrder();
    }

    /** No file, no time, or one that cannot be true: the card has no day and all else is as before. The next list asks again. With "No contact with Lumen servers" nobody does. */
    @Test
    public void aDayThatMakesNoSenseIsNotShown() throws Exception {
        itIs("2026-12-31T12:00:00Z");
        NoContact.set(app, true);
        sticks(files(list(1), apk(1)));
        read(Engine.Phase.READY, Stick.Shown.LIST);
        read(Engine.Phase.READY, Stick.Shown.LIST);
        assertThat(ASKED).isEmpty();
        sticks();
        NoContact.set(app, false);
        publish(list(1));                                                                      // the file itself is not on the server
        read(Engine.Phase.READY, Stick.Shown.NONE);
        assertThat(ASKED).isEmpty();
        SERVER.put(FILE, apk(1));
        for (String said : new String[] {null, "", "the day before yesterday", "Thu, 01 Jan 1970 00:00:00 GMT", "Sat, 01 Jan 2028 00:00:00 GMT"}) {
            if (said != null) DATES.put(FILE, said);
            askedAgain();
            askedAgain();
            assertThat(item().state).isEqualTo(Card.State.AVAILABLE);
            assertThat(day(PKG)).isNull();
            assertThat(known()).isEmpty();
        }
        DATES.put(FILE, SAID);
        askedAgain();
        until("the day is there", () -> day(PKG) != null);
        install(1);
        answer(1, PackageInstaller.STATUS_SUCCESS);
        shows(Card.State.INSTALLED, "1.1");
    }

    /** Many versions that nobody knows yet: the server is asked for three at a time, and the screens change once, when all have come. */
    @Test
    public void manyDaysComeAtOnce() throws Exception {
        itIs("2026-12-31T12:00:00Z");
        quiet = new CountDownLatch(1);
        String one = list(1), module = one.substring(one.indexOf('[') + 1, one.length() - 2);
        StringBuilder all = new StringBuilder(one.substring(0, one.length() - 2));
        SERVER.put(FILE, apk(1));
        DATES.put(FILE, SAID);
        for (int i = 1; i < 8; i++) {
            String file = "https://store.invalid/sample-" + i + ".apk";
            all.append(", ").append(module.replace("\"sample\"", "\"sample" + i + "\"").replace(PKG, PKG + i).replace(FILE, file));
            SERVER.put(file, apk(1));
            DATES.put(file, SAID);
        }
        publish(all + "]}");
        until("three are asked for", () -> WAITING.get() == 3);
        read(Engine.Phase.READY, Stick.Shown.NONE);
        assertThat(ASKED).hasSize(3);
        shadowOf(Looper.getMainLooper()).idle();
        AtomicInteger told = new AtomicInteger();
        engine.addListener(told::incrementAndGet);
        quiet.countDown();
        until("the screens hear of it", () -> told.get() > 0);
        for (int i = 0; i < 8; i++) assertThat(day(PKG + (i == 0 ? "" : i))).isNotNull();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(told.get()).isEqualTo(1);
        assertThat(ASKED).hasSize(8);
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
