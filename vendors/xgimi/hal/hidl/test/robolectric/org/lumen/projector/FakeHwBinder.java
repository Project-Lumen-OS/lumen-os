// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.os.HwBinder;
import android.os.HwParcel;
import android.os.IHwBinder;
import android.os.IHwInterface;
import android.os.RemoteException;

import java.util.NoSuchElementException;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;

/** hwbinder in a test: IGmpf/default is the {@link Vendor}, its codes as the vendor's own interface numbers them. */
@Implements(value = HwBinder.class, isInAndroidSdk = false)
public class FakeHwBinder {
    private static final int GET_SYSTEM_UI_STATE = 390, SET_SYSTEM_UI_STATE = 391, GET_BOOT_ANIM_STATE = 394, SET_BOOT_ANIM_STATE = 395;
    private static final int GO_TO_BOOT_COMPLETED = 237, CONNECT_FOCUS_MANAGER = 298, SET_SYSTEM_LISTENER = 428, SET_TEMPERATURE_LISTENER = 440;
    /** getHdmiInfo, the corners, the light of each colour and the hashes of an interface answer their struct alone, the others a yes before it. */
    private static final String GET_HDMI_INFO = "662", GET_CORNERS = "186", GET_COLORS = "179";
    static final String GET_HASH_CHAIN = "g2 " + 0x0f485348;
    /** It brings the corners that the other one answers from then on. */
    private static final int SET_CORNERS = 185;

    /** The callback that the app registered. */
    static volatile HwBinder callback;
    /** The other one, for the events of the system: null until the app wants them. */
    static volatile HwBinder system;
    /** The one for the events of the guard over the heat. */
    static volatile HwBinder heat;

    @Implementation protected static void __staticInitializer__() {}

    @Implementation protected void __constructor__() {}

    @Implementation protected static IHwBinder getService(String descriptor, String name, boolean retry) {
        if (Vendor.up && "xgimi.hardware.gmpf@1.0::IGmpf".equals(descriptor)) return new Service("");
        if (Vendor.up && Vendor.second && "xgimi.hardware.gmpf@1.0::IGmpf2".equals(descriptor)) return new Service("g2 ");
        throw new NoSuchElementException(descriptor);
    }

    /** The vendor reports a focus event. */
    static void event(int type, String value) { event(callback, type, value); }

    private static void event(HwBinder callback, int type, String value) {
        HwParcel q = new HwParcel();
        q.writeInt32(type);
        q.writeString(value);
        try {
            callback.onTransact(1, q, new HwParcel(), 0);
        } catch (RemoteException e) {
            throw new AssertionError(e);
        }
    }

    /** The vendor hands a command of the serial port on. */
    static void systemEvent(int type, String value) { event(system, type, value); }

    /** Its guard over the heat says something. */
    static void heatEvent(int type, String value) { event(heat, type, value); }

    private static final class Service implements IHwBinder {
        private final String prefix;

        Service(String prefix) { this.prefix = prefix; }

        @Override public void transact(int code, HwParcel request, HwParcel reply, int flags) throws RemoteException {
            FakeHwParcel q = Shadow.extract(request), r = Shadow.extract(reply);
            Vendor.Fate f = Vendor.asked(prefix + code + "(" + q.arguments() + ")");
            if (f == Vendor.Fate.LOST) throw new RemoteException("lost");
            r.refused = f == Vendor.Fate.REFUSED;
            if (q.last() != null && !r.refused) Vendor.written(prefix + code, q.last());
            if (code == SET_CORNERS && prefix.isEmpty() && !r.refused && FakeHwParcel.sent != null) Vendor.BYTES.put(GET_CORNERS, FakeHwParcel.sent.bytes());
            if (!prefix.isEmpty()) {
                answer(prefix + code, r);
                return;
            }
            switch (code) {
                case SET_SYSTEM_UI_STATE: Vendor.systemUi = q.readInt32(); break;
                case SET_BOOT_ANIM_STATE: Vendor.bootAnim = q.readInt32(); break;
                case GET_SYSTEM_UI_STATE: r.writeInt32(Vendor.systemUi); break;
                case GET_BOOT_ANIM_STATE: r.writeInt32(Vendor.bootAnim); break;
                case GO_TO_BOOT_COMPLETED: r.writeInt32(1); break;
                case CONNECT_FOCUS_MANAGER: q.readInt32(); callback = (HwBinder) q.readStrongBinder(); break;
                case SET_SYSTEM_LISTENER: q.readInt32(); system = (HwBinder) q.readStrongBinder(); break;
                case SET_TEMPERATURE_LISTENER: q.readInt32(); heat = (HwBinder) q.readStrongBinder(); break;
                default: answer(String.valueOf(code), r);
            }
        }

        private static void answer(String call, FakeHwParcel r) {
            Object other = Vendor.OTHERS.get(call);
            if (other instanceof String) r.writeString((String) other);
            if (other instanceof Double) r.writeDouble((Double) other);
            if (other != null) return;
            int[] fields = Vendor.STRUCTS.get(call);
            boolean alone = call.equals(GET_CORNERS) || fields != null && call.equals(GET_HDMI_INFO) || Vendor.BYTES.containsKey(call) && (call.equals(GET_COLORS) || call.equals(GET_HASH_CHAIN));
            if (!alone) r.writeInt32(Vendor.answer(call));
            if (fields != null) r.writeStruct(fields);
            byte[] bytes = Vendor.BYTES.get(call);
            if (bytes != null) r.writeBytes(bytes);
        }

        @Override public IHwInterface queryLocalInterface(String descriptor) { return null; }

        @Override public boolean linkToDeath(DeathRecipient recipient, long cookie) {
            Vendor.DEATHS.add(() -> recipient.serviceDied(cookie));
            return true;
        }

        @Override public boolean unlinkToDeath(DeathRecipient recipient) { return true; }
    }
}
