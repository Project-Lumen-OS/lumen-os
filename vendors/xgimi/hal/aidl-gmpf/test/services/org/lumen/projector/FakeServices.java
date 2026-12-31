// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ServiceManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lumen.hal.GmpfHash;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowServiceManager;

/** The service manager of a projector with the AIDL gmpf in a test: its gmpf services are the {@link Vendor}, named as in "ProjectorFocus 1(callback)". */
@Implements(value = ServiceManager.class, isInAndroidSdk = false)
public class FakeServices extends ShadowServiceManager {
    private static final String PKG = "xgimi.hardware.gmpf.I", DEFAULT = "/default";
    private static final int GET_VERSION = 0x00FFFFFF, GET_HASH = 0x00FFFFFE;
    private static final String GET_HDMI_INFO = "GmTv 38";
    private static final int SET_COLORS = 117, GET_EXT_DEC_INFO = 163;
    private static final Map<String, Service> SERVICES = new HashMap<>();

    /** The answer to the question which interface this is, that of V6.16.24 unless a test says otherwise. */
    static volatile String hash = GmpfHash.HB;
    /** The callback that the app registered. */
    static volatile IBinder callback;
    /** The one for the events of the guard over the heat. */
    static volatile IBinder heat;
    /** This client writes and reads an array of bytes as the words that it is in the parcel, as the MT9681 one does. */
    static volatile boolean words;

    @Implementation protected static IBinder checkService(String name) {
        if (!name.startsWith(PKG)) return ShadowServiceManager.checkService(name);
        if (!Vendor.up) return null;
        synchronized (SERVICES) {
            Service s = SERVICES.get(name);
            if (s == null || !s.alive) SERVICES.put(name, s = new Service(name.substring(0, name.length() - DEFAULT.length())));
            return s;
        }
    }

    /** The vendor process dies with all its services. */
    static void die(boolean lost) {
        synchronized (SERVICES) {
            for (Service s : SERVICES.values()) s.alive = false;
        }
        Vendor.die(lost);
    }

    /** The vendor reports a focus event. */
    static void event(int type, String value) { event(callback, "xgimi.hardware.gmpf.IProjectorFocusCallback", type, value); }

    /** Its guard over the heat says something. */
    static void heatEvent(int type, String value) { heatEvent(heat, type, value); }

    /** The same through the callback that another vendor of a test got. */
    static void heatEvent(IBinder callback, int type, String value) { event(callback, "xgimi.hardware.gmpf.ITemperatureCallback", type, value); }

    private static void event(IBinder callback, String descriptor, int type, String value) {
        Parcel q = Parcel.obtain();
        q.writeInterfaceToken(descriptor);
        q.writeInt(type);
        q.writeString(value);
        try {
            callback.transact(1, q, null, IBinder.FLAG_ONEWAY);
        } catch (RemoteException e) {
            throw new AssertionError(e);
        }
    }

    private static final class Service extends Binder {
        private final String descriptor, name;
        private volatile boolean alive = true;

        Service(String descriptor) {
            this.descriptor = descriptor;
            this.name = descriptor.substring(PKG.length()).replace("Manager", "");
        }

        @Override public boolean isBinderAlive() { return alive; }

        @Override public void linkToDeath(DeathRecipient recipient, int flags) { Vendor.DEATHS.add(recipient::binderDied); }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            data.enforceInterface(descriptor);
            if (code == GET_VERSION || code == GET_HASH) {
                reply.writeNoException();
                if (code == GET_VERSION) reply.writeInt(1);
                else reply.writeString(hash);
                return true;
            }
            int first = 0, last = 0;
            String arguments;
            if (name.equals("ProjectorFocus") && code == 1) {
                callback = data.readStrongBinder();
                arguments = "callback";
            } else if (name.equals("Temperature") && code == 1) {
                heat = data.readStrongBinder();
                arguments = "callback";
            } else if (words && code == 1 && (name.equals("GmTv") || name.equals("GmAudio"))) {     // those of the MT9681, whose events a test sends itself
                arguments = "callback";
            } else {
                List<String> all = new ArrayList<>();
                if (!words && code == SET_COLORS && name.equals("GmTv")) {              // the window, which values, and those of the seven colours
                    for (int i = 0; i < 2; i++) all.add(String.valueOf(data.readInt()));
                    for (byte b : data.createByteArray()) all.add(String.valueOf(b));
                }
                if (!words && code == GET_EXT_DEC_INFO && name.equals("GmTv")) all.add(data.readString());
                while (data.dataAvail() > 0) {
                    int w = data.readInt();
                    if (all.isEmpty()) first = w;
                    last = w;
                    all.add(String.valueOf(w));
                }
                arguments = String.join(", ", all);
            }
            Vendor.Fate f = Vendor.asked(name + " " + code + "(" + arguments + ")");
            if (f == Vendor.Fate.LOST) throw new RemoteException("lost");
            if (f == Vendor.Fate.REFUSED) return false;
            if (!arguments.isEmpty()) Vendor.written(name + " " + code, last);
            reply.writeNoException();
            switch (name + " " + code) {
                case "System 36": Vendor.systemUi = first; break;
                case "System 32": Vendor.bootAnim = first; break;
                case "System 37": reply.writeInt(Vendor.systemUi); break;
                case "System 33": reply.writeInt(Vendor.bootAnim); break;
                case "Power 2": reply.writeInt(1); break;
                default: answer(name + " " + code, reply);
            }
            return true;
        }

        /** Four bytes of {@code all} from {@code at} as the parcel has them, the first one lowest. */
        private static int word(byte[] all, int at) {
            int w = 0;
            for (int i = 0; i < Integer.BYTES && at + i < all.length; i++) w |= (all[at + i] & 0xff) << (Byte.SIZE * i);
            return w;
        }

        /** A struct is a word that it is there, its size with this word, and its fields; a yes stands before it, but for getHdmiInfo. */
        private static void answer(String call, Parcel reply) {
            Object other = Vendor.OTHERS.get(call);
            if (other instanceof String) reply.writeString((String) other);
            if (other instanceof Double) reply.writeDouble((Double) other);
            if (other != null) return;
            int[] fields = Vendor.STRUCTS.get(call);
            if (fields == null || !call.equals(GET_HDMI_INFO)) reply.writeInt(Vendor.answer(call));
            byte[] bytes = Vendor.BYTES.get(call);
            if (bytes != null && !words) reply.writeByteArray(bytes);
            if (bytes != null && words) {
                reply.writeInt(bytes.length);
                for (int i = 0; i < bytes.length; i += Integer.BYTES) reply.writeInt(word(bytes, i));
            }
            if (fields == null) return;
            reply.writeInt(1);
            reply.writeInt((fields.length + 1) * Integer.BYTES);
            for (int f : fields) reply.writeInt(f);
        }
    }
}
