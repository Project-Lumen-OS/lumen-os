// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ServiceManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.lumen.hal.AidlTransport;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowServiceManager;
import org.robolectric.util.ReflectionHelpers;

/** The vendor's three services: they answer what a healthy projector answers and write down what they are sent. */
final class Vendor {
    static final String DISPLAY = "IDisplayManager", SYSTEM = "ISystemManager", POWER = "IPowerManager";
    private static final String PACKAGE = "xgimi.hardware.gmpf.";
    /** The eight calls of devices/g0111/research/allowed_x50eyeguard.tsv but for the two of the guard: no setter of eye protection (61, 66, 101, 126). */
    static final Set<String> ALLOWED = Set.of(DISPLAY + " 62", DISPLAY + " 127", SYSTEM + " 32(1)", SYSTEM + " 32(2)", SYSTEM + " 33", SYSTEM + " 36(1)", POWER + " 2(0)", POWER + " 2(1)");

    private static Vendor running;

    private final Map<String, IBinder> services = new HashMap<>();
    private final List<String> sent = Collections.synchronizedList(new ArrayList<>());
    private final String hash;
    volatile boolean eyeSwitch = true;
    volatile int bootAnim, mode;
    /** The calls that end with an error of the vendor, each after it was carried out. */
    final Set<Integer> errors = ConcurrentHashMap.newKeySet();

    private Vendor(String hash) {
        this.hash = hash;
        for (String name : new String[] {DISPLAY, SYSTEM, POWER}) services.put(PACKAGE + name + "/default", new Service(name));
    }

    /** A vendor whose interface has this hash. The app has a new process, which knows no service yet. */
    static Vendor start(String hash) {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        for (String said : new String[] {"last", "at", "skipped"}) ReflectionHelpers.<Map<?, ?>>getField(ReflectionHelpers.getStaticField(AidlTransport.class, "LOG"), said).clear();
        return running = new Vendor(hash);
    }

    /** What reached it, in order, without the questions of the guard. */
    List<String> sent() {
        synchronized (sent) {
            return new ArrayList<>(sent);
        }
    }

    private final class Service extends Binder {
        private final String name;

        Service(String name) { this.name = name; }

        @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) {
            in.enforceInterface(PACKAGE + name);
            String args = in.dataAvail() > 0 ? "(" + in.readInt() + (in.dataAvail() > 0 ? ", more)" : ")") : "";
            if (code < 0x00FFFF00) sent.add(name + " " + code + args);
            if (code == 32) bootAnim = args.equals("(1)") ? 1 : 2;
            if (errors.contains(code)) {
                out.writeException(new IllegalStateException("vendor"));
                return true;
            }
            out.writeNoException();
            switch (code) {
                case 0x00FFFFFF: out.writeInt(1); break;
                case 0x00FFFFFE: out.writeString(hash); break;
                case 62: out.writeBoolean(eyeSwitch); break;
                case 127: out.writeInt(mode); break;
                case 33: out.writeInt(bootAnim); break;
                case 2: out.writeBoolean(true); break;
                default: break;
            }
            return true;
        }
    }

    /** servicemanager with the vendor's names in it. */
    @Implements(value = ServiceManager.class, isInAndroidSdk = false)
    public static class Services extends ShadowServiceManager {
        @Implementation
        protected static IBinder checkService(String name) {
            IBinder b = running == null ? null : running.services.get(name);
            return b != null ? b : ShadowServiceManager.checkService(name);
        }
    }
}
