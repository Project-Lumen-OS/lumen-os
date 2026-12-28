// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.Signers;

/**
 * Capability kmod over a fake unit whose root loader answers like platform/image/lumen_kmod.sh (its own host test
 * proves the shell side): every check Core makes before root is asked (the image's table, the kernel's profile, the
 * module's rows, the file against the profile and a stock vendor module, the hub), the exact request handed to the
 * loader, the loader's answers (loaded, refused, failed, blocked, its lock), unload, parameters, removal, the loads
 * after the boot and after an update. The ELF reader, the rows and the table grammar have their own tests below.
 */
class KernelModulesTest {
    static final String BANNER = "Linux version 5.15.192-android14-11-gaaaa-dirty (build-user@build-host) (clang) #1 SMP PREEMPT Thu May 21 2026";
    static final String OTHER_BANNER = "Linux version 5.15.192-android14-11-gcccc-dirty (u@h) (clang) #1 SMP PREEMPT";

    static final class FakeUnit implements KernelModules.Unit {
        final List<String> requests = new ArrayList<>();
        /** the request ids as sent (the token in each) */
        final List<String> reqs = new ArrayList<>();
        final Map<String, byte[]> assets = new LinkedHashMap<>();
        final Map<String, byte[]> hubs = new LinkedHashMap<>();
        final Map<String, String> rows = new LinkedHashMap<>();
        final Map<String, String> store = new TreeMap<>();
        final Map<String, Integer> order = new LinkedHashMap<>();
        final List<byte[]> stock = new ArrayList<>();
        final List<String> untrusted = new ArrayList<>();
        final List<String> gone = new ArrayList<>(), off = new ArrayList<>();
        String profiles, banner = BANNER;
        boolean modulesDisabled, answer = true, disabledLock;
        /** the loader's state: name -> sha256 */
        final Map<String, String> loaded = new LinkedHashMap<>();
        final List<String> blocked = new ArrayList<>();
        /** the next load answers this status ("failed oops") with a failed line for its last module */
        String failNext;
        /** what the loader says of the kernel module that failed, if that is more than its status */
        String failedLine = "";
        /** every unload answers "refused busy" and takes nothing out */
        boolean unloadRefused;
        /** nothing is kept any more */
        boolean diskFull;
        /** what Core had noted as loaded for {@link #PKG} when each request came */
        final List<String> noted = new ArrayList<>();
        long core = 100;
        /** set: ask counts {@code askInside} down and waits for {@code askRelease} */
        volatile java.util.concurrent.CountDownLatch askInside, askRelease;

        @Override public String profiles() { return profiles; }
        @Override public String banner() { return banner; }
        @Override public boolean modulesDisabled() { return modulesDisabled; }
        @Override public List<byte[]> stockModules() { return stock; }
        @Override public boolean trusted(String pkg) { return !untrusted.contains(pkg); }
        @Override public boolean installed(String pkg) { return !gone.contains(pkg); }
        @Override public boolean enabled(String pkg) { return !off.contains(pkg); }
        @Override public String rows(String pkg) { return rows.get(pkg); }
        @Override public byte[] asset(String pkg, String path) { return assets.get(pkg + "/" + path); }
        @Override public byte[] hub(String file) { return hubs.get(file); }
        @Override public int installOrder(String pkg) { return order.getOrDefault(pkg, 0); }
        @Override public long coreVersion() { return core; }
        @Override public String get(String key) { return store.get(key); }

        @Override public boolean put(String key, String value) {
            if (!diskFull) store.put(key, value);
            return !diskFull;
        }

        @Override public void remove(String key) { store.remove(key); }

        @Override public List<String> keys(String prefix) {
            List<String> out = new ArrayList<>();
            for (String k : store.keySet()) if (k.startsWith(prefix)) out.add(k);
            return out;
        }

        @Override public String ask(String req, String request, Map<String, byte[]> files) {
            java.util.concurrent.CountDownLatch in = askInside;
            if (in != null) {                                  // the root loader takes its time (up to 20 s on a unit)
                in.countDown();
                try {
                    if (!askRelease.await(120, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("never released");
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            noted.add(store.get("has." + PKG));
            reqs.add(req);
            requests.add(request.replace(req, "REQ"));
            if (!answer) return null;
            String status = "ok";
            String failed = "";
            String verb = req.substring(0, req.indexOf('-'));
            List<String[]> kos = new ArrayList<>();
            for (String l : request.split("\n")) {
                String[] w = l.split(" ");
                if ("ko".equals(w[0])) {
                    kos.add(w);
                    if (w.length == 3 && !files.containsKey(w[2])) status = "refused missing";
                }
            }
            if (disabledLock && "load".equals(verb)) {
                status = "refused disabled";
            } else if ("load".equals(verb) && failNext != null && status.equals("ok")) {
                status = failNext;
                String[] w = kos.get(kos.size() - 1);
                failed = "failed " + w[1] + " " + w[2] + " " + failNext.split(" ")[1] + "\n";
                failNext = null;
            } else if ("load".equals(verb) && status.equals("ok")) {
                for (String[] w : kos) loaded.put(w[1], w[2]);
            } else if ("unload".equals(verb) && unloadRefused) {
                status = "refused busy";
            } else if ("unload".equals(verb)) {
                for (String l : request.split("\n")) if (l.startsWith("unload ")) loaded.remove(l.substring(7));
            }
            StringBuilder r = new StringBuilder("req " + req + "\nstatus " + status + "\nprofile k64\ndisabled "
                    + (disabledLock ? 1 : 0) + "\n");
            for (Map.Entry<String, String> e : loaded.entrySet()) r.append("loaded ").append(e.getKey()).append(' ').append(e.getValue()).append('\n');
            for (String b : blocked) r.append("blocked ").append(b).append('\n');
            r.append(failed).append(failedLine);
            return r.toString();
        }
    }

    static final String PKG = "org.lumen.module.test", OTHER = "org.lumen.module.other";
    static final CoreCalls.Caller MODULE = new CoreCalls.Caller(true, false, "uid:10100 " + PKG, 10100, PKG);
    static final CoreCalls.Caller OTHER_MODULE = new CoreCalls.Caller(true, false, "uid:10101 " + OTHER, 10101, OTHER);

    final FakeUnit unit = new FakeUnit();
    final KernelModules cap = new KernelModules(unit);
    byte[] client = new TestKo().bytes();
    byte[] hub;
    String hubSha;

    KernelModulesTest() {
        TestKo h = new TestKo();
        h.modinfo.put("name", "lumen_port");
        h.modinfo.put("depends", "stock_drv");
        h.extraInfo.clear();
        h.undefined.remove("lumen_port_v1_register");
        h.versions.remove("lumen_port_v1_register");
        hub = h.bytes();
        hubSha = Signers.sha256Hex(hub);
        unit.hubs.put("lumen_port_k64.ko", hub);
        unit.stock.add(new byte[] {1, 2, 3});                       // not ELF: skipped
        unit.stock.add(TestKo.stock().bytes());
        table(true);
        rowsFor(PKG, client, "api=1 params=mode,peak");
        unit.order.put(PKG, 2);
    }

    void table(boolean withHub) {
        unit.profiles = "# test\nprofile\tk64\tarm64\t896\t834ce987\nprofile\tk32\tarm32\t576\tb3701bc2\n"
                + "kernel\tk64\t" + BANNER + "\n" + (withHub ? "hub\tk64\t1\tlumen_port_k64.ko\t" + hubSha + "\n" : "");
    }

    void rowsFor(String pkg, byte[] ko, String opts) {
        unit.assets.put(pkg + "/lumen_kmod/test_k64.ko", ko);
        unit.rows.put(pkg, "# the test module\nko lumen_test k64 lumen_kmod/test_k64.ko " + Signers.sha256Hex(ko) + " " + opts + "\n");
    }

    Map<String, Object> call(String verb, CoreCalls.Caller who, Object... kv) throws Exception {
        Map<String, Object> a = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) a.put((String) kv[i], kv[i + 1]);
        return cap.call(verb, a, who);
    }

    static Object reason(Map<String, Object> r) {
        return r.get(CoreProtocol.KEY_REFUSED) == null ? "ok" : r.get(CoreProtocol.KEY_REASON);
    }

    /** A module of another package with a hub client of its own, "lumen_other". */
    void other(int order) throws Exception {
        TestKo k = new TestKo();
        k.modinfo.put("name", "lumen_other");
        unit.assets.put(OTHER + "/lumen_kmod/o.ko", k.bytes());
        unit.rows.put(OTHER, "ko lumen_other k64 lumen_kmod/o.ko " + Signers.sha256Hex(k.bytes()) + " api=1\n");
        unit.order.put(OTHER, order);
    }

    /** One request that the loader does not answer: Core no longer knows what the loader holds. */
    void noAnswer() throws Exception {
        unit.answer = false;
        assertThat(call("load", MODULE)).containsEntry(CoreProtocol.KEY_REFUSED, true);
        unit.answer = true;
    }

    String reasonOf(TestKo k) throws Exception {
        client = k.bytes();
        rowsFor(PKG, client, "api=1");
        return (String) reason(call("load", MODULE));
    }

    // ---- the good path

    /**
     * A load holds the capability across the root loader's answer (up to 20 s): the limits every module's caps call reads
     * and the log line never wait for it (MainThreadWaits; the pattern of a user report's ANR in hdmi_audio).
     */
    @Test void theLimitsAndTheLogNeverWaitForATransaction() throws Exception {
        unit.askInside = new java.util.concurrent.CountDownLatch(1);
        unit.askRelease = new java.util.concurrent.CountDownLatch(1);
        Map<String, Runnable> main = MainThreadWaits.actions();
        List<Map<String, String>> limits = new ArrayList<>();
        main.put("limits", () -> limits.add(cap.limits()));
        main.put("verbs", cap::verbs);
        main.put("the kill switch", () -> cap.clientGone(MODULE));
        List<String> found = MainThreadWaits.check(() -> {
            try {
                call("load", MODULE);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, unit.askInside, unit.askRelease, main);
        assertThat(found).isEmpty();
        assertThat(limits.get(0)).containsEntry(CoreProtocol.KEY_PROFILE, "k64");
        assertThat(unit.loaded).containsKey("lumen_test");
    }

    @Test void loadAsksTheLoaderOnceWithTheHubFirstAndTheModulesWishes() throws Exception {
        unit.store.put("param." + PKG + ".lumen_test.mode", "200");
        Map<String, Object> r = call("load", MODULE);
        assertThat(reason(r)).isEqualTo("ok");
        assertThat(unit.requests).containsExactly("req REQ\ncore 100\nprofile k64\nmode user\n"
                + "ko lumen_port " + hubSha + " hub\n"
                + "ko lumen_test " + Signers.sha256Hex(client) + "\n"
                + "order lumen_test 2\n"
                + "param lumen_test mode 200\n");
        assertThat((String[]) r.get(CoreProtocol.KEY_STATES)).asList().containsExactly("loaded");
        assertThat((String[]) r.get(CoreProtocol.KEY_NAMES)).asList().containsExactly("lumen_test");
        assertThat(r.get(CoreProtocol.KEY_PROFILE)).isEqualTo("k64");
        assertThat(r.get(CoreProtocol.KEY_ON)).isEqualTo(true);
        assertThat(unit.store).containsEntry("want." + PKG, "1");
    }

    @Test void aModuleWithoutAHubLoadsAloneWithoutOrder() throws Exception {
        TestKo k = new TestKo();
        k.modinfo.put("depends", "");
        k.extraInfo.clear();
        k.undefined.remove("lumen_port_v1_register");
        client = k.bytes();
        rowsFor(PKG, client, "");
        assertThat(reason(call("load", MODULE))).isEqualTo("ok");
        assertThat(unit.requests.get(0)).isEqualTo("req REQ\ncore 100\nprofile k64\nmode user\nko lumen_test "
                + Signers.sha256Hex(client) + "\n");
    }

    @Test void anArm32ProfileTakesAnArm32Module() throws Exception {
        unit.profiles = "profile\tk32\tarm32\t576\tb3701bc2\nkernel\tk32\t" + BANNER + "\n";
        TestKo k = new TestKo().arm32();
        k.thisModule = 576;
        k.modinfo.put("depends", "");
        k.modinfo.put("vermagic", "5.15.189 SMP preempt mod_unload modversions ARMv7 p2v8 ");
        k.extraInfo.clear();
        k.undefined.remove("lumen_port_v1_register");
        k.versions.remove("lumen_port_v1_register");
        k.versions.put("module_layout", 0xb3701bc2L);
        TestKo s = TestKo.stock().arm32();
        s.thisModule = 576;
        s.versions.put("module_layout", 0xb3701bc2L);
        s.modinfo.put("vermagic", "5.15.189-x SMP preempt mod_unload modversions ARMv7 p2v8 ");
        unit.stock.clear();
        unit.stock.add(s.bytes());
        unit.assets.put(PKG + "/lumen_kmod/test_k32.ko", k.bytes());
        unit.rows.put(PKG, "ko lumen_test k32 lumen_kmod/test_k32.ko " + Signers.sha256Hex(k.bytes()) + "\n");
        assertThat(reason(call("load", MODULE))).isEqualTo("ok");
        assertThat(unit.requests.get(0)).contains("profile k32\n");
    }

    // ---- the unit

    @Test void noLoaderNoProfileNoBuildModulesDisabled() throws Exception {
        unit.banner = OTHER_BANNER;
        assertThat(reason(call("load", MODULE))).isEqualTo("no_profile");
        assertThat(call("info", MODULE).get(CoreProtocol.KEY_REASON)).isEqualTo("no_profile");
        unit.banner = BANNER;
        unit.modulesDisabled = true;
        assertThat(reason(call("load", MODULE))).isEqualTo("modules_disabled");
        unit.modulesDisabled = false;
        unit.rows.put(PKG, "ko lumen_test k32 lumen_kmod/test_k64.ko " + Signers.sha256Hex(client) + "\n");
        assertThat(reason(call("load", MODULE))).isEqualTo("no_build");
        unit.rows.put(PKG, "ko lumen_test k64 lumen_kmod/test_k64.ko nothex\n");
        assertThat(reason(call("load", MODULE))).isEqualTo("no_build");
        unit.profiles = "profile\tk64\tarm64\t896\n";
        assertThat(reason(call("load", MODULE))).isEqualTo("no_loader");
        unit.profiles = null;
        assertThat(reason(call("load", MODULE))).isEqualTo("no_loader");
        assertThat(call("info", MODULE).get(CoreProtocol.KEY_REASON)).isEqualTo("no_loader");
        assertThat(unit.requests).isEmpty();
    }

    @Test void onlyATrustedModuleMayAsk() throws Exception {
        CoreCalls.Caller platform = new CoreCalls.Caller(false, true, "uid:1000 store", 1000, "org.lumen.store");
        assertThat(reason(call("load", platform))).isEqualTo("caller");
        assertThat(reason(call("unload", platform))).isEqualTo("caller");
        assertThat(reason(call("param", platform, "name", "lumen_test", "key", "mode", "value", "1"))).isEqualTo("caller");
        assertThat(reason(cap.call("info", null, "x"))).isEqualTo("caller");
        unit.untrusted.add(PKG);
        assertThat(reason(call("load", MODULE))).isEqualTo("caller");
        assertThat(cap.call("nope", null, MODULE)).isNull();
        assertThat(unit.requests).isEmpty();
    }

    // ---- the file

    @Test void everyFileCheckRefusesBeforeRoot() throws Exception {
        TestKo k;
        k = new TestKo(); k.machine = KoFile.EM_ARM;
        assertThat(reasonOf(k)).isEqualTo("arch");
        k = new TestKo().arm32();
        assertThat(reasonOf(k)).isEqualTo("arch");
        k = new TestKo(); k.thisModule = 1024;
        assertThat(reasonOf(k)).isEqualTo("struct_module");
        k = new TestKo(); k.versions.put("module_layout", 0xe86f8b4bL);
        assertThat(reasonOf(k)).isEqualTo("module_layout");
        k = new TestKo(); k.versions.remove("module_layout");
        assertThat(reasonOf(k)).isEqualTo("module_layout");
        k = new TestKo(); k.modinfo.put("vermagic", "5.15.192-x SMP preempt mod_unload aarch64");
        assertThat(reasonOf(k)).isEqualTo("vermagic");
        k = new TestKo(); k.modinfo.remove("vermagic");
        assertThat(reasonOf(k)).isEqualTo("vermagic");
        k = new TestKo(); k.modinfo.put("name", "other_name");
        assertThat(reasonOf(k)).isEqualTo("name");
        k = new TestKo(); k.modinfo.put("license", "Proprietary");
        assertThat(reasonOf(k)).isEqualTo("license");
        k = new TestKo(); k.modinfo.put("depends", "lumen_port,kdrv_xc");
        assertThat(reasonOf(k)).isEqualTo("vendor_import");
        k = new TestKo(); k.extraInfo.add("import_ns=VENDOR_NS");
        assertThat(reasonOf(k)).isEqualTo("namespace");
        k = new TestKo(); k.undefined.add("lumen_port_v2_register");
        assertThat(reasonOf(k)).isEqualTo("api");
        k = new TestKo(); k.modinfo.put("depends", "");
        assertThat(reasonOf(k)).isEqualTo("api");
        assertThat(unit.requests).isEmpty();
        assertThat((String[]) call("info", MODULE).get(CoreProtocol.KEY_STATES)).asList().containsExactly("failed");
    }

    @Test void aModuleWithoutAHubApiMayNotImportTheHub() throws Exception {
        rowsFor(PKG, client, "");                                   // no api= in its row
        assertThat(reason(call("load", MODULE))).isEqualTo("vendor_import");
        TestKo k = new TestKo();
        k.modinfo.put("depends", "");
        client = k.bytes();
        rowsFor(PKG, client, "");
        assertThat(reason(call("load", MODULE))).isEqualTo("namespace");
        k.extraInfo.clear();
        client = k.bytes();
        rowsFor(PKG, client, "");
        assertThat(reason(call("load", MODULE))).isEqualTo("api");
    }

    @Test void shaElfAndMissingFile() throws Exception {
        unit.assets.put(PKG + "/lumen_kmod/test_k64.ko", new TestKo().bytes());
        unit.rows.put(PKG, "ko lumen_test k64 lumen_kmod/test_k64.ko " + "0".repeat(64) + " api=1\n");
        assertThat(reason(call("load", MODULE))).isEqualTo("sha");
        byte[] junk = {0x7f, 'E', 'L', 'F', 9};
        unit.assets.put(PKG + "/lumen_kmod/test_k64.ko", junk);
        unit.rows.put(PKG, "ko lumen_test k64 lumen_kmod/test_k64.ko " + Signers.sha256Hex(junk) + " api=1\n");
        assertThat(reason(call("load", MODULE))).isEqualTo("elf");
        unit.assets.clear();
        assertThat(reason(call("load", MODULE))).isEqualTo("missing");
        assertThat(unit.requests).isEmpty();
    }

    @Test void theStockReferenceMustBeOfThisKernel() throws Exception {
        unit.stock.clear();
        assertThat(reason(call("load", MODULE))).isEqualTo("reference");
        TestKo s = TestKo.stock();
        s.versions.put("module_layout", 0xe86f8b4bL);                // a stock module of another kernel only
        unit.stock.add(s.bytes());
        assertThat(reason(call("load", MODULE))).isEqualTo("reference");
        TestKo t = TestKo.stock();
        t.modinfo.put("vermagic", "5.15.192-x SMP preempt mod_unload modversions aarch64 extra");
        unit.stock.add(t.bytes());                                   // the right kernel, another vermagic tail
        assertThat(reason(call("load", MODULE))).isEqualTo("hub_vermagic");
        unit.stock.clear();
        unit.stock.add(TestKo.stock().bytes());
        rowsFor(PKG, new TestKo().bytes(), "");                      // no hub: the reference is still needed
        unit.stock.clear();
        assertThat(reason(call("load", MODULE))).isEqualTo("reference");
        assertThat(unit.requests).isEmpty();
    }

    @Test void theHubOfTheImage() throws Exception {
        table(false);
        assertThat(reason(call("load", MODULE))).isEqualTo("no_hub");
        table(true);
        unit.hubs.clear();
        assertThat(reason(call("load", MODULE))).isEqualTo("no_hub");
        unit.hubs.put("lumen_port_k64.ko", new TestKo().bytes());     // another file than the table's sha256
        assertThat(reason(call("load", MODULE))).isEqualTo("no_hub");
        unit.hubs.put("lumen_port_k64.ko", hub);
        rowsFor(PKG, client, "api=2");
        assertThat(reason(call("load", MODULE))).isEqualTo("no_hub");
        TestKo badHub = new TestKo();
        badHub.modinfo.put("name", "lumen_port");
        badHub.thisModule = 1024;
        byte[] bh = badHub.bytes();
        unit.hubs.put("lumen_port_k64.ko", bh);
        hubSha = Signers.sha256Hex(bh);
        table(true);
        rowsFor(PKG, client, "api=1");
        assertThat(reason(call("load", MODULE))).isEqualTo("hub_struct_module");
        assertThat(unit.requests).isEmpty();
    }

    @Test void twoRowsWithTwoHubApisAreRefused() throws Exception {
        TestKo k2 = new TestKo();
        k2.modinfo.put("name", "lumen_two");
        unit.assets.put(PKG + "/lumen_kmod/two.ko", k2.bytes());
        unit.rows.put(PKG, unit.rows.get(PKG) + "ko lumen_two k64 lumen_kmod/two.ko " + Signers.sha256Hex(k2.bytes()) + " api=2\n");
        assertThat(reason(call("load", MODULE))).isEqualTo("api");
    }

    // ---- the loader's answers

    /** The loader has one reason for the request and a closer one for the kernel module that failed: the module reads that one. */
    @Test void aFailedKernelModuleHasItsOwnReason() throws Exception {
        unit.failNext = "failed oops";
        unit.failedLine = "failed lumen_test " + Signers.sha256Hex(client) + " cfi\n";
        Map<String, Object> r = call("load", MODULE);
        assertThat(reason(r)).isEqualTo("oops");
        assertThat((String[]) r.get(CoreProtocol.KEY_REASONS)).asList().containsExactly("cfi");
    }

    @Test void theLoadersRefusalOrFailureIsTheAnswer() throws Exception {
        unit.failNext = "failed oops";
        Map<String, Object> r = call("load", MODULE);
        assertThat(reason(r)).isEqualTo("oops");
        assertThat((String[]) r.get(CoreProtocol.KEY_STATES)).asList().containsExactly("failed");
        assertThat((String[]) r.get(CoreProtocol.KEY_REASONS)).asList().containsExactly("oops");
        assertThat(unit.store).doesNotContainKey("want." + PKG);
        assertThat(reason(call("load", MODULE))).isEqualTo("ok");
        assertThat((String[]) call("info", MODULE).get(CoreProtocol.KEY_REASONS)).asList().containsExactly("");
        unit.answer = false;
        assertThat(reason(call("load", MODULE))).isEqualTo("loader");
    }

    @Test void blockedAndDisabledComeFromTheLoader() throws Exception {
        unit.blocked.add("lumen_test " + Signers.sha256Hex(client));
        unit.disabledLock = true;
        Map<String, Object> r = call("load", MODULE);
        assertThat(reason(r)).isEqualTo("disabled");
        assertThat((String[]) r.get(CoreProtocol.KEY_STATES)).asList().containsExactly("blocked");
        assertThat(call("info", MODULE).get(CoreProtocol.KEY_REASON)).isEqualTo("disabled");
    }

    @Test void resultParsing() {
        assertThat(KernelModules.Result.parse(null, "load-1")).isNull();
        assertThat(KernelModules.Result.parse("req load-2\nstatus ok\n", "load-1")).isNull();
        assertThat(KernelModules.Result.parse("req load-1\n", "load-1")).isNull();
        KernelModules.Result r = KernelModules.Result.parse("req load-1\nstatus failed cfi\ndisabled 1\nloaded a "
                + "b\nloaded bad\nblocked x y\nfailed m s cfi\nfailed short\nnoise here\n", "load-1");
        assertThat(r.ok()).isFalse();
        assertThat(r.reason()).isEqualTo("cfi");
        assertThat(r.disabled).isTrue();
        assertThat(r.loaded).containsExactly("a", "b");
        assertThat(r.blocked).containsExactly("x y");
        assertThat(r.failed).containsExactly("m", "cfi");
        assertThat(KernelModules.Result.parse("req l-1\nstatus refused\n", "l-1").reason()).isEqualTo("loader");
        assertThat(KernelModules.Result.parse("req l-1\nstatus refused Bad-Word\n", "l-1").reason()).isEqualTo("loader");
        assertThat(KernelModules.Result.parse("req l-1\nstatus ok\ndisabled 0\n", "l-1").disabled).isFalse();
    }

    // ---- edges the mutation run found

    @Test void aHubClientAndAKernelOnlyModuleOfOnePackageLoadTogether() throws Exception {
        TestKo k2 = new TestKo();
        k2.modinfo.put("name", "lumen_plain");
        k2.modinfo.put("depends", "");
        k2.extraInfo.clear();
        k2.undefined.remove("lumen_port_v1_register");
        k2.versions.remove("lumen_port_v1_register");
        byte[] b2 = k2.bytes();
        unit.assets.put(PKG + "/lumen_kmod/plain.ko", b2);
        unit.rows.put(PKG, unit.rows.get(PKG) + "ko lumen_plain k64 lumen_kmod/plain.ko " + Signers.sha256Hex(b2) + "\n");
        assertThat(reason(call("load", MODULE))).isEqualTo("ok");
        assertThat(unit.requests).containsExactly("req REQ\ncore 100\nprofile k64\nmode user\n"
                + "ko lumen_port " + hubSha + " hub\n"
                + "ko lumen_test " + Signers.sha256Hex(client) + "\n"
                + "ko lumen_plain " + Signers.sha256Hex(b2) + "\n"
                + "order lumen_test 2\norder lumen_plain 2\n");
    }

    @Test void noInstallOrderNoOrderLine() throws Exception {
        unit.order.put(PKG, 0);
        assertThat(reason(call("load", MODULE))).isEqualTo("ok");
        assertThat(unit.requests.get(0)).doesNotContain("order");
    }

    @Test void theLoadersRefusalIsEveryRowsReasonAndNothingStaysBlockedOnceItLifts() throws Exception {
        assertThat((String[]) call("info", MODULE).get(CoreProtocol.KEY_STATES)).asList().containsExactly("off");
        unit.disabledLock = true;
        Map<String, Object> r = call("load", MODULE);
        assertThat((String[]) r.get(CoreProtocol.KEY_REASONS)).asList().containsExactly("disabled");
        assertThat((String[]) r.get(CoreProtocol.KEY_STATES)).asList().containsExactly("failed");
        unit.disabledLock = false;
        unit.blocked.add("lumen_test " + Signers.sha256Hex(client));
        noAnswer();
        assertThat((String[]) call("unload", MODULE).get(CoreProtocol.KEY_STATES)).asList().containsExactly("blocked");
        unit.blocked.clear();
        noAnswer();
        assertThat((String[]) call("unload", MODULE).get(CoreProtocol.KEY_STATES)).asList().containsExactly("failed");
        assertThat(reason(call("load", MODULE))).isEqualTo("ok");
        assertThat((String[]) call("info", MODULE).get(CoreProtocol.KEY_REASONS)).asList().containsExactly("");
    }

    @Test void unloadAndParameterAnswersCarryTheStatesAndNeedAProfile() throws Exception {
        call("load", MODULE);
        Map<String, Object> p = call("param", MODULE, "name", "lumen_test", "key", "mode", "value", "7");
        assertThat(reason(p)).isEqualTo("ok");
        assertThat((String[]) p.get(CoreProtocol.KEY_STATES)).asList().containsExactly("loaded");
        Map<String, Object> u = call("unload", MODULE);
        assertThat(reason(u)).isEqualTo("ok");
        assertThat((String[]) u.get(CoreProtocol.KEY_STATES)).asList().containsExactly("off");
        unit.banner = OTHER_BANNER;
        unit.requests.clear();
        assertThat(reason(call("unload", MODULE))).isEqualTo("no_profile");
        assertThat(unit.requests).isEmpty();
    }

    @Test void bootLoadFollowsTheInstallOrderNotTheNames() throws Exception {
        other(3);                                                     // installed after PKG (2), named before it
        unit.store.put("want." + PKG, "1");
        unit.store.put("want." + OTHER, "1");
        assertThat(cap.bootLoad()).containsExactly(PKG + " ok", OTHER + " ok").inOrder();
    }

    @Test void everyRequestHasItsOwnToken() throws Exception {
        call("load", MODULE);
        call("unload", MODULE);
        call("load", MODULE);
        assertThat(unit.reqs).hasSize(3);
        assertThat(new java.util.HashSet<>(unit.reqs)).hasSize(3);
        for (String q : unit.reqs) assertThat(q).matches("(load|unload)-[0-9a-z]+-[1-9][0-9]*");
        unit.reqs.clear();
        for (int start = 0; start < 2; start++) new KernelModules(unit).call("load", new LinkedHashMap<>(), MODULE);      // Core starts again and counts from 1:
        assertThat(unit.reqs.get(0)).isNotEqualTo(unit.reqs.get(1));                       // the loader's last answer is still there, and not its answer
    }

    @Test void koFileRefusesEveryCutAndOnlyEverSaysBad() throws Exception {
        for (TestKo k : new TestKo[] {new TestKo(), new TestKo().arm32()}) {
            byte[] b = k.bytes();
            KoFile.parse(b);
            for (int n = 0; n < b.length; n++) {
                byte[] cut = Arrays.copyOf(b, n);
                assertThrows(KoFile.Bad.class, () -> KoFile.parse(cut), "cut at " + n);
            }
            for (int i = 0; i < b.length; i++) {
                for (int v : new int[] {0, 0x7f, 0x80, 0xff}) {
                    byte[] c = b.clone();
                    c[i] = (byte) v;
                    try {
                        KoFile.parse(c);
                    } catch (KoFile.Bad expected) {
                        // refused: the only way a broken file may end
                    }
                }
            }
        }
    }

    @Test void koFileReadsWholeWords() throws Exception {
        byte[] b = new TestKo().bytes();
        byte[] t = b.clone();
        t[17] = 1;                                                    // e_type 0x0101: no relocatable module
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(t));
        byte[] m = b.clone();
        m[19] = 1;                                                    // e_machine 0x01b7
        assertThat(KoFile.parse(m).machine).isEqualTo(0x1b7);
        byte[] o = b.clone();
        o[0x2c] = 1;                                                  // section headers past 4 GiB
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(o));
    }

    /** Whatever section ends the file: its last byte is read, and nothing is read behind it. */
    @Test void koFileReadsUpToTheLastByte() throws Exception {
        for (int last = 0; last <= 6; last++) {
            for (TestKo k : new TestKo[] {new TestKo(), new TestKo().arm32()}) {
                k.last = last;
                KoFile f = KoFile.parse(k.bytes());
                assertThat(f.crc("printk")).isEqualTo(0x22222222L);
                assertThat(f.infos("import_ns")).containsExactly("LUMEN_PORT");
                assertThat(f.undefined()).containsExactly("lumen_port_v1_register", "printk").inOrder();
                if (last == 4) continue;                              // of the struct module only the size is asked
                byte[] b = k.bytes();
                assertThrows(KoFile.Bad.class, () -> KoFile.parse(Arrays.copyOf(b, b.length - 1)), "section " + last);
            }
        }
        TestKo none = new TestKo();                                   // no byte of a section at the very end is no error
        none.modinfo.clear();
        none.extraInfo.clear();
        none.last = 2;
        assertThat(KoFile.parse(none.bytes()).info("name")).isNull();
    }

    /** The kernel compares an unsigned long: a checksum that is right only in its low half is another one. */
    @Test void koFileReadsAWholeChecksum() throws Exception {
        TestKo k = new TestKo();
        k.versions.put("module_layout", 0x1834ce987L);
        assertThat(KoFile.parse(k.bytes()).crc("module_layout")).isEqualTo(0x1834ce987L);
        assertThat(reasonOf(k)).isEqualTo(CoreProtocol.KMOD_MODULE_LAYOUT);
    }

    /** A name has to end inside of its table, also when a 0 of the next part follows. */
    @Test void koFileNamesEndWhereTheyBelong() throws Exception {
        for (TestKo k : new TestKo[] {new TestKo(), new TestKo().arm32()}) {
            String fits = "s".repeat(KoFile.VERSION_ENTRY - (k.is64 ? 8 : 4) - 1);
            k.versions.put(fits, 7L);
            assertThat(KoFile.parse(k.bytes()).crc(fits)).isEqualTo(7L);
            k.versions.remove(fits);
            k.versions.put(fits + "s", 7L);
            k.versions.put("after", 0x100L);                          // its lowest byte is 0
            assertThrows(KoFile.Bad.class, () -> KoFile.parse(k.bytes()));
        }
    }

    @Test void koFileInfoIsAKeyAndAValue() throws Exception {
        TestKo k = new TestKo();
        k.extraInfo.addAll(Arrays.asList("=nobody", "alone", "", "url=a=b"));
        KoFile f = KoFile.parse(k.bytes());
        assertThat(f.infos("")).isEmpty();
        assertThat(f.info("alone")).isNull();
        assertThat(f.info("url")).isEqualTo("a=b");
        k.modinfo.put("vermagic", " SMP preempt");                     // a release that is empty
        assertThat(KoFile.parse(k.bytes()).vermagicTail()).isEqualTo(" SMP preempt");
        k.modinfo.put("depends", "lumen_port,,stock_drv");
        assertThat(KoFile.parse(k.bytes()).depends()).containsExactly("lumen_port", "stock_drv").inOrder();
    }

    /** Core reads a whole file into memory first, and no more than this. */
    @Test void koFileUpToItsLimits() throws Exception {
        assertThat(KoFile.parse(Arrays.copyOf(new TestKo().bytes(), KoFile.MAX_BYTES)).info("name")).isEqualTo("lumen_test");
        TestKo k = new TestKo();
        k.spare = KoFile.MAX_SECTIONS - 7;
        assertThat(KoFile.parse(k.bytes()).info("name")).isEqualTo("lumen_test");
        k.spare++;
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(k.bytes()));
    }

    /** The section of the names is given by its number: one past the table is no section, and so is the first past it. */
    @Test void koFileSectionsByTheirNumber() throws Exception {
        byte[] good = new TestKo().bytes();
        for (int at : new int[] {0x3e, (good[0x28] & 0xff | (good[0x29] & 0xff) << 8) + 5 * 64 + 0x28}) {      // e_shstrndx, the symtab's sh_link
            for (int n : new int[] {7, 200}) {
                byte[] b = good.clone();
                b[at] = (byte) n;
                assertThrows(KoFile.Bad.class, () -> KoFile.parse(b), at + " = " + n);
            }
        }
    }

    // ---- unload, parameters, removal

    @Test void unloadTakesTheModulesOutAndTheHubWhenNothingElseNeedsIt() throws Exception {
        call("load", MODULE);
        other(3);
        call("load", OTHER_MODULE);
        unit.requests.clear();
        Map<String, Object> r = call("unload", MODULE);
        assertThat(reason(r)).isEqualTo("ok");
        assertThat(unit.requests).containsExactly("req REQ\ncore 100\nprofile k64\nmode user\nunload lumen_test\n");
        assertThat(unit.store).doesNotContainKey("want." + PKG);
        call("load", MODULE);
        call("unload", OTHER_MODULE);
        unit.requests.clear();
        call("unload", MODULE);
        assertThat(unit.requests).hasSize(1);
        assertThat(unit.requests.get(0)).endsWith("unload lumen_test\nunload lumen_port\n");
        unit.requests.clear();
        call("unload", MODULE);                                     // nothing is loaded, and Core knows it
        assertThat(unit.requests).isEmpty();
    }

    @Test void parametersOnlyDeclaredOnlyLoadedAndKeptForTheNextLoad() throws Exception {
        assertThat(reason(call("param", MODULE, "name", "lumen_test", "key", "mode", "value", "340"))).isEqualTo("not_loaded");
        assertThat(unit.store).containsEntry("param." + PKG + ".lumen_test.mode", "340");
        assertThat(reason(call("param", MODULE, "name", "lumen_test", "key", "nokey", "value", "1"))).isEqualTo("param");
        assertThat(reason(call("param", MODULE, "name", "other", "key", "mode", "value", "1"))).isEqualTo("param");
        assertThat(reason(call("param", MODULE, "name", "lumen_test", "key", "mode", "value", "a b"))).isEqualTo("param");
        assertThat(reason(call("param", MODULE, "name", "lumen_test", "key", "mode"))).isEqualTo("param");
        call("load", MODULE);
        assertThat(unit.requests.get(unit.requests.size() - 1)).contains("param lumen_test mode 340\n");
        unit.requests.clear();
        assertThat(reason(call("param", MODULE, "name", "lumen_test", "key", "peak", "value", "off"))).isEqualTo("ok");
        assertThat(unit.requests).containsExactly("req REQ\ncore 100\nprofile k64\nmode user\nparam lumen_test peak off\n");
        unit.store.put("param." + PKG + ".lumen_test.mode", "bad value");
        unit.requests.clear();
        call("load", MODULE);
        assertThat(unit.requests.get(0)).doesNotContain("param lumen_test mode");
        unit.banner = OTHER_BANNER;
        assertThat(reason(call("param", MODULE, "name", "lumen_test", "key", "mode", "value", "1"))).isEqualTo("no_profile");
    }

    @Test void severalParametersGoInOneRequestAndAreCheckedBeforeOneIsKept() throws Exception {
        call("load", MODULE);
        unit.requests.clear();
        String[] keys = {"mode", "peak"};
        assertThat(reason(call("param", MODULE, "name", "lumen_test", "keys", keys, "values", new String[] {"3", "3405"}))).isEqualTo("ok");
        assertThat(unit.requests).containsExactly("req REQ\ncore 100\nprofile k64\nmode user\n"
                + "param lumen_test mode 3\nparam lumen_test peak 3405\n");
        assertThat(unit.store).containsAtLeast("param." + PKG + ".lumen_test.mode", "3", "param." + PKG + ".lumen_test.peak", "3405");
        unit.requests.clear();
        Object[][] refused = {
                {"keys", new String[] {"mode", "nokey"}, "values", new String[] {"4", "4"}},
                {"keys", keys, "values", new String[] {"4", "a b"}},
                {"keys", keys, "values", new String[] {"4"}},
                {"keys", keys, "values", new String[] {"4", null}},
                {"keys", new String[] {"mode", null}, "values", new String[] {"4", "4"}},
                {"keys", new String[] {"mode", "mode"}, "values", new String[] {"4", "5"}},
                {"keys", new String[0], "values", new String[0]},
                {"keys", keys},
                {"values", new String[] {"4", "4"}},
                {"keys", "mode", "values", "4"}};
        for (Object[] a : refused) {
            assertThat(reason(call("param", MODULE, "name", "lumen_test", a[0], a[1], a.length > 2 ? a[2] : "x", a.length > 2 ? a[3] : "x")))
                    .isEqualTo("param");
        }
        assertThat(unit.store).containsAtLeast("param." + PKG + ".lumen_test.mode", "3", "param." + PKG + ".lumen_test.peak", "3405");
        assertThat(unit.requests).isEmpty();
    }

    /** Lumen HDR sets eight parameters: each was two requests to the loader, also while its kernel module was not loaded. */
    @Test void theStateIsAskedOnlyWhileItIsNotKnown() throws Exception {
        String state = "req REQ\ncore 100\nprofile k64\nmode auto\n";
        for (String v : new String[] {"1", "2", "3"}) call("param", MODULE, "name", "lumen_test", "key", "mode", "value", v);
        assertThat(unit.requests).containsExactly(state);           // Core has just started
        call("load", MODULE);
        unit.requests.clear();
        for (String v : new String[] {"4", "5"}) call("param", MODULE, "name", "lumen_test", "key", "mode", "value", v);
        assertThat(unit.requests).hasSize(2);
        assertThat(unit.requests).doesNotContain(state);
        noAnswer();
        unit.requests.clear();
        assertThat(reason(call("param", MODULE, "name", "lumen_test", "key", "mode", "value", "6"))).isEqualTo("ok");
        assertThat(unit.requests).hasSize(2);
        assertThat(unit.requests.get(0)).isEqualTo(state);
    }

    // ---- the wait for the loader's answer

    /** Init and the root loader of an image on a clock of their own: a start while the loader ends is ignored. */
    static final class Loader {
        final long busyUntil, takes;
        long now = 1_000_000L, answerAt = Long.MAX_VALUE;
        final List<Long> set = new ArrayList<>();

        Loader(long busy, long takes) {
            this.busyUntil = now + busy;
            this.takes = takes;
        }

        boolean await() {
            long start = now;
            return KernelModules.await(() -> {
                set.add(now - start);
                if (now >= busyUntil && answerAt == Long.MAX_VALUE) answerAt = now + takes;
            }, () -> now >= answerAt, () -> now, ms -> now += ms);
        }
    }

    @Test void aRequestThatTheLoaderMissedIsSetAgainSoon() {
        Loader ends = new Loader(20, 300);                          // the loader of the older images is just ending
        long start = ends.now;
        assertThat(ends.await()).isTrue();
        assertThat(ends.set).containsExactly(0L, 500L).inOrder();
        assertThat(ends.now - start).isEqualTo(800L);
        Loader free = new Loader(0, 300);
        assertThat(free.await()).isTrue();
        assertThat(free.set).containsExactly(0L);
    }

    @Test void aLongTransactionIsWaitedForAndALoaderThatNeverAnswersIsGivenUp() {
        Loader slow = new Loader(0, 19_900);
        assertThat(slow.await()).isTrue();
        assertThat(slow.set).hasSize(40);                           // init ignores each of them while the loader works
        Loader none = new Loader(0, 60_000);
        long start = none.now;
        assertThat(none.await()).isFalse();
        assertThat(none.now - start).isEqualTo(20_000L);
    }

    @Test void removalTakesTheModulesOutAndForgetsTheWishes() throws Exception {
        unit.store.put("param." + PKG + ".lumen_test.mode", "200");
        call("load", MODULE);
        String rows = unit.rows.remove(PKG);                        // Android tells it when the package and its files are gone
        cap.removed(PKG);
        assertThat(unit.loaded).isEmpty();
        assertThat(unit.store.keySet()).isEmpty();
        unit.rows.put(PKG, rows);
        noAnswer();
        unit.answer = false;
        unit.requests.clear();
        cap.removed(PKG);                                           // no answer: nothing thrown
        cap.clientGone(MODULE);                                     // a process death changes nothing
        assertThat(unit.requests).containsExactly("req REQ\ncore 100\nprofile k64\nmode auto\n");      // only the state asked
    }

    final DvBlackCapTest.Later later = new DvBlackCapTest.Later();

    /** The package goes as Android tells it: its files are gone too. */
    private void removed(KernelModules c) {
        unit.rows.remove(PKG);
        unit.gone.add(PKG);
        c.removed(PKG);
    }

    private Object load(KernelModules c) throws Exception { return reason(c.call("load", new LinkedHashMap<>(), MODULE)); }

    /** Switched off, its modules go out and its wishes stay; on again they are back. */
    @Test void aModuleThatIsSwitchedOffKeepsItsWish() throws Exception {
        KernelModules c = new KernelModules(unit, later);
        load(c);
        unit.off.add(PKG);
        c.off(PKG);
        assertThat(unit.loaded).doesNotContainKey("lumen_test");
        assertThat(c.bootLoad()).isEmpty();
        c.updated(PKG);                                             // an update of its package while it is off
        assertThat(unit.loaded).doesNotContainKey("lumen_test");
        assertThat(load(c)).isEqualTo("caller");                    // and a last call of the module itself
        assertThat(unit.loaded).doesNotContainKey("lumen_test");
        unit.off.remove(PKG);
        assertThat(c.bootLoad()).containsExactly(PKG + " ok");
        assertThat(unit.loaded).containsKey("lumen_test");
    }

    /** The loader does not answer when the package goes: its wishes are forgotten, and what may still be in the kernel is not. */
    @Test void aRemovalWithoutAnAnswerIsAskedAgain() throws Exception {
        KernelModules c = new KernelModules(unit, later);
        unit.store.put("param." + PKG + ".lumen_test.mode", "200");
        load(c);
        unit.answer = false;
        removed(c);
        assertThat(unit.store).containsExactly("has." + PKG, "lumen_test");
        assertThat(unit.loaded).containsKey("lumen_test");
        assertThat(later.pass(6_000)).containsExactly(5L);
        unit.answer = true;
        assertThat(later.pass(100_000)).containsExactly(15L);
        assertThat(unit.loaded).isEmpty();
        assertThat(unit.store).isEmpty();
        assertThat(later.jobs).isEmpty();
    }

    /** Off without an answer is not off: the module hears so each time, and the note stays. */
    @Test void anUnloadWithoutAnAnswerIsNoSuccess() throws Exception {
        call("load", MODULE);
        unit.answer = false;
        for (int k = 0; k < 2; k++) assertThat(reason(call("unload", MODULE))).isEqualTo("loader");
        assertThat(unit.store).containsExactly("has." + PKG, "lumen_test");
    }

    /** A loader that refuses for good is not started for ever. The next Core asks once more. */
    @Test void aRefusedUnloadIsAskedAgainForFiveMinutesAndByTheNextCore() throws Exception {
        KernelModules c = new KernelModules(unit, later);
        load(c);
        unit.unloadRefused = true;
        assertThat(reason(c.call("unload", new LinkedHashMap<>(), MODULE))).isEqualTo("busy");
        assertThat(unit.store).containsExactly("has." + PKG, "lumen_test");
        assertThat(later.pass(1_000_000)).containsExactly(5L, 15L, 35L, 75L, 155L, 315L).inOrder();
        assertThat(later.jobs).isEmpty();
        assertThat(unit.store).containsExactly("has." + PKG, "lumen_test");
        unit.unloadRefused = false;
        assertThat(new KernelModules(unit).bootLoad()).isEmpty();
        assertThat(unit.loaded).isEmpty();
        assertThat(unit.store).isEmpty();
    }

    /** The user puts the module back before the next try: what it has loaded now is its own. */
    @Test void aModuleThatIsBackKeepsWhatItLoads() throws Exception {
        KernelModules c = new KernelModules(unit, later);
        load(c);
        unit.unloadRefused = true;
        String rows = unit.rows.get(PKG);
        removed(c);
        unit.unloadRefused = false;
        unit.rows.put(PKG, rows);
        unit.gone.clear();
        assertThat(load(c)).isEqualTo("ok");
        int asked = unit.requests.size();
        later.pass(1_000_000);
        assertThat(unit.loaded).containsKey("lumen_test");
        assertThat(unit.requests).hasSize(asked);
        assertThat(unit.store).containsExactly("has." + PKG, "lumen_test", "want." + PKG, "1");
    }

    /** Core may die while the loader works, and then only this note tells what is in. */
    @Test void whatIsLoadedIsNotedBefore() throws Exception {
        call("load", MODULE);
        assertThat(unit.noted).containsExactly("lumen_test");
        call("unload", MODULE);
        assertThat(unit.noted).containsExactly("lumen_test", "lumen_test");
        assertThat(unit.store).isEmpty();
        unit.diskFull = true;
        unit.requests.clear();
        assertThat(reason(call("load", MODULE))).isEqualTo("loader");
        assertThat(unit.requests).isEmpty();
    }

    @Test void aLoadThatTheLoaderRefusesLeavesNoNote() throws Exception {
        unit.failNext = "failed oops";
        call("load", MODULE);
        assertThat(unit.store).isEmpty();
    }

    /** The module has heard that nothing is loaded, and the loader did it all the same. */
    @Test void aLoadWithoutAnAnswerIsTakenBack() throws Exception {
        KernelModules c = new KernelModules(unit, later);
        unit.answer = false;
        assertThat(load(c)).isEqualTo("loader");
        unit.loaded.put("lumen_port", hubSha);
        unit.loaded.put("lumen_test", Signers.sha256Hex(client));
        unit.answer = true;
        assertThat(later.pass(100_000)).containsExactly(5L);
        assertThat(unit.loaded).isEmpty();
        assertThat(unit.store).isEmpty();
    }

    /** The other module stays, and the hub that it needs. */
    @Test void removalLeavesTheKernelModulesOfAnotherPackage() throws Exception {
        other(1);
        call("load", MODULE);
        cap.load(OTHER, false);
        unit.rows.remove(PKG);
        cap.removed(PKG);
        assertThat(unit.loaded.keySet()).containsExactly("lumen_port", "lumen_other");
        unit.rows.remove(OTHER);
        cap.removed(OTHER);
        assertThat(unit.loaded).isEmpty();
    }

    /** Nobody heard of the removal, because no Core was there: the next one forgets the wish, or the module would load by itself when it is installed again. */
    @Test void aModuleThatWentWhileCoreWasAway() throws Exception {
        call("load", MODULE);
        unit.rows.remove(PKG);
        unit.gone.add(PKG);
        assertThat(new KernelModules(unit).bootLoad()).isEmpty();
        assertThat(unit.loaded).isEmpty();
        assertThat(unit.store).isEmpty();
    }

    /** The new build of a module has nothing for this kernel: what the build before it has loaded goes. */
    @Test void anUpdateWithoutAKernelModuleTakesTheOldOneOut() throws Exception {
        call("load", MODULE);
        unit.rows.put(PKG, "");
        cap.updated(PKG);
        assertThat(unit.loaded).isEmpty();
        assertThat(unit.store).containsExactly("want." + PKG, "1");      // the wish stays for the build after that
    }

    @Test void theOldOneOfSuchAnUpdateIsAskedAgainToo() throws Exception {
        KernelModules c = new KernelModules(unit, later);
        load(c);
        unit.rows.put(PKG, "");
        unit.unloadRefused = true;
        c.updated(PKG);
        assertThat(unit.store).containsExactly("has." + PKG, "lumen_test", "want." + PKG, "1");
        unit.unloadRefused = false;
        assertThat(later.pass(100_000)).containsExactly(5L);
        assertThat(unit.loaded).isEmpty();
        assertThat(unit.store).containsExactly("want." + PKG, "1");
    }

    /** The build before had one more, and it does not go: it stays noted, and goes with the next load. */
    @Test void whatTheNewBuildNoLongerHasStaysNotedUntilItIsOut() throws Exception {
        call("load", MODULE);
        unit.store.put("has." + PKG, "lumen_old lumen_test");
        unit.loaded.put("lumen_old", "0");
        unit.unloadRefused = true;
        assertThat(reason(call("load", MODULE))).isEqualTo("ok");
        assertThat(unit.store).containsEntry("has." + PKG, "lumen_old lumen_test");
        unit.unloadRefused = false;
        call("load", MODULE);
        assertThat(unit.store).containsEntry("has." + PKG, "lumen_test");
        assertThat(unit.loaded).doesNotContainKey("lumen_old");
    }

    @Test void afterTheBootTheWantedModulesLoadAutomaticallyInInstallOrder() throws Exception {
        other(1);
        unit.store.put("want." + PKG, "1");
        unit.store.put("want." + OTHER, "1");
        unit.store.put("want.org.lumen.module.gone", "1");
        unit.untrusted.add("org.lumen.module.gone");
        List<String> done = cap.bootLoad();
        assertThat(done).containsExactly(OTHER + " ok", PKG + " ok").inOrder();
        assertThat(unit.requests.get(0)).isEqualTo("req REQ\ncore 100\nprofile k64\nmode auto\n");
        assertThat(unit.requests.get(1)).contains("mode auto\nko lumen_port");
        assertThat(unit.requests.get(1)).contains("ko lumen_other");
        assertThat(unit.requests.get(2)).contains("ko lumen_test");
        unit.failNext = "refused blocked";
        unit.loaded.clear();
        assertThat(cap.bootLoad()).contains(OTHER + " refused blocked");
        unit.banner = OTHER_BANNER;
        unit.requests.clear();
        assertThat(cap.bootLoad()).isEmpty();
        assertThat(unit.requests).isEmpty();
    }

    @Test void anUpdatedModuleLoadsItsNewBuildOnlyWhenItWantsIt() throws Exception {
        cap.updated(PKG);
        assertThat(unit.requests).isEmpty();
        unit.store.put("want." + PKG, "1");
        cap.updated(PKG);
        assertThat(unit.requests.get(0)).contains("mode auto\n");
    }

    @Test void limitsNameTheProfileAndTheHubApi() throws Exception {
        assertThat(cap.limits()).containsExactly(CoreProtocol.KEY_PROFILE, "k64", CoreProtocol.KEY_HUB_API, "1");
        table(false);
        assertThat(cap.limits()).containsExactly(CoreProtocol.KEY_PROFILE, "k64", CoreProtocol.KEY_HUB_API, "0");
        unit.banner = OTHER_BANNER;
        assertThat(cap.limits()).containsExactly(CoreProtocol.KEY_PROFILE, "", CoreProtocol.KEY_HUB_API, "0");
        assertThat(Arrays.asList(cap.verbs())).containsExactly("info", "load", "unload", "param").inOrder();
    }

    @Test void throughCoreCallsLikeAProviderCall() {
        Map<String, CoreCalls.Capability> caps = new LinkedHashMap<>();
        caps.put(CoreProtocol.CAP_KMOD, cap);
        CoreCalls calls = new CoreCalls(() -> null, () -> "", () -> 0L, caps);
        Map<String, Object> r = calls.call(MODULE, "kmod.info", new LinkedHashMap<>());
        assertThat(r.get(CoreProtocol.KEY_OK)).isEqualTo(true);
        assertThat(r.get(CoreProtocol.KEY_PROFILE)).isEqualTo("k64");
        assertThat(calls.call(new CoreCalls.Caller(false, false, "x"), "kmod.load", null).get(CoreProtocol.KEY_ERROR))
                .isEqualTo(CoreProtocol.ERR_DENIED);
        assertThat(CoreProtocol.API).isAtLeast(7);
    }

    // ---- the ELF reader

    @Test void koFileReadsWhatTheKernelReads() throws Exception {
        KoFile k = KoFile.parse(new TestKo().bytes());
        assertThat(k.is64).isTrue();
        assertThat(k.machine).isEqualTo(KoFile.EM_AARCH64);
        assertThat(k.thisModuleSize()).isEqualTo(896);
        assertThat(k.crc("module_layout")).isEqualTo(0x834ce987L);
        assertThat(k.crc("nothing")).isNull();
        assertThat(k.info("name")).isEqualTo("lumen_test");
        assertThat(k.info("none")).isNull();
        assertThat(k.infos("import_ns")).containsExactly("LUMEN_PORT");
        assertThat(k.infos("none")).isEmpty();
        assertThat(k.vermagicTail()).isEqualTo(" SMP preempt mod_unload modversions aarch64");
        assertThat(k.depends()).containsExactly("lumen_port");
        assertThat(k.undefined()).containsExactly("lumen_port_v1_register", "printk").inOrder();
        TestKo t = new TestKo().arm32();
        t.thisModule = 576;
        t.versions.put("module_layout", 0xb3701bc2L);
        KoFile a = KoFile.parse(t.bytes());
        assertThat(a.is64).isFalse();
        assertThat(a.machine).isEqualTo(KoFile.EM_ARM);
        assertThat(a.thisModuleSize()).isEqualTo(576);
        assertThat(a.crc("module_layout")).isEqualTo(0xb3701bc2L);
        assertThat(a.undefined()).containsExactly("lumen_port_v1_register", "printk");
        TestKo s = TestKo.stock();
        s.modinfo.put("vermagic", "noblank");
        assertThat(KoFile.parse(s.bytes()).vermagicTail()).isEqualTo("");
        assertThat(KoFile.parse(s.bytes()).depends()).isEmpty();
        s.modinfo.remove("vermagic");
        s.modinfo.remove("depends");
        assertThat(KoFile.parse(s.bytes()).vermagicTail()).isNull();
        assertThat(KoFile.parse(s.bytes()).depends()).isEmpty();
    }

    @Test void koFileRefusesWhatIsNoModule() {
        byte[] good = new TestKo().bytes();
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(null));
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(new byte[40]));
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(Arrays.copyOf(good, 200)));
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(new byte[KoFile.MAX_BYTES + 1]));
        for (int[] edit : new int[][] {{0, 0}, {1, 'X'}, {2, 'X'}, {3, 'X'}, {4, 3}, {5, 2}, {16, 2}}) {
            byte[] b = good.clone();
            b[edit[0]] = (byte) edit[1];
            assertThrows(KoFile.Bad.class, () -> KoFile.parse(b), "edit at " + edit[0]);
        }
        byte[] b = good.clone();
        b[0x3a] = 63;                                                // section header size
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(b));
        byte[] c = good.clone();
        c[0x3e] = 20;                                                // shstrndx past the table
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(c));
        byte[] d = good.clone();
        d[0x3c] = 0;                                                 // no sections
        d[0x3d] = 0;
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(d));
        TestKo t = new TestKo();
        t.type = 2;                                                  // an executable
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(t.bytes()));
        // a section that points past the end of the file
        int shoff = (int) (good[0x28] & 0xff | (good[0x29] & 0xff) << 8 | (good[0x2a] & 0xff) << 16);
        byte[] e = good.clone();
        e[shoff + 2 * 64 + 0x20 + 3] = 0x7f;                         // .modinfo size huge
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(e));
        byte[] f = good.clone();
        f[shoff + 3 * 64 + 0x20] = (byte) (f[shoff + 3 * 64 + 0x20] - 1);   // __versions not whole entries
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(f));
        byte[] g = good.clone();
        g[shoff + 5 * 64 + 0x38] = 16;                               // symtab entry size
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(g));
        byte[] h = good.clone();
        h[shoff + 2 * 64] = (byte) 0xf0;                             // a section name past the name table
        h[shoff + 2 * 64 + 1] = 0x7f;
        assertThrows(KoFile.Bad.class, () -> KoFile.parse(h));
    }

    // ---- the rows grammar

    @Test void kmodRowsGrammar() throws Exception {
        String sha = "a".repeat(64);
        List<KmodRows.Row> r = KmodRows.parse("# c\n\nko lumen_hdr k192 lumen_kmod/lumen_hdr_k192.ko " + sha
                + " api=1 params=mode,peak stage=pq.tmo_lut:100,pq.hdr_active:-5 # tail\n"
                + "ko lumen_hdr k167 lumen_kmod/x.ko " + sha + "\n");
        assertThat(r).hasSize(2);
        KmodRows.Row a = r.get(0);
        assertThat(a.name()).isEqualTo("lumen_hdr");
        assertThat(a.asset()).isEqualTo("lumen_kmod/lumen_hdr_k192.ko");
        assertThat(a.api()).isEqualTo(1);
        assertThat(a.params()).containsExactly("mode", "peak").inOrder();
        assertThat(a.stages()).containsExactly("pq.tmo_lut:100", "pq.hdr_active:-5").inOrder();
        assertThat(a.profile()).isEqualTo("k192");
        assertThat(r.get(1).profile()).isEqualTo("k167");
        assertThat(r.get(1).api()).isEqualTo(0);
        assertThat(KmodRows.parse(null)).isEmpty();
        String ok = "ko lumen_hdr k192 lumen_kmod/a.ko " + sha;
        for (String bad : new String[] {
                "insmod x", "ko lumen_hdr k192 lumen_kmod/a.ko", ok.replace("lumen_hdr", "Lumen"),
                ok.replace("k192", "K-192"), ok.replace("lumen_kmod/a.ko", "../a.ko"), ok.replace("lumen_kmod/a.ko", "lumen_kmod/a.so"),
                ok.replace(sha, sha.toUpperCase()), ok + " api=0", ok + " api=100", ok + " api=x", ok + " params=A",
                ok + " params=a,a", ok + " stage=pq.tmo_lut", ok + " api=1 stage=x:99999", ok + " stage=pq.tmo_lut:1",
                ok + " nope=1", ok + " api", ok + " =1", ok + " api=1 api=1", ok + "\n" + ok,
                ok + " api=1 params=a,b,c,d,e,f,g,h,i"}) {
            assertThrows(KmodRows.Bad.class, () -> KmodRows.parse(bad), bad);
        }
        assertThat(assertThrows(KmodRows.Bad.class, () -> KmodRows.parse("# head\n" + ok + "\ninsmod x"))).hasMessageThat().isEqualTo("line 3: not a ko row: insmod");
        StringBuilder many = new StringBuilder();
        for (int i = 0; i <= KmodRows.MAX_ROWS; i++) many.append("ko m").append(i).append(" k192 lumen_kmod/a.ko ").append(sha).append('\n');
        assertThrows(KmodRows.Bad.class, () -> KmodRows.parse(many.toString()));
        assertThat(KmodRows.parse(ok + " api=99 params=" + "abcdefgh".substring(0, 8).replace("", ",").replaceAll("^,|,$", ""))
                .get(0).params()).hasSize(8);
    }

    // ---- the profiles table

    @Test void kernelProfilesGrammar() throws Exception {
        KernelProfiles p = KernelProfiles.parse("# c\n\nprofile\tk192\tarm64\t896\t834ce987\r\nkernel\tk192\t" + BANNER
                + "\nhub\tk192\t1\tlumen_port_k192.ko\t" + "b".repeat(64) + "\nprofile\tk189\tarm32\t576\tb3701bc2\nkernel\tk189\t" + OTHER_BANNER + "\n");
        KernelProfiles.Profile k = p.ofBanner(BANNER + "\n");
        assertThat(k.name()).isEqualTo("k192");
        assertThat(k.is64()).isTrue();
        assertThat(k.structModule()).isEqualTo(896);
        assertThat(k.moduleLayout()).isEqualTo(0x834ce987L);
        assertThat(p.ofBanner(OTHER_BANNER).is64()).isFalse();
        assertThat(p.ofBanner(OTHER_BANNER + " another build")).isNull();
        assertThat(p.ofBanner(null)).isNull();
        assertThat(p.hub("k192").file()).isEqualTo("lumen_port_k192.ko");
        assertThat(p.hub("k192").api()).isEqualTo(1);
        assertThat(p.hub("k189")).isNull();
        assertThat(KernelProfiles.parse(null).ofBanner(BANNER)).isNull();
        String prof = "profile\tk192\tarm64\t896\t834ce987\n";
        assertThat(assertThrows(KernelProfiles.Bad.class, () -> KernelProfiles.parse(prof + "\nnope"))).hasMessageThat().isEqualTo("line 3: unknown row nope");
        assertThat(assertThrows(KernelProfiles.Bad.class, () -> KernelProfiles.parse(prof + "kernel\tk1\t" + BANNER))).hasMessageThat().isEqualTo("line 2: no profile row for k1");
        for (String bad : new String[] {"nope\tx", "profile\tk192\tarm64\t896", "profile\tK\tarm64\t896\t834ce987",
                "profile\tk192\tmips\t896\t834ce987", "profile\tk192\tarm64\t0\t834ce987", "profile\tk192\tarm64\t896\tXYZ",
                prof + prof, "kernel\tk192\t" + BANNER, prof + "kernel\tk192\tLinux version x \n",
                prof + "kernel\tk192\tnot a banner", prof + "kernel\tk192\t" + BANNER + "\nkernel\tk192\t" + BANNER,
                prof + "kernel\tk192", prof + "hub\tk192\t0\tf.ko\t" + "b".repeat(64), prof + "hub\tk192\t1\t../f.ko\t" + "b".repeat(64),
                prof + "hub\tk192\t1\tf.ko\tshort", prof + "hub\tk192\t1\tf.ko", "hub\tk1\t1\tf.ko\t" + "b".repeat(64),
                prof + "hub\tk192\t1\tf.ko\t" + "b".repeat(64) + "\nhub\tk192\t1\tf.ko\t" + "b".repeat(64)}) {
            assertThrows(KernelProfiles.Bad.class, () -> KernelProfiles.parse(bad), bad);
        }
    }
}
