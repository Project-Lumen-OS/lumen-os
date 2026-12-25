// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.hardware.hdmi.IHdmiCecVolumeControlFeatureListener;
import android.hardware.hdmi.IHdmiControlService;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The HDMI-CEC service of Android as an app reaches it over Binder, with a soundbar on ARC. It writes down what an app changes. */
final class FakeCec {
    static final String VOLUME = HdmiControlManager.CEC_SETTING_NAME_VOLUME_CONTROL_MODE, SWITCH = HdmiControlManager.CEC_SETTING_NAME_SYSTEM_AUDIO_CONTROL;
    final Map<String, Integer> settings = new HashMap<>();
    final List<String> changes = new ArrayList<>();
    boolean systemAudio = true, soundbar = true;
    private IHdmiCecVolumeControlFeatureListener volume;

    FakeCec(Application app) {
        settings.put(HdmiControlManager.CEC_SETTING_NAME_HDMI_CEC_ENABLED, 1);
        settings.put(SWITCH, 1);
        settings.put(VOLUME, 1);
        IHdmiControlService s = (IHdmiControlService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {IHdmiControlService.class},
                (p, m, a) -> answer(m.getName(), m.getReturnType(), a));
        shadowOf(app).setSystemService(Context.HDMI_CONTROL_SERVICE, new HdmiControlManager(s));
    }

    /** Anybody sets CEC volume control: the settings page, another app. */
    void setVolume(int v) throws Exception {
        settings.put(VOLUME, v);
        volume.onHdmiCecVolumeControlFeature(v);
    }

    private Object answer(String call, Class<?> type, Object[] a) throws Exception {
        switch (call) {
            case "getSupportedTypes": return new int[] {HdmiDeviceInfo.DEVICE_TV};
            case "getDeviceList": return soundbar ? Collections.singletonList(HdmiDeviceInfo.cecDeviceBuilder().setLogicalAddress(5).setPhysicalAddress(0x1000)
                    .setPortId(1).setDeviceType(HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM).setVendorId(0).setDisplayName("LG SOUND BAR").build()) : new ArrayList<>();
            case "getCecSettingIntValue": return settings.get((String) a[0]);
            case "setCecSettingIntValue":
                changes.add(a[0] + "=" + a[1]);
                settings.put((String) a[0], (Integer) a[1]);
                return null;
            case "getSystemAudioMode": return systemAudio;
            case "setSystemAudioMode":
                changes.add("system audio " + a[0]);
                systemAudio = (Boolean) a[0];
                return null;
            case "addHdmiCecVolumeControlFeatureListener":
                volume = (IHdmiCecVolumeControlFeatureListener) a[0];
                return null;
            default: return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : null;
        }
    }
}
