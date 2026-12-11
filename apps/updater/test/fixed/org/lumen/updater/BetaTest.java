// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.os.SystemProperties;

import java.util.Collections;
import java.util.List;

/**
 * Host test of the "Beta updates" switch (sh apps/updater/test/fixed/run.sh): which manifests are read (Ota.channels, betaOn,
 * manifestUrl, channelFile, Channels.read / files / accepts), which one is offered (Channels.pick: the higher
 * version, a missing or broken beta manifest skipped) and that turning beta off never downgrades
 * (Preflight.applicable). Only the no-Google edition (update-public-nogms.json) has a beta channel,
 * update-public-beta.json beside it on the channel tag z9x; the private and the Google editions show no switch.
 * Properties come from the SystemProperties stand-in of test/stubs.
 */
public final class BetaTest {
    private static int failed, passed;
    private static final String LATEST = "https://github.com/Project-Lumen-OS/lumen-os/releases/download/z9x/";
    private static final String NOGMS = LATEST + "update-public-nogms.json";
    private static final String BETA = LATEST + "update-public-beta.json";
    private static final int M = Channels.MISSING;
    private static final List<String> ANY = Collections.emptyList();

    private static void eq(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + what + ": want " + want + ", got " + got);
        }
    }

    private static String res(Preflight.Block b) { return b == null ? "ok" : b.res; }

    private static Preflight.Block app(String channel, int vc) {
        return Preflight.applicable(1, "z9x", channel, ANY, vc, 0);
    }

    /** A no-Google image (manifest URL of its edition) running version code {@code vc}. */
    private static void image(String url, int vc) {
        SystemProperties.VALUES.clear();
        SystemProperties.VALUES.put("ro.lumen.ota.manifest_url", url);
        SystemProperties.VALUES.put("ro.lumen.version_code", String.valueOf(vc));
        SystemProperties.VALUES.put("ro.vendor.build.version.incremental", "v6.15.58");
    }

    public static void main(String[] a) {
        // pure: the channel pair of each edition
        String[] c = Ota.channels(NOGMS);
        eq("nogms stable", NOGMS, c == null ? null : c[0]);
        eq("nogms beta", BETA, c == null ? null : c[1]);
        eq("private: no beta", null, Ota.channels(LATEST + "update-stable.json"));
        eq("Google edition: no beta", null, Ota.channels(LATEST + "update-public.json"));
        eq("never chosen, no version: stable", false, Ota.betaOn(NOGMS, null));
        eq("chosen on", true, Ota.betaOn(NOGMS, true));
        eq("chosen off", false, Ota.betaOn(NOGMS, false));
        eq("on without a beta channel", false, Ota.betaOn(LATEST + "update-stable.json", true));
        eq("url default", NOGMS, Ota.manifestUrl(NOGMS, null));
        eq("url on", BETA, Ota.manifestUrl(NOGMS, true));
        eq("url off", NOGMS, Ota.manifestUrl(NOGMS, false));
        eq("url private on", LATEST + "update-stable.json", Ota.manifestUrl(LATEST + "update-stable.json", true));
        eq("beta file", "update-public-beta.json", Ota.channelFile(BETA));
        eq("beta beside stable on the tag z9x", BETA, Target.SPEC.betaUrl);

        // pure: what one check reads, and which manifest it offers
        eq("read off", NOGMS, String.join(" ", Channels.read(NOGMS, false)));
        eq("read on: stable and beta", NOGMS + " " + BETA, String.join(" ", Channels.read(NOGMS, true)));
        eq("read private on", LATEST + "update-stable.json",
                String.join(" ", Channels.read(LATEST + "update-stable.json", true)));
        eq("files on", "update-public-nogms.json update-public-beta.json",
                String.join(" ", Channels.files(Channels.read(NOGMS, true))));
        String[] on = Channels.files(Channels.read(NOGMS, true)), off = Channels.files(Channels.read(NOGMS, false));
        eq("on accepts stable", true, Channels.accepts(on, "public-nogms"));
        eq("on accepts beta", true, Channels.accepts(on, "public-beta"));
        eq("on refuses Google edition", false, Channels.accepts(on, "public"));
        eq("off accepts stable", true, Channels.accepts(off, "public-nogms"));
        eq("off refuses beta", false, Channels.accepts(off, "public-beta"));
        eq("pick: beta higher", 1, Channels.pick(new int[] {10011, 10012}));
        eq("pick: stable higher (a final after the beta)", 0, Channels.pick(new int[] {10013, 10012}));
        eq("pick: tie goes to stable", 0, Channels.pick(new int[] {10012, 10012}));
        eq("pick: beta missing (404), stable still offered", 0, Channels.pick(new int[] {10011, M}));
        eq("pick: stable missing, beta offered", 1, Channels.pick(new int[] {M, 10012}));
        eq("pick: none", -1, Channels.pick(new int[] {M, M}));
        eq("pick: one channel", 0, Channels.pick(new int[] {10011}));
        eq("pick: one channel missing", -1, Channels.pick(new int[] {M}));

        // the running updater: no choice yet = stable, as before the switch existed
        image(NOGMS, 10009);
        Ota.setBeta(null);
        eq("switch shown", true, Ota.betaAvailable());
        eq("off by default", false, Ota.betaOn());
        eq("reads stable", NOGMS, Ota.manifestUrl());
        eq("stable newer", "ok", res(app("public-nogms", 10010)));
        eq("beta manifest while off", "blk_channel", res(app("public-beta", 10010)));

        // on: both channels are read and both count; the stable one keeps coming while no beta is published
        Ota.setBeta(true);
        eq("reads beta", BETA, Ota.manifestUrl());
        eq("reads both", NOGMS + " " + BETA, String.join(" ", Channels.read()));
        eq("USB files", "update-public-nogms.json update-public-beta.json", String.join(" ", Channels.files()));
        eq("beta newer", "ok", res(app("public-beta", 10010)));
        eq("stable manifest while on", "ok", res(app("public-nogms", 10010)));
        eq("Google edition manifest while on", "blk_channel", res(app("public", 10010)));

        // a beta is installed (10010), then beta is turned off: never a downgrade
        image(NOGMS, 10010);
        Ota.setBeta(false);
        eq("reads stable again", NOGMS, Ota.manifestUrl());
        eq("older stable", "uptodate", res(app("public-nogms", 10009)));
        eq("same version stable", "uptodate", res(app("public-nogms", 10010)));
        eq("newer stable", "ok", res(app("public-nogms", 10011)));
        eq("newer beta while off", "blk_channel", res(app("public-beta", 10012)));

        // 1.0.11-beta1 went out as 10013, the Z9X codes follow a project decision from 1.0.11 (recipe.z9x_code)
        image(NOGMS, 10013);
        Ota.setBeta(true);
        eq("beta2 over beta1", "ok", res(app("public-beta", 1001102)));
        eq("beta1 over beta1", "uptodate", res(app("public-beta", 10013)));
        image(NOGMS, 1001102);
        eq("the final over the last beta", "ok", res(app("public-nogms", 1001199)));
        eq("pick: the final over the last beta", 0, Channels.pick(new int[] {1001199, 1001102}));
        Ota.setBeta(false);
        eq("1.0.10 under a beta", "uptodate", res(app("public-nogms", 10012)));

        // never chosen: the build type decides (a Z9X beta reads the beta channel, a final the stable one), the
        // image URL is the stable file on both; the choice wins either way
        image(NOGMS, 1001115);
        SystemProperties.VALUES.put("ro.lumen.version", "1.0.11-beta15");
        Ota.setBeta(null);
        eq("beta build: on by default", true, Ota.betaOn());
        eq("beta build: reads both", NOGMS + " " + BETA, String.join(" ", Channels.read()));
        eq("beta build: next beta offered", "ok", res(app("public-beta", 1001116)));
        eq("beta build: older stable is up to date", "uptodate", res(app("public-nogms", 10012)));
        Ota.setBeta(false);
        eq("beta build turned to stable", NOGMS, String.join(" ", Channels.read()));
        eq("beta build on stable: older stable is up to date", "uptodate", res(app("public-nogms", 10012)));
        eq("beta build on stable: next beta refused", "blk_channel", res(app("public-beta", 1001116)));
        image(NOGMS, 10012);
        SystemProperties.VALUES.put("ro.lumen.version", "1.0.10");
        Ota.setBeta(null);
        eq("final build: stable by default", false, Ota.betaOn());
        eq("final build: reads stable only", NOGMS, String.join(" ", Channels.read()));
        Ota.setBeta(true);
        eq("final build turned to beta", NOGMS + " " + BETA, String.join(" ", Channels.read()));
        SystemProperties.VALUES.put("ro.lumen.version", "1.0.11-rc1");
        Ota.setBeta(null);
        eq("rc build: beta by default", true, Ota.betaOn());

        // the private and the Google editions: no switch, the choice changes nothing
        image(LATEST + "update-stable.json", 10009);
        Ota.setBeta(true);
        eq("private: no switch", false, Ota.betaAvailable());
        eq("private: stays", LATEST + "update-stable.json", Ota.manifestUrl());
        eq("private: own channel", "ok", res(app("stable", 10010)));
        eq("private: beta refused", "blk_channel", res(app("public-beta", 10010)));
        image(LATEST + "update-public.json", 10009);
        eq("Google edition: no switch", false, Ota.betaAvailable());
        eq("Google edition: stays", LATEST + "update-public.json", Ota.manifestUrl());

        System.out.println("beta tests passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }
}
