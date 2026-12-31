// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import org.lumen.hal.AidlTransport;
import org.lumen.projector.StockCalls;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowServiceManager;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/**
 * The vendor process of an MT9681 projector on one stock firmware. It understands a number as that firmware does and
 * writes down what it was asked: the stock name of the call, then its arguments as the 32-bit words of the parcel.
 */
@Implements(value = ServiceManager.class, isInAndroidSdk = false)
public final class FakeVendor extends ShadowServiceManager {
    /** The stock firmwares whose calls are known. */
    public enum Stock {
        X50_V1254("x50-v1.2.54"),
        X50_V1264("x50-v1.2.64"),
        X50_V1338("x50-v1.3.38"),
        TITAN_V1299("titan-v1.2.99"),
        TITAN_V1344("titan-v1.3.44"),
        RS30_FLAGSHIP("rs30-flagship-v1.1.42"),
        DANGBEI("dangbei-v6.9.26"),
        RS30_ULTRA("rs30-highlight-v1.2.5"),
        RS30_OLD_V1147("rs30-old-v1.1.47"),
        RS30_OLD_V1227("rs30-old-v1.2.27"),
        MIRA("mira-v1.3.1");

        public final String version;
        final StockCalls calls;

        Stock(String firmware) {
            version = firmware.substring(firmware.lastIndexOf("-v") + 1);
            calls = StockCalls.of("gmpf-aidl", firmware);
        }

        /** The hash that every gmpf interface of this firmware answers with. */
        public String hash() { return calls.answer; }

        /** Whether an interface of this firmware has a call with this name. */
        public boolean has(String method) { return calls.names.containsValue(method); }
    }

    private static final int GET_VERSION = 0x00FFFFFF, GET_HASH = 0x00FFFFFE;

    /** The process that runs now, null while none does. */
    private static volatile Process sNow;
    /** What reached a vendor, but for the two questions of the guard. */
    private static final List<String> ASKED = Collections.synchronizedList(new ArrayList<>());
    private static volatile int sGuard;
    /** What a call answers, as the words of the parcel; the key is its name, or its name and the first arguments. */
    private static final Map<String, int[]> ANSWERS = Collections.synchronizedMap(new HashMap<>());
    /** The getters that are not called as their setter: "setPictureMode" and "getPictureMode" are. */
    private static final Map<String, String> GETTERS = Map.of("setEARCEnable", "getEARCEnableState", "setAllmEnable", "getAllmEnableState", "setCecWakeUp", "getCecWakeUpState",
            "toggleFDBoost", "getFDBoostStatus", "toggleAIContrast", "getAIContrastStatus", "ToggleHDRDyToneMapping", "GetHDRDyToneMappingStatus",
            "switchInputSource", "getCurrentInputSource", "powerOnAFEnable", "isPowerOnAFEnabled");
    private static final Set<String> LOST = Collections.synchronizedSet(new HashSet<>()), STUBBORN = Collections.synchronizedSet(new HashSet<>());
    private static final List<Long> TIMES = Collections.synchronizedList(new ArrayList<>());
    /** The vendor says yes to what changes something, and keeps it; else it answers zeros and keeps nothing. */
    private static volatile boolean sWilling;
    private static volatile IBinder sHeat;
    /** What else a call does to this vendor before its answer; null: nothing. */
    public static volatile Consumer<String> effect;

    private static final class Process {
        final Stock stock;
        final List<IBinder.DeathRecipient> watchers = new ArrayList<>();

        Process(Stock stock) { this.stock = stock; }
    }

    /** A process of the app that has asked nothing yet, over the vendor of {@code stock}. */
    public static void start(Stock stock) {
        gone();
        again(stock);
    }

    /** The vendor starts, after its death too. */
    public static void again(Stock stock) {
        ShadowSystemProperties.override("ro.vendor.build.version.incremental", stock.version);
        sNow = new Process(stock);
    }

    /** The vendor process ends, and Android tells who watches it. */
    public static void die() {
        Process p = sNow;
        sNow = null;
        for (IBinder.DeathRecipient r : p.watchers) r.binderDied();
    }

    /** No vendor, and an app that knows none. */
    public static void gone() {
        sNow = null;
        ASKED.clear();
        TIMES.clear();
        ANSWERS.clear();
        LOST.clear();
        STUBBORN.clear();
        sWilling = false;
        effect = null;
        sGuard = 0;
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
    }

    /** From now on the vendor answers {@code words} to {@code call}, a name alone or with the first arguments: "getVRREnableState 2". */
    public static void answers(String call, int... words) { ANSWERS.put(call, words); }

    public static void answersDouble(String call, double value) {
        long bits = Double.doubleToRawLongBits(value);
        answers(call, (int) bits, (int) (bits >>> Integer.SIZE));
    }

    public static void answers(String call, String text) {
        int[] words = new int[2 + text.length() / 2];
        words[0] = text.length();
        for (int i = 0; i < text.length(); i++) words[1 + i / 2] |= text.charAt(i) << (i % 2) * Character.SIZE;
        answers(call, words);
    }

    /** A structure behind the yes of its call. */
    public static void answersStruct(String call, int... fields) {
        int[] words = new int[fields.length + 3];
        words[0] = words[1] = 1;                                                   // yes, and there is one
        words[2] = (fields.length + 1) * Integer.BYTES;
        System.arraycopy(fields, 0, words, 3, fields.length);
        answers(call, words);
    }

    /** The word that {@code call} answers first. */
    public static int answer(String call) {
        int[] words = answerTo(call);
        return words == null || words.length == 0 ? 0 : words[0];
    }

    /** A vendor as a projector has it: it says yes to what changes something, and the getter answers what the setter brought last. */
    public static void isWilling() { sWilling = true; }

    /** The vendor answers {@code setter} as ever and keeps what it had, or takes it again. */
    public static void stubborn(String setter, boolean on) {
        if (on) STUBBORN.add(setter);
        else STUBBORN.remove(setter);
    }

    /** These calls do not come through any more, or do again: a name alone or with its arguments. */
    public static void loses(String call, boolean on) {
        if (on) LOST.add(call);
        else LOST.remove(call);
    }

    /** What reached the vendor since the last question, in order. */
    public static List<String> asked() {
        List<String> out = new ArrayList<>(ASKED);
        ASKED.clear();
        TIMES.clear();
        return out;
    }

    /** The milliseconds from {@code first} to the next {@code second} since the last question. */
    public static long between(String first, String second) {
        int from = ASKED.indexOf(first), to = from < 0 ? -1 : from + 1 + ASKED.subList(from + 1, ASKED.size()).indexOf(second);
        if (from < 0 || to <= from) throw new AssertionError(first + " and " + second + " in " + ASKED);
        return TIMES.get(to) - TIMES.get(from);
    }

    /** Whether a call only looks. */
    public static boolean reads(String call) { return call.matches("(?i)(get|is|check).*") && !call.startsWith("getUitiltShiftSwithStatus"); }

    private static int[] answerTo(String call) {
        for (String key = call; ; ) {
            int[] words = ANSWERS.get(key);
            if (words != null) return words;
            int cut = Math.max(key.lastIndexOf(','), key.lastIndexOf(' '));
            if (cut < 0) return null;
            key = key.substring(0, cut);
        }
    }

    /** The getter of {@code setter} on this firmware, null for a call that nobody can read back. */
    private static String getterOf(String setter, StockCalls table) {
        String get = GETTERS.getOrDefault(setter, setter.replaceFirst("^(set|switch|toggle|save)", "get").replaceFirst("^(Set|Switch|Toggle)", "Get"));
        return get.equals(setter) || !table.names.containsValue(get) ? null : get;
    }

    private static boolean lost(String call) { return LOST.contains(call) || LOST.contains(call.split(" ")[0]); }

    private static int last(String call) {
        int at = Math.max(call.lastIndexOf(','), call.lastIndexOf(' '));
        return at < 0 ? 0 : Integer.parseInt(call.substring(at + 1));
    }

    /** The callback for the events of the guard over the heat that the app gave last. */
    public static IBinder heatCallback() { return sHeat; }

    /** How often the app asked for a version or a hash. */
    public static int guardQuestions() { return sGuard; }

    @Implementation protected static IBinder checkService(String name) {
        int at = name.indexOf('/');
        String descriptor = at < 0 ? name : name.substring(0, at);
        if (!descriptor.startsWith("xgimi.hardware.gmpf.I") && !descriptor.startsWith("vendor.mediatek.tv.mtkvsscapture.I")) return ShadowServiceManager.checkService(name);
        return sNow == null ? null : new Service(sNow, descriptor);
    }

    private static final class Service extends Binder {
        private final Process process;
        private final String descriptor, name;
        private final StockCalls table;

        Service(Process process, String descriptor) {
            this.process = process;
            this.descriptor = descriptor;
            this.name = descriptor.substring(descriptor.lastIndexOf('.') + 2);
            this.table = name.equals("MtkVssCapture") ? StockCalls.of("mtk-vss-aidl", "mt9681") : process.stock.calls;
        }

        @Override public boolean isBinderAlive() { return process == sNow; }

        @Override public void linkToDeath(DeathRecipient r, int flags) { process.watchers.add(r); }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            data.enforceInterface(descriptor);
            reply.writeNoException();
            if (code == GET_VERSION || code == GET_HASH) {
                sGuard++;
                if (code == GET_VERSION) reply.writeInt(1);
                else reply.writeString(table.answer);
                return true;
            }
            String method = table.names.get(name + " " + code);
            if ("setTemperatureCallback".equals(method)) {
                int at = data.dataPosition();
                sHeat = data.readStrongBinder();
                data.setDataPosition(at);
            }
            String call = (method == null ? "nothing at " + name + " " + code : method) + words(data);
            synchronized (ASKED) {
                ASKED.add(call);
                TIMES.add(SystemClock.uptimeMillis());
            }
            if (lost(call)) throw new RemoteException("lost");
            if (method != null && !STUBBORN.contains(method)) {
                String getter = sWilling && call.contains(" ") ? getterOf(method, table) : null;
                if (getter != null) answers(getter, last(call));
                Consumer<String> more = effect;
                if (more != null) more.accept(call);
            }
            int[] answer = answerTo(call);
            if (answer != null) for (int word : answer) reply.writeInt(word);
            else if (sWilling && !reads(call)) reply.writeInt(1);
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
