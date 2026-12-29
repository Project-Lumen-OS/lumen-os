// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.setup.net;

import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;

import org.lumen.system.HotspotRules;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Scan-result grouping and WifiConfiguration building (PSK, SAE, OWE, open). */
public final class WifiUtil {
    public static final int SEC_OPEN = 0, SEC_OWE = 1, SEC_PSK = 2, SEC_SAE = 3, SEC_OTHER = 4;

    private WifiUtil() {}

    public static final class Ap {
        public final String ssid;
        public int level;        // dBm of the strongest BSS
        public int sec;
        public boolean saved;
        public int networkId = -1;

        public Ap(String ssid) { this.ssid = ssid; }

        public boolean secured() { return sec == SEC_PSK || sec == SEC_SAE || sec == SEC_OTHER; }

        public int bars() {
            int l = level;
            if (l >= -55) return 4;
            if (l >= -66) return 3;
            if (l >= -77) return 2;
            return 1;
        }
    }

    public static String unquote(String s) {
        if (s == null) return null;
        if ("<unknown ssid>".equals(s)) return null;
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) return s.substring(1, s.length() - 1);
        return s;
    }

    public static String quote(String s) {
        return "\"" + s + "\"";
    }

    /** Security of a BSS from its security types; PSK wins over SAE for transition networks. */
    static int security(ScanResult r) {
        Set<Integer> has = new HashSet<>();
        int[] types = r.getSecurityTypes();
        for (int t : types) has.add(switch (t) {
            case WifiConfiguration.SECURITY_TYPE_OPEN -> SEC_OPEN;
            case WifiConfiguration.SECURITY_TYPE_OWE -> SEC_OWE;
            case WifiConfiguration.SECURITY_TYPE_PSK -> SEC_PSK;
            case WifiConfiguration.SECURITY_TYPE_SAE -> SEC_SAE;
            default -> SEC_OTHER;
        });
        if (types.length == 0) has.add(capability(r.capabilities == null ? "" : r.capabilities));
        // WPA2/WPA3 transition networks: the framework adds SAE. EAP / WEP / WAPI: TvSettings. OWE transition: open is upgradable
        for (int sec : new int[] {SEC_PSK, SEC_SAE, SEC_OTHER, SEC_OPEN, SEC_OWE}) if (has.contains(sec)) return sec;
        return SEC_OTHER;
    }

    /** What the older text of a scan says. */
    private static int capability(String c) {
        if (c.contains("EAP") || c.contains("WEP")) return SEC_OTHER;
        if (c.contains("PSK")) return SEC_PSK;
        if (c.contains("SAE")) return SEC_SAE;
        return c.contains("OWE") ? SEC_OWE : SEC_OPEN;
    }

    /** De-duplicated by SSID (strongest BSS), saved/connected flags, sorted by signal. */
    public static List<Ap> group(List<ScanResult> results, List<WifiConfiguration> saved) {
        Map<String, Ap> by = new HashMap<>();
        if (results != null) for (ScanResult r : results) {
            String ssid = name(r);
            if (ssid == null || ssid.isEmpty() || ssid.indexOf('\u0000') >= 0) continue;
            Ap ap = by.get(ssid);
            if (ap == null) {
                by.put(ssid, ap = new Ap(ssid));
                ap.level = r.level;
                ap.sec = security(r);
            }
            ap.level = Math.max(ap.level, r.level);
        }
        if (saved != null) for (WifiConfiguration c : saved) {
            Ap ap = by.get(unquote(c.SSID));
            if (ap == null) continue;
            ap.saved = true;
            ap.networkId = c.networkId;
        }
        List<Ap> out = new ArrayList<>(by.values());
        out.sort(Comparator.comparing((Ap a) -> !a.saved).thenComparing(a -> -a.level));
        return out;
    }

    private static String name(ScanResult r) {
        String ssid = r.getWifiSsid() == null ? null : unquote(r.getWifiSsid().toString());
        return ssid != null ? ssid : r.SSID;
    }

    public static WifiConfiguration config(String ssid, int sec, String password, boolean hidden) {
        WifiConfiguration c = new WifiConfiguration();
        c.SSID = quote(ssid);
        c.hiddenSSID = hidden;
        switch (sec) {
            case SEC_PSK:
                c.setSecurityParams(WifiConfiguration.SECURITY_TYPE_PSK);
                c.preSharedKey = quote(password);
                break;
            case SEC_SAE:
                c.setSecurityParams(WifiConfiguration.SECURITY_TYPE_SAE);
                c.preSharedKey = quote(password);
                break;
            case SEC_OWE:
                c.setSecurityParams(WifiConfiguration.SECURITY_TYPE_OWE);
                break;
            default:
                c.setSecurityParams(WifiConfiguration.SECURITY_TYPE_OPEN);
                break;
        }
        return c;
    }

    /** Whether a network can have this name. Its spaces belong to it, also those at its ends. */
    public static boolean name(String ssid) {
        return !ssid.isEmpty() && ssid.getBytes(StandardCharsets.UTF_8).length <= HotspotRules.NAME_MAX_BYTES;
    }

    /** Whether a network of this security can have this password: at least 8 characters for WPA2, any for WPA3, 63 at most. */
    public static boolean password(int sec, String pw) { return pw.length() >= (sec == SEC_PSK ? 8 : 1) && pw.length() <= 63; }

    /** Saved configuration for an SSID (privileged list, NETWORK_SETTINGS), or null. */
    public static WifiConfiguration findSaved(List<WifiConfiguration> saved, String ssid) {
        if (saved == null || ssid == null) return null;
        for (WifiConfiguration c : saved) if (ssid.equals(unquote(c.SSID))) return c;
        return null;
    }

    /** Wrong-password counter of a saved network (0 when not saved). */
    public static int wrongPasswordCount(WifiConfiguration c) {
        if (c == null) return 0;
        try {
            WifiConfiguration.NetworkSelectionStatus st = c.getNetworkSelectionStatus();
            return st.getDisableReasonCounter(WifiConfiguration.NetworkSelectionStatus.DISABLED_BY_WRONG_PASSWORD);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static boolean disabledByWrongPassword(WifiConfiguration c) {
        if (c == null) return false;
        try {
            return c.getNetworkSelectionStatus().getNetworkSelectionDisableReason()
                    == WifiConfiguration.NetworkSelectionStatus.DISABLED_BY_WRONG_PASSWORD;
        } catch (Throwable t) {
            return false;
        }
    }
}
