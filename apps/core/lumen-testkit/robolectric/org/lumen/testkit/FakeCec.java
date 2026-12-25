// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.hardware.hdmi.IHdmiCecSettingChangeListener;
import android.hardware.hdmi.IHdmiCecVolumeControlFeatureListener;
import android.hardware.hdmi.IHdmiControlCallback;
import android.hardware.hdmi.IHdmiControlService;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The HDMI-CEC service of Android 14 on a TV as an app reaches it over Binder, with a soundbar on ARC. It writes down what an app
 * changes and what it has the TV say.
 */
public final class FakeCec {
    public static final String VOLUME = HdmiControlManager.CEC_SETTING_NAME_VOLUME_CONTROL_MODE, SWITCH = HdmiControlManager.CEC_SETTING_NAME_SYSTEM_AUDIO_CONTROL,
            CEC = HdmiControlManager.CEC_SETTING_NAME_HDMI_CEC_ENABLED, WAKE = HdmiControlManager.CEC_SETTING_NAME_TV_WAKE_ON_ONE_TOUCH_PLAY,
            STANDBY = HdmiControlManager.CEC_SETTING_NAME_TV_SEND_STANDBY_ON_SLEEP;

    public final Map<String, Integer> settings = new HashMap<>();
    /** "tv_wake_on_one_touch_play=1", "system audio true", "standby 5", "select 0", "power on 5". */
    public final List<String> changes = new ArrayList<>();
    /** What is connected but for the soundbar. */
    public final List<HdmiDeviceInfo> sources = new ArrayList<>();
    public boolean systemAudio = true, soundbar = true;
    /** The service answers, and it takes what an app sets. */
    public boolean up = true, writable = true;
    /** The soundbar does what it is asked. */
    public boolean obeys = true;
    private IHdmiCecVolumeControlFeatureListener volume;
    private IHdmiCecSettingChangeListener onCec;

    public FakeCec(Application app) {
        for (String on : new String[] {CEC, WAKE, STANDBY, SWITCH, VOLUME}) settings.put(on, 1);
        IHdmiControlService s = (IHdmiControlService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {IHdmiControlService.class},
                (p, m, a) -> answer(m.getName(), m.getReturnType(), a));
        shadowOf(app).setSystemService(Context.HDMI_CONTROL_SERVICE, new HdmiControlManager(s));
    }

    /** Anybody sets CEC volume control: the settings page, another app. */
    public void setVolume(int v) throws Exception {
        settings.put(VOLUME, v);
        volume.onHdmiCecVolumeControlFeature(v);
    }

    /** Anybody switches HDMI-CEC: the settings of Android TV. */
    public void switchCec(boolean on) throws Exception {
        settings.put(CEC, on ? 1 : 0);
        if (onCec != null) onCec.onChange(CEC);
    }

    public boolean on(String setting) { return settings.get(setting) == 1; }

    /** What came since the last look. */
    public List<String> taken() {
        List<String> out = new ArrayList<>(changes);
        changes.clear();
        return out;
    }

    public static HdmiDeviceInfo device(int address, int port, int type, String name) {
        return HdmiDeviceInfo.cecDeviceBuilder().setLogicalAddress(address).setPhysicalAddress(port << 12).setPortId(port).setDeviceType(type)
                .setVendorId(0).setDisplayName(name).setDevicePowerStatus(HdmiControlManager.POWER_STATUS_ON).build();
    }

    private List<HdmiDeviceInfo> devices() {
        List<HdmiDeviceInfo> all = new ArrayList<>(sources);
        if (soundbar) all.add(device(5, 1, HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM, "LG SOUND BAR"));
        return all;
    }

    private Object answer(String call, Class<?> type, Object[] a) throws Exception {
        if ("getSupportedTypes".equals(call)) return new int[] {HdmiDeviceInfo.DEVICE_TV};
        if (!up) throw new IllegalStateException("no HDMI-CEC service");
        switch (call) {
            case "getDeviceList": return devices();
            case "getCecSettingIntValue": return settings.get((String) a[0]);
            case "setCecSettingIntValue":
                if (!writable) throw new IllegalArgumentException(a[0] + " cannot be set");
                changes.add(a[0] + "=" + a[1]);
                settings.put((String) a[0], (Integer) a[1]);
                if (CEC.equals(a[0]) && onCec != null) onCec.onChange(CEC);
                return null;
            case "getSystemAudioMode": return systemAudio;
            case "setSystemAudioMode":
                changes.add("system audio " + a[0]);
                if (obeys) systemAudio = (Boolean) a[0];
                return null;
            case "deviceSelect":
                changes.add("select " + a[0]);
                ((IHdmiControlCallback) a[1]).onComplete(HdmiControlManager.RESULT_SUCCESS);
                return null;
            case "sendStandby":
                for (HdmiDeviceInfo d : devices()) if (d.getId() == (Integer) a[1]) changes.add("standby " + d.getLogicalAddress());
                return null;
            case "powerOnRemoteDevice":
                changes.add("power on " + a[0]);
                return null;
            case "addHdmiCecVolumeControlFeatureListener":
                volume = (IHdmiCecVolumeControlFeatureListener) a[0];
                return null;
            case "addCecSettingChangeListener":
                if (CEC.equals(a[0])) onCec = (IHdmiCecSettingChangeListener) a[1];
                return null;
            default: return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : null;
        }
    }
}
