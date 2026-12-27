// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import android.content.Context;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.util.Log;

import org.lumen.hdmiports.GameDevice;
import org.lumen.hdmiports.HdmiPort;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.home.App;
import org.lumen.home.R;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HDMI inputs and those of other TV inputs.
 *
 * CEC child inputs (TvInputInfo.getParentId() != null) are grouped under their HDMI port, so a
 * console shows once as "PlayStation 5" with the subtitle "HDMI 1", never twice. Runs on io.
 */
public final class InputSource {
    private InputSource() {}

    public static final String TVINPUT_PKG = "org.lumen.tvinput";
    private static final Pattern HW = Pattern.compile("/HW(\\d+)$");

    /**
     * The Inputs chips' cards: every HDMI port of ours as the HDMI app reports it (lumen-hdmiports, its one port
     * state, its order), then the inputs of other TV inputs from the framework (ours too when the HDMI app does not
     * answer). Each card: {@code desc} the port's name, {@code title} the name of what is on it (empty without one),
     * {@code state} a port state. PortChip makes the chip's lines. A name of the user is in both already: the HDMI app
     * and Android say it (InputNames).
     */
    public static List<Card> inputs(Context c) {
        TvInputManager tim = c.getSystemService(TvInputManager.class);
        // the one HDMI port state (lumen-hdmiports, org.lumen.tvinput PortState): never decided here
        List<HdmiPort> ports = HdmiPorts.read(c);
        List<Card> out = ports == null ? new ArrayList<>() : portCards(c, tim, ports);
        if (tim != null) out.addAll(otherInputs(c, tim, ports == null));
        return out;
    }

    private static List<Card> portCards(Context c, TvInputManager tim, List<HdmiPort> ports) {
        List<Card> out = new ArrayList<>();
        int[] showing = HdmiPorts.shown(c);
        for (HdmiPort p : ports) {
            if (p.inputId == null || isHidden(c, tim, p.inputId)) continue;
            Card k = new Card(Card.INPUT, p.inputId, "");
            k.icon = R.drawable.ic_hdmi;
            k.pkg = TVINPUT_PKG;
            k.showing = contains(showing, p.port);
            portCard(k, p);
            // the device's own input routes to it; on an asleep device the HDMI app's viewer offers OK to wake
            k.intent = TvContract.buildChannelUriForPassthroughInput(p.target()).toString();
            out.add(k);
        }
        return out;
    }

    /** What Android itself says; {@code ours}: the HDMI ports too, because the HDMI app has not answered. */
    private static List<Card> otherInputs(Context c, TvInputManager tim, boolean ours) {
        List<Card> out = new ArrayList<>();
        List<TvInputInfo> all;
        try {
            all = tim.getTvInputList();
        } catch (Throwable t) {
            Log.w(App.TAG, "tv inputs: " + t);
            return out;
        }
        ArrayList<TvInputInfo> tops = new ArrayList<>();
        HashMap<String, List<TvInputInfo>> children = new HashMap<>();
        for (TvInputInfo ii : all) {
            if (isHidden(c, ii)) continue;
            if (!ours && ours(ii)) continue;               // the HDMI app's ports, above
            if (ii.getParentId() != null) {
                children.computeIfAbsent(ii.getParentId(), k -> new ArrayList<>()).add(ii);
            } else if (ii.getType() != TvInputInfo.TYPE_TUNER || ii.isPassthroughInput()) {
                tops.add(ii);
            }
        }
        // ours first (HW1, HW2: an HDMI app without port states), then other passthrough inputs
        tops.sort(Comparator.comparing((TvInputInfo i) -> !ours(i)).thenComparingInt(InputSource::port).thenComparing(TvInputInfo::getId));
        for (TvInputInfo ii : tops) {
            Card k = new Card(Card.INPUT, ii.getId(), "");
            List<TvInputInfo> kids = children.get(ii.getId());
            k.icon = icon(kids != null && !kids.isEmpty() ? kids.get(0).getHdmiDeviceInfo() : null);
            k.pkg = ii.getServiceInfo().packageName;
            k.desc = label(c, ii);
            int st;
            try {
                st = tim.getInputState(ii.getId());
            } catch (Throwable t) {
                st = TvInputManager.INPUT_STATE_DISCONNECTED;
            }
            k.state = PortChip.ofTif(st);
            k.intent = TvContract.buildChannelUriForPassthroughInput(ii.getId()).toString();
            out.add(k);
        }
        return out;
    }

    private static boolean ours(TvInputInfo i) { return TVINPUT_PKG.equals(i.getServiceInfo().packageName); }

    /** The user hid the input in the TV settings. */
    private static boolean isHidden(Context c, TvInputManager tim, String inputId) {
        try {
            TvInputInfo ii = tim == null ? null : tim.getTvInputInfo(inputId);
            return ii != null && isHidden(c, ii);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean isHidden(Context c, TvInputInfo ii) {
        try {
            return ii.isHidden(c);
        } catch (Throwable t) {
            return false;
        }
    }

    private static String label(Context c, TvInputInfo ii) {
        try {
            CharSequence l = ii.loadCustomLabel(c);
            if (l == null || l.length() == 0) l = ii.loadLabel(c);
            if (l != null && l.length() > 0) return l.toString();
        } catch (Throwable e) {
            // its app is gone or does not answer: the number of the port is its name
        }
        int p = port(ii);
        return p > 0 ? "HDMI " + p : ii.getId();
    }

    static int port(TvInputInfo ii) {
        Matcher m = HW.matcher(ii.getId());
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException e) {
                // no number of ours: the device tells its port
            }
        }
        HdmiDeviceInfo d = ii.getHdmiDeviceInfo();
        return d != null ? d.getPortId() : 0;
    }

    private static int icon(HdmiDeviceInfo dev) {
        if (dev == null) return R.drawable.ic_hdmi;
        switch (dev.getDeviceType()) {
            case HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM:
                return R.drawable.ic_soundbar;
            case HdmiDeviceInfo.DEVICE_PLAYBACK:
                return GameDevice.brand(dev.getDisplayName(), dev.getVendorId(), true) != null ? R.drawable.ic_gamepad
                        : R.drawable.ic_player;
            case HdmiDeviceInfo.DEVICE_RECORDER:
            case HdmiDeviceInfo.DEVICE_TUNER:
                return R.drawable.ic_player;
            default:
                return R.drawable.ic_hdmi;
        }
    }

    /**
     * The card of one of our HDMI ports, as the HDMI app describes it (lumen-hdmiports HdmiPort): its state, the port's
     * name ({@code desc}), the name of what is on it ({@code title}, empty without one), the glyph of its kind in a
     * softened brand accent. Plain Java (PortChipTest).
     */
    static void portCard(Card k, HdmiPort p) {
        k.desc = p.label;
        k.title = p.title != null ? p.title : "";
        k.state = p.state;
        if ("console".equals(p.kind)) k.icon = R.drawable.ic_gamepad;
        else if ("player".equals(p.kind)) k.icon = R.drawable.ic_player;
        k.color = p.accent == 0 || p.accent == NEUTRAL_ACCENT ? 0 : CecNames.softAccent(p.accent);
    }

    /** The TV input app's colour for a device without a brand accent. */
    private static final int NEUTRAL_ACCENT = 0xFF3A3F47;

    private static boolean contains(int[] a, int v) {
        if (a != null) for (int x : a) if (x == v) return true;
        return false;
    }
}
