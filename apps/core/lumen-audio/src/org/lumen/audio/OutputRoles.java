// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiopolicy.AudioProductStrategy;
import android.os.SystemClock;
import android.util.Log;

import java.util.List;

/**
 * OutputRoles: the two outputs media must not take on its own, only as the user's choice. Both are "non default" devices of
 * the media strategy (AOSP DEVICE_ROLE_DISABLED): the engine leaves them out of its own route, a preferred device wins over
 * the role. The roles and the connection below live in AudioService, a reboot forgets them, and every evaluation of
 * {@link SoundOutput} sets them again. Its thread. Log tag LumenOutRole.
 * <ul>
 *   <li>SPDIF. The vendor audio policies list "Spdif" as attached, a jack or not, and AOSP plays media on an attached SPDIF
 *       and on ARC beside every other output. With a Bluetooth speaker the route was {bt_a2dp, spdif}, and AudioService
 *       takes SPDIF for the stream volume: the keys moved the level of a jack that is not there and never the speaker's
 *       (Z9X 2026-10-24). Where the optical jack is real and chosen, the role goes before SPDIF becomes the preferred
 *       device: AOSP keeps the two roles apart.</li>
 *   <li>A 3.5 mm jack that senses no plug ({@link Jack#MANUAL}, Z9X HB). Stock never connects it: the choice is only
 *       setForceUse(FOR_MEDIA, HEADPHONES) in its patched policy. AOSP routes only to a connected device, so the wired
 *       output is connected ONCE (what WiredAccessoryManager sends for a real plug) and never removed: a removal
 *       broadcasts ACTION_HEADSET_PLUG 0 and AUDIO_BECOMING_NOISY, and players pause (Kodi, HB rig 2026-11-15).</li>
 * </ul>
 * The Bluetooth stack drops its active A2DP device when a wired output is added (AOSP ActiveDeviceManager), so the one that
 * was active before the connection is made active again on the next evaluation within {@link #RESTORE_MS}.
 */
final class OutputRoles {
    private static final String TAG = "LumenOutRole";
    private static final long RESTORE_MS = 10_000L;
    private static final int JACK = AudioDeviceInfo.TYPE_WIRED_HEADPHONES, SPDIF = AudioDeviceInfo.TYPE_LINE_DIGITAL;
    private String restoreBt;
    private long restoreUntil;

    /**
     * Start of an evaluation on a projector with a {@link Jack#MANUAL} jack: its output connected when it is not, the role
     * set first, so that AOSP never routes to it on its own. True when it was connected now: "devices added" evaluates again
     * with it listed.
     */
    boolean connectJack(AudioManager am, AudioProductStrategy media, boolean chosen, String why) {
        restoreBt(why);
        if (jackListed(am)) return false;
        role(am, media, JACK, !chosen, why);
        List<String> active = BtA2dp.active();
        am.setWiredDeviceConnectionState(device(JACK), 1);
        Log.i(TAG, why + ": 3.5 mm output connected for good" + (chosen ? " (chosen)" : ", out of the default route"));
        if (!active.isEmpty()) {
            restoreBt = active.get(0);
            restoreUntil = SystemClock.uptimeMillis() + RESTORE_MS;
        }
        return true;
    }

    /**
     * End of an evaluation, after the preferred media device is set: leaving Headphones the new device is preferred first, so
     * taking the jack out of the route never leaves a moment without a preferred one.
     */
    void settleJack(AudioManager am, AudioProductStrategy media, boolean chosen, String why) {
        if (jackListed(am)) role(am, media, JACK, !chosen, why);
    }

    /** {@code aside}: SPDIF out of the media route; else back in it, for the optical jack as the choice. */
    void spdif(AudioManager am, AudioProductStrategy media, boolean aside, String why) {
        role(am, media, SPDIF, aside, why);
    }

    private static boolean jackListed(AudioManager am) {
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (AutoOutput.pathOf(d.getType()) == MediaPath.WIRED) return true;
        }
        return false;
    }

    private static void role(AudioManager am, AudioProductStrategy media, int type, boolean aside, String why) {
        boolean now = false;
        for (AudioDeviceAttributes a : am.getNonDefaultDevicesForStrategy(media)) now |= a.getType() == type;
        if (now == aside) return;
        boolean ok = aside ? am.setDeviceAsNonDefaultForStrategy(media, device(type)) : am.removeDeviceAsNonDefaultForStrategy(media, device(type));
        Log.i(TAG, why + ": output type " + type + (aside ? " out of the default media route" : " back in the media route (chosen)")
                + (ok ? "" : " REFUSED"));
    }

    private void restoreBt(String why) {
        String addr = restoreBt;
        if (addr == null) return;
        if (SystemClock.uptimeMillis() > restoreUntil) {
            restoreBt = null;
            return;
        }
        if (!BtA2dp.connected().contains(addr) || BtA2dp.active().contains(addr)) return;
        restoreBt = null;
        BtA2dp.activateIfNeeded(addr, why + " (dropped by the 3.5 mm connection)");
    }

    private static AudioDeviceAttributes device(int type) {
        return new AudioDeviceAttributes(AudioDeviceAttributes.ROLE_OUTPUT, type, "");
    }
}
