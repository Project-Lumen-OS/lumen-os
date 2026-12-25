// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ServiceManager;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lumen.hal.AidlTransport;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowServiceManager;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/**
 * The vendor process of an MT9681 projector on one stock firmware. It understands a number as the code table of that firmware does and
 * writes down what it was asked: the stock name of the call, then its arguments as the 32-bit words of the parcel.
 */
@Implements(value = ServiceManager.class, isInAndroidSdk = false)
public final class FakeVendor extends ShadowServiceManager {
    /** The stock firmwares whose code tables are known. */
    enum Stock {
        X50_V1254("devices/g0111/research/aidl_codes_v1254.tsv", "v1.2.54"),
        X50_V1264("devices/g0111/research/aidl_codes.tsv", "v1.2.64"),
        X50_V1338("devices/g0111/research/aidl_codes_v1338.tsv", "v1.3.38"),
        TITAN_V1299("devices/h0062/research/aidl_codes_v1299.tsv", "v1.2.99"),
        TITAN_V1344("vendors/xgimi/lines/titan/research/aidl_codes_v1344.tsv", "v1.3.44"),
        RS30_FLAGSHIP("devices/g0155/research/aidl_codes.tsv", "v1.1.42"),
        RS30_ULTRA("devices/g0170/research/aidl_codes_v125.tsv", "v1.2.5"),
        RS30_OLD_V1147("vendors/xgimi/lines/rs30-v1/research/aidl_codes_v1147.tsv", "v1.1.47"),
        RS30_OLD_V1227("vendors/xgimi/lines/rs30-v1/research/aidl_codes_v1227.tsv", "v1.2.27"),
        MIRA("vendors/xgimi/lines/mira/research/aidl_codes_v131.tsv", "v1.3.1");

        final String table, version;

        Stock(String table, String version) {
            this.table = table;
            this.version = version;
        }

        /** The hash that every gmpf interface of this firmware answers with, as the head of its table names it. */
        String hash() { return Table.of(table).hash; }

        /** Whether an interface of this firmware has a call with this name. */
        boolean has(String method) { return Table.of(table).names.containsValue(method); }
    }

    private static final String CAPTURE = "vendors/xgimi/hal-tables/mtk-vss-aidl/aidl_codes_vss_v1.tsv";
    private static final int GET_VERSION = 0x00FFFFFF, GET_HASH = 0x00FFFFFE;

    /** One file aidl_codes*.tsv: "GmTvManager 33" to "setPictureMode". */
    private static final class Table {
        private static final Map<String, Table> READ = new HashMap<>();
        final Map<String, String> names = new HashMap<>();
        String hash;

        static Table of(String file) { return READ.computeIfAbsent(file, Table::new); }

        private Table(String file) {
            List<String> lines;
            try {
                lines = Files.readAllLines(Path.of(System.getProperty("lumen.gsi"), file));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            for (String line : lines) {
                if (line.startsWith("#")) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b[0-9a-f]{40}\\b").matcher(line);
                    if (hash == null && m.find()) hash = m.group();
                    continue;
                }
                String[] w = line.split("\t");
                if (w.length > 5 && w[5].equals("method")) names.put(w[0] + " " + w[1], w[2]);
            }
        }
    }

    /** The process that runs now, null while none does. */
    private static volatile Process sNow;
    /** What reached a vendor, but for the two questions of the guard. */
    private static final List<String> ASKED = Collections.synchronizedList(new ArrayList<>());
    private static volatile int sGuard;
    /** What a call answers in its first word, zero for every other one. */
    private static final Map<String, Integer> ANSWERS = new HashMap<>();

    private static final class Process {
        final Stock stock;
        final List<IBinder.DeathRecipient> watchers = new ArrayList<>();

        Process(Stock stock) { this.stock = stock; }
    }

    /** A process of the app that has asked nothing yet, over the vendor of {@code stock}. */
    static void start(Stock stock) {
        gone();
        again(stock);
    }

    /** The vendor starts, after its death too. */
    static void again(Stock stock) {
        ShadowSystemProperties.override("ro.vendor.build.version.incremental", stock.version);
        sNow = new Process(stock);
    }

    /** The vendor process ends, and Android tells who watches it. */
    static void die() {
        Process p = sNow;
        sNow = null;
        for (IBinder.DeathRecipient r : p.watchers) r.binderDied();
    }

    /** No vendor, and an app that knows none. */
    static void gone() {
        sNow = null;
        ASKED.clear();
        ANSWERS.clear();
        sGuard = 0;
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
    }

    /** From now on the vendor answers {@code value} to the call {@code method}. */
    static void answers(String method, int value) { ANSWERS.put(method, value); }

    /** What reached the vendor since the last question, in order. */
    static List<String> asked() {
        List<String> out = new ArrayList<>(ASKED);
        ASKED.clear();
        return out;
    }

    /** How often the app asked for a version or a hash. */
    static int guardQuestions() { return sGuard; }

    @Implementation protected static IBinder checkService(String name) {
        int at = name.indexOf('/');
        String descriptor = at < 0 ? name : name.substring(0, at);
        if (!descriptor.startsWith("xgimi.hardware.gmpf.I") && !descriptor.startsWith("vendor.mediatek.tv.mtkvsscapture.I")) return ShadowServiceManager.checkService(name);
        return sNow == null ? null : new Service(sNow, descriptor);
    }

    private static final class Service extends Binder {
        private final Process process;
        private final String descriptor, name;
        private final Table table;

        Service(Process process, String descriptor) {
            this.process = process;
            this.descriptor = descriptor;
            this.name = descriptor.substring(descriptor.lastIndexOf('.') + 2);
            this.table = Table.of(name.equals("MtkVssCapture") ? CAPTURE : process.stock.table);
        }

        @Override public boolean isBinderAlive() { return process == sNow; }

        @Override public void linkToDeath(DeathRecipient r, int flags) { process.watchers.add(r); }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
            data.enforceInterface(descriptor);
            reply.writeNoException();
            if (code == GET_VERSION || code == GET_HASH) {
                sGuard++;
                if (code == GET_VERSION) reply.writeInt(1);
                else reply.writeString(table.hash);
                return true;
            }
            String method = table.names.get(name + " " + code);
            ASKED.add((method == null ? "nothing at " + name + " " + code : method) + words(data));
            Integer answer = ANSWERS.get(method);
            if (answer != null) reply.writeInt(answer);
            return true;
        }

        private static String words(Parcel p) {
            if (p.hasFileDescriptors()) return " (file)";
            StringBuilder b = new StringBuilder();
            try {
                while (p.dataAvail() >= 4) b.append(b.length() == 0 ? " " : ",").append(p.readInt());
            } catch (RuntimeException e) {
                return " (object)";
            }
            return b.toString();
        }
    }
}
