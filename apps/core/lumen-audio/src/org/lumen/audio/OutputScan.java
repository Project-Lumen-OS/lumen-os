// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.ParcelUuid;
import android.util.Log;

import org.lumen.hdmiports.CecBus;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * OutputScan: the sound outputs of the shared output menu, read from the framework only (no vendor HAL), the same on
 * every Lumen projector. Connected outputs with their real names: the CEC OSD name of the audio system on HDMI ARC
 * (HdmiControlManager.getConnectedDevices, as the HDMI-CEC page reads it), the Bluetooth alias (BtA2dp.name) and the USB
 * product name; Bluetooth A2DP devices the stack has connected but not made active are listed too (BtA2dp.connected). Paired Bluetooth audio devices that are not connected are the offline
 * rows (a normal A2DP connect through {@link BtA2dp#connect}). Where media plays now: the media route
 * (getDevicesForAttributes) by what the listener hears (OutputRules.HEARD), never by list order. Off the main thread, but for {@link #outputs};
 * never throws.
 */
public final class OutputScan {
    private static final String TAG = "LumenOutScan";
    private static final AudioAttributes MEDIA = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
    /** Bluetooth A2DP sink (Assigned Numbers, Service Class 0x110B): the device plays audio the projector sends. */
    private static final ParcelUuid A2DP_SINK = ParcelUuid.fromString("0000110B-0000-1000-8000-00805F9B34FB");

    private OutputScan() {}

    /** Everything the output page lists. */
    public static OutputDevice.Scan read(Context ctx) { return scan(ctx, true, true); }

    /** Without the paired devices that are off (one Bluetooth call each): what SoundOutput needs. */
    static OutputDevice.Scan now(Context ctx) { return scan(ctx, false, true); }

    /** The outputs of Android alone. HDMI-CEC is not asked for a soundbar: it answers late while the vendor sends, and this is for the main thread. */
    static OutputDevice.Scan outputs(Context ctx) { return scan(ctx, false, false); }

    private static OutputDevice.Scan scan(Context ctx, boolean paired, boolean cec) {
        Context app = ctx.getApplicationContext();
        List<OutputDevice> connected = new ArrayList<>();
        Set<String> btSeen = new HashSet<>();
        String playKind = null, playAddr = null;
        AudioManager am = app.getSystemService(AudioManager.class);
        try {
            if (am != null) {
                for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    String k = kindOf(d.getType());
                    if (k == null || OutputDevice.SPEAKER.equals(k)) continue;
                    if (!OutputDevice.BT.equals(k) || btSeen.add(lower(d.getAddress()))) connected.add(output(k, d));
                }
                List<String> kinds = new ArrayList<>();
                List<AudioDeviceAttributes> route = am.getDevicesForAttributes(MEDIA);
                for (AudioDeviceAttributes a : route) kinds.add(routed(a.getType()));
                playKind = OutputRules.heard(kinds);
                if (playKind != null) playAddr = route.get(kinds.indexOf(playKind)).getAddress();
            }
        } catch (Throwable t) {
            Log.w(TAG, "audio outputs: " + t);
        }
        for (String addr : BtA2dp.connected()) {               // connected, not active: AudioManager does not list it
            if (btSeen.add(lower(addr))) connected.add(new OutputDevice(OutputDevice.BT, addr, BtA2dp.name(addr), false, true));
        }
        HdmiDeviceInfo bar = cec ? CecBus.audioSystem(app) : null;
        return new OutputDevice.Scan(connected, paired ? offline(btSeen) : null, playKind, playAddr, bar != null,
                bar == null ? null : str(bar.getDisplayName()));
    }

    /** A connected output of the kind {@code k} with its name. Stock carries eARC over the plain ARC output and calls it eARC while the vendor reports the link. */
    private static OutputDevice output(String k, AudioDeviceInfo d) {
        String name = OutputDevice.BT.equals(k) ? BtA2dp.name(d.getAddress()) : null;
        if (name == null && (OutputDevice.BT.equals(k) || OutputDevice.USB.equals(k))) name = str(d.getProductName());
        boolean earc = d.getType() == AudioDeviceInfo.TYPE_HDMI_EARC || OutputDevice.ARC.equals(k) && SoundOutput.earcLinked();
        return new OutputDevice(k, d.getAddress(), name, earc, true);
    }

    /** Paired Bluetooth audio sinks that are not connected (Bluetooth on only: off, nothing can connect). */
    private static List<OutputDevice> offline(Set<String> connected) {
        List<OutputDevice> out = new ArrayList<>();
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a == null || !a.isEnabled()) return out;
            for (BluetoothDevice d : a.getBondedDevices()) {
                if (d == null || connected.contains(lower(d.getAddress())) || !audioSink(d)) continue;
                String n = d.getAlias();
                out.add(new OutputDevice(OutputDevice.BT, d.getAddress(), n != null && !n.isEmpty() ? n : d.getName(), false, false));
            }
        } catch (Throwable t) {
            Log.w(TAG, "paired devices: " + t);
        }
        return out;
    }

    /** An A2DP sink by its service list; without one, by its class (audio / video, never a remote or keyboard). */
    private static boolean audioSink(BluetoothDevice d) {
        ParcelUuid[] u = d.getUuids();
        if (u != null && u.length > 0) {
            for (ParcelUuid x : u) if (A2DP_SINK.equals(x)) return true;
            return false;
        }
        BluetoothClass c = d.getBluetoothClass();
        return c != null && c.getMajorDeviceClass() == BluetoothClass.Device.Major.AUDIO_VIDEO;
    }

    static String kindOf(int type) {
        return switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> OutputDevice.SPEAKER;
            case AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> OutputDevice.ARC;
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> OutputDevice.BT;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> OutputDevice.WIRED;
            case AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> OutputDevice.USB;
            default -> null;
        };
    }

    /** The kind of a routed type; SPDIF only where the projector has the optical jack. */
    private static String routed(int type) {
        return type == AudioDeviceInfo.TYPE_LINE_DIGITAL && SoundOutput.opticalJack() ? OutputDevice.OPTICAL : kindOf(type);
    }

    private static String str(CharSequence s) { return s == null ? null : s.toString(); }

    private static String lower(String s) { return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT); }
}
