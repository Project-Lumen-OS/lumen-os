// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.graphics.Rect;
import android.content.pm.ApplicationInfo;
import android.content.pm.ProviderInfo;
import android.os.Bundle;
import android.os.Process;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.core.CoreCalls;
import org.lumen.core.ModuleMenuPlan;
import org.lumen.moduleapi.CoreClient;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.Signers;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBinder;

/**
 * The Core's door on Android 14 (Robolectric): the CoreClient call through the provider end to end, callers sorted by
 * signer (module key, platform key, anyone else), the permission wall, a Core that is not a system app, and the values
 * that may cross.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public final class CoreDoorTest {
    private static final int MODULE_UID = 10077, STRANGER_UID = 10078, SHARED_UID = 10079;
    private Application app;
    private byte[] moduleCert, otherCert;
    private final List<Object> gone = new ArrayList<>();

    private static Path root() {
        return Paths.get(System.getProperty("lumen.root"));          // lumen.readsTree in test/build.gradle.kts
    }

    private static byte[] der(String rel) throws Exception {
        String pem = new String(Files.readAllBytes(root().resolve(rel)), StandardCharsets.UTF_8);
        return Base64.getDecoder().decode(pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", ""));
    }

    private void install(String pkg, int uid, byte[] cert) {
        PackageInfo pi = new PackageInfo();
        pi.packageName = pkg;
        pi.applicationInfo = new android.content.pm.ApplicationInfo();
        pi.applicationInfo.packageName = pkg;
        pi.applicationInfo.uid = uid;
        pi.signingInfo = new SigningInfo();
        shadowOf(pi.signingInfo).setSignatures(new Signature[] {new Signature(cert)});
        shadowOf(app.getPackageManager()).installPackage(pi);
    }

    @Before
    public void setUp() throws Exception {
        app = RuntimeEnvironment.getApplication();
        moduleCert = der("apps/core/lumen-module-api/test/keys/lumen-module-test.x509.pem");
        otherCert = der("keys/public/platform.x509.pem");
        install("org.lumen.module.test", MODULE_UID, moduleCert);
        install("com.example.stranger", STRANGER_UID, otherCert);
        shadowOf(app.getPackageManager()).setPackagesForUid(MODULE_UID, "org.lumen.module.test");
        shadowOf(app.getPackageManager()).setPackagesForUid(STRANGER_UID, "com.example.stranger");
        shadowOf(app.getPackageManager()).setPackagesForUid(SHARED_UID, "org.lumen.module.test", "com.example.stranger");
    }

    private CoreGuard guard() {
        return new CoreGuard(app, Signers.set(Collections.singletonList(Signers.sha256Hex(moduleCert))));
    }

    /** Android goes on listing a package that is switched off, so the scan has to ask for the switch. Here Android itself is asked, off and on again. */
    @Test
    public void aModuleThatAndroidHasSwitchedOffIsFoundAsOff() {
        String module = "org.lumen.module.test";
        Set<String> certs = Signers.set(Collections.singletonList(Signers.sha256Hex(moduleCert)));
        android.content.pm.PackageManager pm = app.getPackageManager();
        for (int state : new int[] {android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT}) {
            pm.setApplicationEnabledSetting(module, state, 0);
            boolean on = state == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
            List<ModuleMenuPlan.Entry> found = ModuleScan.scan(app, certs);
            assertThat(found).hasSize(1);
            assertThat(found.get(0).pkg).isEqualTo(module);
            assertThat(found.get(0).on).isEqualTo(on);
            assertThat(ModuleMenu.switchedOff(app, module)).isEqualTo(!on);
        }
        assertThat(ModuleMenu.switchedOff(app, "org.lumen.module.nobody")).isFalse();
    }

    private final Map<String, Object> lastLight = new HashMap<>();

    /** The Core provider of a system package, with a "light" capability that echoes its value. */
    private void core(boolean system) {
        ProviderInfo pi = new ProviderInfo();
        pi.authority = CoreProtocol.AUTHORITY;
        pi.name = LumenCoreProvider.class.getName();
        pi.packageName = app.getPackageName();
        pi.applicationInfo = new ApplicationInfo();
        pi.applicationInfo.packageName = app.getPackageName();
        pi.applicationInfo.flags = system ? ApplicationInfo.FLAG_SYSTEM : 0;
        PackageInfo own = shadowOf(app.getPackageManager()).getInternalMutablePackageInfo(app.getPackageName());
        if (system) own.applicationInfo.flags |= ApplicationInfo.FLAG_SYSTEM;
        else own.applicationInfo.flags &= ~ApplicationInfo.FLAG_SYSTEM;
        pi.applicationInfo.flags = own.applicationInfo.flags;
        shadowOf(app.getPackageManager()).addOrUpdateProvider(pi);
        CoreHolder.moduleCerts = Signers.set(Collections.singletonList(Signers.sha256Hex(moduleCert)));
        Robolectric.setupContentProvider(LumenCoreProvider.class, CoreProtocol.AUTHORITY);
        CoreHolder.capability("light", new CoreCalls.Capability() {
            @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
                lastLight.put("client", client);
                Map<String, Object> r = new HashMap<>();
                r.put(CoreProtocol.KEY_VALUE, "set".equals(verb) ? args.get(CoreProtocol.KEY_VALUE) : -1);
                return r;
            }

            @Override public void clientGone(Object client) { gone.add(client); }
        });
    }

    private void callAs(int uid, boolean permitted) {
        ShadowBinder.setCallingUid(uid);
        if (permitted) shadowOf(app).grantPermissions(CoreProtocol.PERMISSION);
        else shadowOf(app).denyPermissions(CoreProtocol.PERMISSION);
    }

    @Test
    public void guardSortsCallersBySigner() {
        CoreGuard g = guard();
        assertThat(g.classify(MODULE_UID).module).isTrue();
        assertThat(g.classify(MODULE_UID).platform).isFalse();
        assertThat(g.classify(STRANGER_UID).trusted()).isFalse();
        assertThat(g.classify(SHARED_UID).trusted()).isFalse();          // one untrusted package in the uid: nobody
        assertThat(g.classify(12345).trusted()).isFalse();                // no package at all
        assertThat(g.classify(Process.myUid()).platform).isTrue();
    }

    @Test
    public void moduleCallsThroughTheProvider() {
        core(true);
        callAs(MODULE_UID, true);
        Bundle r = CoreClient.call(app, CoreProtocol.OP_INFO, null);
        assertThat(CoreClient.ok(r)).isTrue();
        assertThat(r.getInt(CoreProtocol.KEY_API)).isEqualTo(CoreProtocol.API);
        assertThat(r.getString(CoreProtocol.KEY_SERIAL_SHA256)).isNotNull();
        assertThat(r.getStringArray(CoreProtocol.KEY_CAPABILITIES)).asList()
                .containsExactly("control", "events", "light", "rows", "session", "settings").inOrder();
        Bundle open = new Bundle();
        open.putBinder(CoreProtocol.KEY_TOKEN, new android.os.Binder());   // the session's death token crosses the door
        assertThat(CoreClient.ok(CoreClient.call(app, CoreProtocol.CAP_SESSION + ".open", open))).isTrue();
        Bundle caps = CoreClient.call(app, CoreProtocol.OP_CAPS, null);
        assertThat(caps.getStringArray(CoreProtocol.KEY_NAMES)).asList().contains("session");
        Bundle args = new Bundle();
        args.putInt(CoreProtocol.KEY_VALUE, 420);
        Bundle set = CoreClient.call(app, "light.set", args);
        assertThat(set.getInt(CoreProtocol.KEY_VALUE)).isEqualTo(420);
        assertThat(String.valueOf(lastLight.get("client"))).contains("org.lumen.module.test");
        Bundle menu = CoreClient.call(app, CoreProtocol.OP_FEATURES, null);
        assertThat(menu.getString(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_NOT_READY);
    }

    @Test
    public void strangerIsDenied() {
        core(true);
        callAs(STRANGER_UID, true);
        Bundle r = CoreClient.call(app, CoreProtocol.OP_INFO, null);
        assertThat(CoreClient.ok(r)).isFalse();
        assertThat(r.getString(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_DENIED);
    }

    @Test
    public void moduleWithoutThePermissionIsDenied() {
        core(true);
        callAs(MODULE_UID, false);
        Bundle r = CoreClient.call(app, CoreProtocol.OP_INFO, null);
        assertThat(r.getString(CoreProtocol.KEY_ERROR)).isEqualTo(CoreProtocol.ERR_DENIED);
    }

    @Test
    public void selfNeedsNoPermission() {
        core(true);
        callAs(Process.myUid(), false);
        assertThat(CoreClient.ok(CoreClient.call(app, CoreProtocol.OP_INFO, null))).isTrue();
    }

    @Test
    public void aCoreThatIsNoSystemAppIsNeverCalled() {
        core(false);
        callAs(Process.myUid(), true);
        assertThat(CoreClient.corePackage(app)).isNull();
        assertThat(CoreClient.call(app, CoreProtocol.OP_INFO, null).getString(CoreProtocol.KEY_ERROR))
                .isEqualTo(CoreProtocol.ERR_NOT_READY);
    }

    @Test
    public void noCoreAtAll() {
        assertThat(CoreClient.corePackage(app)).isNull();
        assertThat(CoreClient.ok(CoreClient.call(app, CoreProtocol.OP_INFO, null))).isFalse();
    }

    @Test
    public void onlyPlainValuesCross() {
        Bundle b = new Bundle();
        b.putString("s", "x");
        b.putBoolean("b", true);
        b.putInt("i", 3);
        b.putLong("l", 4L);
        b.putStringArray("sa", new String[] {"a"});
        b.putIntArray("ia", new int[] {1, 2});
        b.putParcelable("rect", new Rect(1, 2, 3, 4));
        Map<String, Object> m = Bundles.toMap(b);
        assertThat(m.keySet()).containsExactly("s", "b", "i", "l", "sa", "ia");
        Bundle back = CoreClient.toBundle(m);
        assertThat(back.getString("s")).isEqualTo("x");
        assertThat(back.getIntArray("ia")).asList().containsExactly(1, 2).inOrder();
        assertThat(Bundles.toMap(null)).isEmpty();
    }

    @Test
    public void moduleCertsFromResources() {
        Set<String> none = CoreGuard.moduleCerts(app);                   // the test app has no knownCerts array
        assertThat(none).isEmpty();
    }

    @Test
    public void scanFindsNoModuleWithoutTrustedCerts() {
        assertThat(ModuleScan.scan(app, Collections.emptySet())).isEmpty();
        // a module-signed package without a rows asset is an installed module (its settings stay) that shows no row
        for (ModuleMenuPlan.Entry m : ModuleScan.scan(app, Signers.set(Collections.singletonList(Signers.sha256Hex(moduleCert))))) {
            assertThat(m.rows.rows()).isEmpty();
        }
    }
}
