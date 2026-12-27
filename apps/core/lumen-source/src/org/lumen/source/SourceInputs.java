// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.source;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Bundle;
import android.util.Log;

import org.lumen.projector.R;

import org.lumen.hdmiports.HdmiPort;
import org.lumen.hdmiports.HdmiPorts;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Our HDMI inputs as the TV input framework lists them (org.lumen.tvinput's port inputs "HW&lt;port&gt;", CEC devices as
 * child inputs), like the stock jumpToHdmi reads them: type HDMI without a parent, keyed by port, CONNECTED or not.
 * Plus the names of the port and of the device on it, as Lumen Home and the menu show them (HdmiPort). Any thread, never throws.
 */
final class SourceInputs {
    static final String TVINPUT_PKG = "org.lumen.tvinput";
    private static final Pattern HW = Pattern.compile("/HW(\\d+)$");

    /** Port -> input id, ascending. */
    final TreeMap<Integer, String> ids = new TreeMap<>();
    final Set<Integer> connected = new HashSet<>();
    private final Map<Integer, String> labels = new HashMap<>();
    private final Map<Integer, String> devices = new HashMap<>();

    static SourceInputs read(Context c) {
        SourceInputs s = new SourceInputs();
        try {
            TvInputManager tim = c.getSystemService(TvInputManager.class);
            List<TvInputInfo> all = tim == null ? null : tim.getTvInputList();
            if (all == null) return s;
            for (TvInputInfo i : all) {
                int port = port(i);
                if (port > 0 && i.getParentId() == null && i.getType() == TvInputInfo.TYPE_HDMI) s.ids.put(port, i.getId());
            }
            List<HdmiPort> ports = HdmiPorts.read(c);
            if (ports != null) s.told(ports);
            else s.framework(c, tim, all);
        } catch (Throwable t) {
            Log.w(SourceKey.TAG, "inputs: " + t);
        }
        return s;
    }

    /** The one port state (lumen-hdmiports, org.lumen.tvinput PortState): +5V as the stock "signal in", the names. */
    private void told(List<HdmiPort> ports) {
        for (HdmiPort p : ports) {
            if (p.plugged()) connected.add(p.port);
            labels.put(p.port, p.label);
            if (p.title != null) devices.put(p.port, p.title);
        }
    }

    /** An older HDMI app tells no port states: what the framework knows of the ports and of the devices on them. */
    private void framework(Context c, TvInputManager tim, List<TvInputInfo> all) {
        Map<String, Integer> portOf = new HashMap<>();
        ids.forEach((port, id) -> portOf.put(id, port));
        for (TvInputInfo i : all) {
            Integer port = portOf.get(i.getId()), parent = portOf.get(i.getParentId());
            if (port != null) {
                CharSequence custom = i.loadCustomLabel(c);
                if (custom != null && !custom.toString().isBlank()) labels.put(port, custom.toString().trim());
                if (tim.getInputState(i.getId()) == TvInputManager.INPUT_STATE_CONNECTED) connected.add(port);
            } else if (parent != null) {
                HdmiDeviceInfo d = i.getHdmiDeviceInfo();
                CharSequence n = d != null ? d.getDisplayName() : i.loadLabel(c);
                if (n != null && n.length() > 0) devices.putIfAbsent(parent, n.toString());
            }
        }
    }

    int[] ports() { return ids.keySet().stream().mapToInt(p -> p).toArray(); }

    String name(Context c, int port) {
        return labels.containsKey(port) ? labels.get(port) : c.getString(R.string.lumen_source_hdmi, port);
    }

    String device(int port) { return devices.get(port); }

    /** The port on screen now, else {@link SourceCycle#HOME}, also when it is not known. Worker thread. */
    static int onScreen(Context c) {
        int[] shown = HdmiPorts.shown(c);
        return shown == null || shown.length == 0 ? SourceCycle.HOME : shown[0];
    }

    /**
     * The installed HDMI viewer keeps its own banner quiet after a Source key switch (manifest mark of
     * org.lumen.tvinput, Lumen OS 1.0.11 on). An older viewer (an image that still ships an earlier TV input app) shows
     * its banner in the card's place, so for HDMI steps the card stands aside there. Any thread.
     */
    static boolean viewerQuiet(Context c) {
        try {
            Bundle m = c.getPackageManager().getApplicationInfo(TVINPUT_PKG, PackageManager.GET_META_DATA).metaData;
            return m != null && m.getBoolean(QUIET_MARK, false);
        } catch (Throwable t) {
            return false;
        }
    }

    static final String QUIET_MARK = "org.lumen.tvinput.source_key_quiet";

    private static int port(TvInputInfo i) {
        if (i == null || i.getId() == null || i.getServiceInfo() == null
                || !TVINPUT_PKG.equals(i.getServiceInfo().packageName)) return -1;
        Matcher m = HW.matcher(i.getId());
        return m.find() ? Integer.parseInt(m.group(1)) : -1;
    }
}
