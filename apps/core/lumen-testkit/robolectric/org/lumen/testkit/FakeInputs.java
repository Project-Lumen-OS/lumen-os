// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.media.tv.ITvInputManager;
import android.media.tv.ITvInputManagerCallback;
import android.media.tv.TvInputHardwareInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * Android's list of TV inputs over the HDMI devices that a vendor's input service reports, as Android 14 fills it (TvInputHardwareManager): the HDMI
 * app makes an input of a device or none, and whether something is plugged into a port is told to the lowest device of that port alone. Any other
 * device is connected, because its vendor says so of each. A test names {@link Builder} among its shadows.
 */
public final class FakeInputs {
    /** Ascending, as Android keeps them. */
    public final List<TvInputHardwareInfo> hardware = new ArrayList<>();
    private final Map<String, TvInputInfo> inputs = new HashMap<>();
    private ITvInputManagerCallback told;

    /** {@code devices}: the number and the port of each, ascending. */
    public FakeInputs(Application app, int[]... devices) {
        for (int[] d : devices) {
            hardware.add(new TvInputHardwareInfo.Builder().deviceId(d[0]).type(TvInputHardwareInfo.TV_INPUT_TYPE_HDMI).hdmiPortId(d[1])
                    .cableConnectionStatus(TvInputHardwareInfo.CABLE_CONNECTION_STATUS_CONNECTED).build());
        }
        ITvInputManager s = (ITvInputManager) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {ITvInputManager.class},
                (p, m, a) -> switch (m.getName()) {
                    case "registerCallback" -> {
                        told = (ITvInputManagerCallback) a[0];
                        yield null;
                    }
                    case "getHardwareList" -> hardware;
                    case "getTvInputList" -> new ArrayList<>(inputs.values());
                    case "getTvInputInfo" -> inputs.get((String) a[0]);
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        shadowOf(app).setSystemService(Context.TV_INPUT_SERVICE, new TvInputManager(s, 0));
    }

    /** Android binds the HDMI app and offers it every device; {@code plugged}: the ports with something in them. */
    public void offer(Function<TvInputHardwareInfo, TvInputInfo> app, Collection<Integer> plugged) throws Exception {
        for (TvInputHardwareInfo hw : hardware) {
            TvInputInfo i = app.apply(hw);
            if (i == null) continue;
            inputs.put(i.getId(), i);
            told.onInputAdded(i.getId());
            boolean first = hardware.stream().filter(o -> o.getHdmiPortId() == hw.getHdmiPortId()).findFirst().get() == hw;
            told.onInputStateChanged(i.getId(), !first || plugged.contains(hw.getHdmiPortId()) ? TvInputManager.INPUT_STATE_CONNECTED
                    : TvInputManager.INPUT_STATE_CONNECTED_STANDBY);
        }
    }

    /** The input that the HDMI app makes of a device, for a test of another app. */
    public static TvInputInfo input(Context c, TvInputHardwareInfo hw) {
        return new TvInputInfo.Builder(c, new ComponentName("org.lumen.tvinput", "org.lumen.tvinput.HdmiInputService"))
                .setTvInputHardwareInfo(hw).setLabel("HDMI " + hw.getHdmiPortId()).build();
    }

    /** Android's own builder without the look into the manifest of the app, which a test does not have. */
    @Implements(TvInputInfo.Builder.class)
    public static final class Builder {
        @RealObject private TvInputInfo.Builder real;

        @Implementation protected void __constructor__(Context c, ComponentName service) {
            ResolveInfo r = new ResolveInfo();
            r.serviceInfo = new ServiceInfo();
            r.serviceInfo.packageName = service.getPackageName();
            r.serviceInfo.name = service.getClassName();
            Shadow.invokeConstructor(TvInputInfo.Builder.class, real, ClassParameter.from(Context.class, c), ClassParameter.from(ResolveInfo.class, r));
        }

        @Implementation protected void parseServiceMetadata(int type) { }
    }
}
