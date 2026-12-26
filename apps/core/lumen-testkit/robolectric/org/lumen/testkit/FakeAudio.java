// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import android.app.Application;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioGain;
import android.media.AudioManager;
import android.media.audiopolicy.AudioProductStrategy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowAudioManager;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * Android's sound system as the engine of AOSP 14 behaves: the preferred device of the media strategy plays while it is
 * connected. Without one a removable output goes before the speaker, and ARC and SPDIF play beside it unless their role is
 * "non default". It writes down what reaches the audio HAL.
 */
@Implements(AudioManager.class)
public class FakeAudio extends ShadowAudioManager {
    private static final AudioProductStrategy MEDIA = strategy();
    /** Audio HAL parameters and vendor calls, in their order. */
    public final List<String> hal = new ArrayList<>();
    /** Every setWiredDeviceConnectionState: type and state. */
    public final List<String> plugs = new ArrayList<>();
    /** The types whose role is "non default". */
    public final List<Integer> aside = new ArrayList<>();
    /** The preferred device of the media strategy, null without one. */
    public AudioDeviceAttributes preferred;
    /** The policy takes no preferred device. */
    public boolean refuses;
    private final List<Runnable> listeners = new ArrayList<>();

    public static FakeAudio of(Application app) { return Shadow.extract(app.getSystemService(AudioManager.class)); }

    private static AudioDeviceInfo device(int type, String addr, String name) {
        Object port = ReflectionHelpers.callConstructor(hidden("android.media.AudioDevicePort"), new ClassParameter<>((Class) hidden("android.media.AudioHandle"), null),
                ClassParameter.from(String.class, name), ClassParameter.from(List.class, new ArrayList<>()),
                ClassParameter.from(AudioGain[].class, null), ClassParameter.from(int.class, AudioDeviceInfo.convertDeviceTypeToInternalDevice(type)),
                ClassParameter.from(String.class, addr), ClassParameter.from(int[].class, null), ClassParameter.from(int[].class, null),
                ClassParameter.from(List.class, new ArrayList<>()));
        return ReflectionHelpers.callConstructor(AudioDeviceInfo.class, new ClassParameter<>((Class) port.getClass(), port));
    }

    private static Class<?> hidden(String name) { return ReflectionHelpers.loadClass(FakeAudio.class.getClassLoader(), name); }

    /** A device is there from now on, and everybody hears it. */
    public AudioDeviceInfo connect(int type, String addr, String name) {
        AudioDeviceInfo d = device(type, addr, name);
        addOutputDevice(d, true);
        changed();
        return d;
    }

    public void disconnect(AudioDeviceInfo d) {
        removeOutputDevice(d, true);
        changed();
    }

    /** The types media plays on now. */
    public List<Integer> route() {
        List<Integer> there = new ArrayList<>(), out = new ArrayList<>();
        for (AudioDeviceInfo d : getDevices(AudioManager.GET_DEVICES_OUTPUTS)) there.add(d.getType());
        if (preferred != null && there.contains(preferred.getType())) return Arrays.asList(preferred.getType());
        there.removeAll(aside);
        for (int t : new int[] {AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_DEVICE,
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER}) {
            if (out.isEmpty() && there.contains(t)) out.add(t);
        }
        for (int t : new int[] {AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_LINE_DIGITAL}) if (there.contains(t)) out.add(t);
        return out;
    }

    private void changed() { for (Runnable r : new ArrayList<>(listeners)) r.run(); }

    private static AudioProductStrategy strategy() {
        Class<?> group = hidden("android.media.audiopolicy.AudioProductStrategy$AudioAttributesGroup");
        Object media = ReflectionHelpers.callConstructor(group, ClassParameter.from(int.class, 1), ClassParameter.from(int.class, AudioManager.STREAM_MUSIC),
                ClassParameter.from(AudioAttributes[].class, new AudioAttributes[] {new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()}));
        Object groups = java.lang.reflect.Array.newInstance(group, 1);
        java.lang.reflect.Array.set(groups, 0, media);
        return ReflectionHelpers.callConstructor(AudioProductStrategy.class, ClassParameter.from(String.class, "media"), ClassParameter.from(int.class, 5),
                new ClassParameter<>((Class) groups.getClass(), groups));
    }

    @Implementation
    protected static List<AudioProductStrategy> getAudioProductStrategies() { return Arrays.asList(MEDIA); }

    @Implementation
    protected List<AudioDeviceAttributes> getDevicesForAttributes(AudioAttributes a) {
        List<AudioDeviceAttributes> out = new ArrayList<>();
        for (int t : route()) {
            for (AudioDeviceInfo d : getDevices(AudioManager.GET_DEVICES_OUTPUTS)) if (d.getType() == t) { out.add(new AudioDeviceAttributes(d)); break; }
        }
        return out;
    }

    @Implementation
    protected void addOnDevicesForAttributesChangedListener(AudioAttributes a, Executor e, AudioManager.OnDevicesForAttributesChangedListener l) {
        listeners.add(() -> e.execute(() -> l.onDevicesForAttributesChanged(a, getDevicesForAttributes(a))));
    }

    @Implementation
    protected List<AudioDeviceAttributes> getPreferredDevicesForStrategy(AudioProductStrategy s) {
        return preferred == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(preferred));
    }

    @Implementation
    protected boolean setPreferredDeviceForStrategy(AudioProductStrategy s, AudioDeviceAttributes d) {
        if (refuses || aside.contains(d.getType()) && d.getType() == AudioDeviceInfo.TYPE_LINE_DIGITAL) return false;   // one role at a time
        preferred = d;
        changed();
        return true;
    }

    @Implementation
    protected boolean removePreferredDeviceForStrategy(AudioProductStrategy s) {
        preferred = null;
        changed();
        return true;
    }

    @Implementation
    protected List<AudioDeviceAttributes> getNonDefaultDevicesForStrategy(AudioProductStrategy s) {
        List<AudioDeviceAttributes> out = new ArrayList<>();
        for (int t : aside) out.add(new AudioDeviceAttributes(AudioDeviceAttributes.ROLE_OUTPUT, t, ""));
        return out;
    }

    @Implementation
    protected boolean setDeviceAsNonDefaultForStrategy(AudioProductStrategy s, AudioDeviceAttributes d) {
        aside.add(d.getType());
        return true;
    }

    @Implementation
    protected boolean removeDeviceAsNonDefaultForStrategy(AudioProductStrategy s, AudioDeviceAttributes d) {
        return aside.remove((Integer) d.getType());
    }

    @Implementation
    protected void setWiredDeviceConnectionState(AudioDeviceAttributes d, int state) {
        plugs.add(d.getType() + "=" + state);
        if (state == 1) connect(d.getType(), d.getAddress(), "");
    }

    @Implementation
    @Override
    protected void setParameters(String kv) {
        hal.add(kv);                                                // Robolectric's own wants a ';' that Android does not
    }
}
