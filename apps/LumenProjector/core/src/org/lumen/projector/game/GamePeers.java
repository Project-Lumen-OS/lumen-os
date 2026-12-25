// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.util.Log;

import org.lumen.hdmiports.GameDevices;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** {@link GamePeer} from the framework, by the one console rule of lumen-hdmiports GameDevice. Never on the main thread. */
public final class GamePeers {
    private static final String TAG = "LumenGame";
    private static final int LINES_MAX = 64;
    /** The devices that are in the log already: names and makers' numbers of consoles are known from there alone. */
    private static final Set<String> LOGGED = new HashSet<>();

    private GamePeers() {}

    /** What stands behind HDMI {@code port} by the framework's list. */
    public static GamePeer behind(Context c, int port) {
        List<HdmiDeviceInfo> list = connected(c);
        return list == null ? GamePeer.UNKNOWN : of(list, port);
    }

    /**
     * What stands behind the one HDMI input of a projector. The inputs of the HDMI app carry copies of the devices, which get a
     * name with their update (a PlayStation 5 is "Playback_1" for 0.4 s); a device that is only just found is not known yet.
     */
    public static GamePeer behindTheInput(Context c) {
        List<HdmiDeviceInfo> list = connected(c);
        if (list == null) list = new ArrayList<>();
        try {
            TvInputManager m = c.getSystemService(TvInputManager.class);
            if (m != null) for (TvInputInfo in : m.getTvInputList()) if (in.getHdmiDeviceInfo() != null) list.add(in.getHdmiDeviceInfo());
        } catch (Throwable t) {
            Log.w(TAG, "TV inputs: " + t);
        }
        GamePeer p = of(list, GameDevices.ANY_PORT);
        return p.isConsole() || GameDevices.settled(list, GameDevices.ANY_PORT) ? p : GamePeer.UNKNOWN;
    }

    private static GamePeer of(List<HdmiDeviceInfo> list, int port) {
        List<String> lines = new ArrayList<>();
        for (HdmiDeviceInfo d : GameDevices.sources(list, port)) lines.add(GameDevices.describe(d));
        log(lines);
        GameDevices.Console found = GameDevices.find(list, port);
        return found == null ? GamePeer.none(lines.toString()) : GamePeer.console(found.name, found.label(), found.key(), found.toString());
    }

    private static List<HdmiDeviceInfo> connected(Context c) {
        try {
            HdmiControlManager m = c.getSystemService(HdmiControlManager.class);
            List<HdmiDeviceInfo> l = m == null ? null : m.getConnectedDevices();
            return l == null ? null : new ArrayList<>(l);
        } catch (Throwable t) {
            Log.w(TAG, "CEC device list: " + t);
            return null;
        }
    }

    private static synchronized void log(List<String> lines) {
        if (LOGGED.size() > LINES_MAX) LOGGED.clear();
        for (String s : lines) if (LOGGED.add(s)) Log.i(TAG, "CEC device " + s);
    }
}
