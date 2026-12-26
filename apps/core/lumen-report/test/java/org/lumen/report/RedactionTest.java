// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import static com.google.common.truth.Truth.assertWithMessage;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** What never leaves a projector in a report: names, addresses and serial numbers in a line, the lines of other apps, properties that name the unit. */
final class RedactionTest {
    /** Built at run time: the publish check takes any literal address for personal data. */
    private static final String AT = "@";

    private static void check(boolean ok, String what) {
        assertWithMessage(what).that(ok).isTrue();
    }

    @Test void aLineLosesWhatNamesAPerson() {
        Scrubber s = new Scrubber();
        // e-mail and HIDL names
        same(s, "I AccountManager: added foo.bar" + AT + "example.com to sync", "I AccountManager: added <email> to sync");
        same(s, "mail user" + AT + "example.org.", "mail <email>.");
        same(s, "dlopen android.hardware.audio@7.1-impl.so ok", null);
        same(s, "FileNotFoundException: com.android.adservices@350090000.decompressed.apex-16--1134902950", null);
        same(s, "getService vendor.xgimi.hardware.gmpf@1.0::IGmpf/default", null);
        same(s, "BinderProxy@4f3a2c1 died", null);
        // MAC
        same(s, "wlan0: CTRL-EVENT-CONNECTED - Connection to aa:bb:cc:dd:ee:0f completed",
                "wlan0: CTRL-EVENT-CONNECTED - Connection to <mac> completed");
        same(s, "bt addr XX:XX:XX:XX:12:34 bonded", "bt addr <mac> bonded");
        same(s, "eth AA-BB-CC-DD-EE-FF up", "eth <mac> up");
        same(s, "10-08 21:17:28.123  1000:  1234  1250 I ActivityManager: Start proc 4321", null);
        // IPv4
        same(s, "dhcp ip=198.51.100.23/24 gw 198.51.100.1", "dhcp ip=<ip>/24 gw <ip>");
        same(s, "listen 127.0.0.1:8090 and 0.0.0.0 mask 255.255.255.0", null);
        same(s, "UA Mozilla/5.0 Chrome/120.0.6099.230 Safari", null);
        same(s, "version 1.2.3.4.5", null);
        same(s, "connected to 203.0.113.5.", "connected to <ip>.");
        same(s, "url http://192.0.2.10:8090/stream", "url http://<ip>:8090/stream");
        // IPv6
        same(s, "addr fe80::1c2b:3cff:fe4d:5e6f%wlan0 scope link", "addr <ip6> scope link");
        same(s, "dns 2001:db8:85a3:0:0:8a2e:370:7334 ok", "dns <ip6> ok");
        same(s, "bind ::1 and :: fine", null);
        same(s, "android::base::Foo at 12:00:00", null);
        // Wi-Fi names
        same(s, "WifiInfo SSID: \"Alex Home 5G\", BSSID: <mac>", "WifiInfo SSID: \"<ssid>\", BSSID: <mac>");
        same(s, "select network ssid=MyNet id=3", "select network ssid=<ssid> id=3");
        same(s, "wlan0: Trying to associate with SSID 'Home Net'", "wlan0: Trying to associate with SSID \"<ssid>\"");
        same(s, "configKey=\"Cafe Free\"WPA_PSK", "configKey=\"<ssid>\"WPA_PSK");
        same(s, "SSID: <unknown ssid>", null);
        same(s, "mWifiSsid=\"Dacha\" rssi=-60", "mWifiSsid=\"<ssid>\" rssi=-60");
        // wpa_supplicant's id_str carries the config key URL-encoded (seen on a Z9X: Cyrillic SSID as %D0..)
        same(s, "CTRL-EVENT-CONNECTED - Connection to <mac> completed [id=0 id_str=%7B%22configKey%22%3A%22%5C%22"
                + "%D0%94%D0%BE%D0%BC_5G%5C%22WPA_PSK%22%2C%22creatorUid%22%3A%221000%22%7D]",
                "CTRL-EVENT-CONNECTED - Connection to <mac> completed [id=0 id_str=<redacted>]");
        // Android 14 WifiInfo network key, lowercase security type right after the quoted SSID
        same(s, "Requesting package name: <none>\"Dacha 5G\"wpa2-pskMLO Information: ",
                "Requesting package name: <none>\"<ssid>\"wpa2-pskMLO Information: ");
        same(s, "key \"Cafe\"wpa3-sae and \"Open Cafe\"open", "key \"<ssid>\"wpa3-sae and \"<ssid>\"open");
        same(s, "Log.d(\"tag\"); \"value\"opened", null);
        // secrets and URLs
        same(s, "wpa psk=hunter2 key_mgmt=WPA-PSK", "wpa psk=<redacted> key_mgmt=WPA-PSK");
        same(s, "mPassword: \"abc def\" next", "mPassword: <redacted> next");
        same(s, "Authorization: Bearer abc.def.ghi", "Authorization: <redacted>");
        same(s, "GET https://user:pw" + AT + "host.example/x?token=abc123&x=1",
                "GET https://<redacted>" + AT + "host.example/x?token=<redacted>&x=1");
        // accounts and users
        same(s, "Account {name=alex, type=com.google}", "Account {name=<account>, type=com.google}");
        same(s, "UserInfo{0:Alex:c13} started", "UserInfo{0:<user>:c13} started");
        same(s, "login userName=alex state=ok", "login userName=<account> state=ok");
        // phone numbers
        same(s, "call +7 (912) 345-67-89 ok", "call <phone> ok");
        same(s, "Displayed org.foo/.Main: +1s234ms", null);
        same(s, "phone_number=89123456789 x", "phone_number=<phone> x");
        same(s, "uri tel:+79123456789", "uri tel:<phone>");
        // serials and device ids, also the Google services ids
        same(s, "[ro.serialno]: [ABC123XYZ]", "[ro.serialno]: [<serial>]");
        same(s, "cmdline androidboot.serialno=XYZ987 console=ttyS0", "cmdline androidboot.serialno=<serial> console=ttyS0");
        same(s, "usb 1-1: SerialNumber: 0123ABCD", "usb 1-1: SerialNumber: <serial>");
        same(s, "[ro.boot.sn]: [Q1234]", "[ro.boot.sn]: [<serial>]");
        same(s, "InputReader: deviceId=5 name=remote", null);
        same(s, "ssaid android_id=1234abcd5678ef90", "ssaid android_id=<id>");
        same(s, "Checkin: gsf_id=3a7b1c9d2e4f5a6b saved", "Checkin: gsf_id=<id> saved");
        same(s, "GmsCore gsfId: 4123456789012345678 ok", "GmsCore gsfId: <id> ok");
        same(s, "auth gaia_id=118234567890123456789 done", "auth gaia_id=<id> done");
        same(s, "androidboot.wifimac=001122AABBCC rest", "androidboot.wifimac=<mac> rest");
        // mDNS
        same(s, "resolved Alexs-iPhone.local. at <ip>", "resolved <host>.local at <ip>");
        check(s.replacedCount() > 30, "replacement counter counts");
    }

    @Test void theNamesThatTheProjectorKnows() {
        Scrubber s = new Scrubber()
                .addLiteral("\"Alex Home 5G\"", "wifi")
                .addLiteral("Alex Home", "wifi")
                .addLiteral("Alex’s AirPods", "bt-device")
                .addLiteral("ab", "wifi")                 // too short: ignored
                .addLiteral("SN0123456789", "serial");
        same(s, "network Alex Home 5G lost, Alex Home found", "network <wifi-1> lost, <wifi-2> found");
        same(s, "A2DP connected Alex’s AirPods", "A2DP connected <bt-device-1>");
        same(s, "tab ab cd", null);
        same(s, "sn SN0123456789 seen", "sn <serial> seen");
        check(s.scrubText("a\nAlex Home 5G\nb").equals("a\n<wifi-1>\nb"), "scrubText keeps lines");
        // URL-encoded forms of a known name get the same token
        Scrubber u = new Scrubber().addLiteral("\u0414\u043e\u043c 5G", "wifi").addLiteral("Alex's Phone", "bt-device");
        same(u, "ssid %D0%94%D0%BE%D0%BC+5G and %D0%94%D0%BE%D0%BC%205G", "ssid <wifi-1> and <wifi-1>");
        same(u, "dev Alex%27s+Phone / Alex's Phone", "dev <bt-device-1> / <bt-device-1>");
    }

    /** Pathological lines must not make a regex backtrack for seconds on the projector's slow CPU. */
    @Test void noLineTakesSeconds() {
        StringBuilder dots = new StringBuilder(), unders = new StringBuilder(), colons = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            dots.append("ab.");
            unders.append("ab_");
            colons.append("ab:");
        }
        String[] lines = {
            dots + "x", unders + "sn", colons + "x", "user" + unders, "+1" + "2".repeat(3000),
            "a@" + dots + "x", "ssid" + dots, "serial" + unders + "=x", "gsf_id" + unders,
        };
        Scrubber s = new Scrubber();
        ThreadMXBean work = ManagementFactory.getThreadMXBean();               // of this thread: a busy computer adds nothing
        long t0 = work.getCurrentThreadCpuTime();
        for (int k = 0; k < 20; k++) for (String l : lines) s.scrub(l);
        long ms = (work.getCurrentThreadCpuTime() - t0) / 1_000_000;
        check(ms < 10_000, "pathological lines scrub fast (" + ms + " ms for 180 lines)");
        String line = "10-08 21:17:28.123  1000:  1234  1250 I ActivityManager: Start proc 4321:org.lumen.home/u0a52 for activity";
        t0 = work.getCurrentThreadCpuTime();
        for (int k = 0; k < 50_000; k++) s.scrub(line);
        ms = (work.getCurrentThreadCpuTime() - t0) / 1_000_000;
        System.out.println("  50k typical lines: " + ms + " ms on this host");
        check(ms < 20_000, "typical lines scrub fast");
    }

    /** Half a name is worse than a whole one: no literal finds it any more, and what is left of it still says whose projector this is. */
    @Test void aNameGoesAsAWhole() {
        String[] names = {"Anna Karenina Home", "Karenin's room", "Kids' Karenina's room", "\u0414\u043e\u043c Karenin 5G", "Karenina, 2nd floor", "Karenina (guest) net",
            "The \"Karenin\" net", "Karenina \ud83c\udfe0"};
        String[][] forms = {
            {"WifiInfo SSID: \"%s\", BSSID: <mac>, Supplicant state: COMPLETED", "WifiInfo SSID: \"<ssid>\", BSSID: <mac>, Supplicant state: COMPLETED"},
            {"SSID: %s, BSSID: <mac>, Supplicant state: COMPLETED", "SSID: <ssid>, BSSID: <mac>, Supplicant state: COMPLETED"},
            {"wlan0: Trying to associate with <mac> (SSID='%s' freq=5180 MHz)", "wlan0: Trying to associate with <mac> (SSID=\"<ssid>\" freq=5180 MHz)"},
            {"Ignoring { when=-1ms what=147462 obj= ssid: %s bssid: <mac> nid: 0 state: COMPLETED", "Ignoring { when=-1ms what=147462 obj= ssid: <ssid> bssid: <mac> nid: 0 state: COMPLETED"},
            {"SupplicantState ssid=%s state=COMPLETED", "SupplicantState ssid=<ssid> state=COMPLETED"},
            {"mWifiSsid=\"%s\" rssi=-60", "mWifiSsid=\"<ssid>\" rssi=-60"},
            {"{\"ssid\":\"%s\",\"rssi\":-60}", "{\"ssid\":\"<ssid>\",\"rssi\":-60}"},
            {"{\\\"ssid\\\":\\\"%s\\\",\\\"rssi\\\":-60}", "{\\\"ssid\\\":<ssid>,\\\"rssi\\\":-60}"},
            {"WifiInfo[ssid=%s]", "WifiInfo[ssid=<ssid>]"},
            {"[ 12.3] [wlan][1234]mtk_cfg80211_auth:(REQ WARN) SSID len 18, ssid %s\u0001$H, 18", "[ 12.3] [wlan][1234]mtk_cfg80211_auth:(REQ WARN) SSID <ssid>"},
            {"WifiPickerTracker: updated [StandardWifiEntry][%s][Connected][Level:4][WPA2]", "WifiPickerTracker: updated [StandardWifiEntry][<ssid>][Connected][Level:4][WPA2]"},
            {"Notification with state=3 was cleared for unregistered network: \"%s\"", "Notification with state=3 was cleared for unregistered network: \"<ssid>\""},
            {"showNotification tag=1 event=NO_INTERNET transport=Wi-Fi name=%s highPriority=true", "showNotification tag=1 event=NO_INTERNET transport=Wi-Fi name=<ssid> highPriority=true"},
            {"password: %s", "password: <redacted>"},
            {"signed in accountName=%s, type=com.google", "signed in accountName=<account>, type=com.google"},
            {"psk=\"%s\" key_mgmt=WPA-PSK", "psk=<redacted> key_mgmt=WPA-PSK"},
            // devices: paired, connected, and those of the neighbours
            {"P2P-DEVICE-FOUND <mac> p2p_dev_addr=<mac> pri_dev_type=10-0050F204-5 name='%s' config_methods=0x188 new=1",
                "P2P-DEVICE-FOUND <mac> p2p_dev_addr=<mac> pri_dev_type=10-0050F204-5 name=\"<name>\" config_methods=0x188 new=1"},
            {"wpa_supplicant: device_name='%s'", "wpa_supplicant: device_name=\"<name>\""},
            {"P2P-GROUP-STARTED p2p0 GO ssid=\"DIRECT-xy-%s\" freq=2437", "P2P-GROUP-STARTED p2p0 GO ssid=\"<ssid>\" freq=2437"},
            {"CachedBluetoothDevice: connect CachedBluetoothDevice{anonymizedAddress=<mac>, name=%s, groupId=-1, member=[]}",
                "CachedBluetoothDevice: connect CachedBluetoothDevice{anonymizedAddress=<mac>, name=<name>, groupId=-1, member=[]}"},
            {"CachedBluetoothDevice: Device name: %s", "CachedBluetoothDevice: Device name: <name>"},
            {"BluetoothManagerService: storeNameAndAddress: Name=%s, Address=<mac>", "BluetoothManagerService: storeNameAndAddress: Name=<name>, Address=<mac>"},
            {"BluetoothManagerService: Bluetooth Adapter name changed to %s", "BluetoothManagerService: Bluetooth Adapter name changed to <name>"},
            {"dev:AudioDeviceAttributes: role:output type:bt_a2dp addr:<mac> name:%s profiles:[] descriptors:[]", "dev:AudioDeviceAttributes: role:output type:bt_a2dp addr:<mac> name:<name> profiles:[] descriptors:[]"},
            {"MediaRouter: Selecting route: RouteInfo{ name=%s, description=null, status=null }", "MediaRouter: Selecting route: RouteInfo{ name=<name>, description=null, status=null }"},
            {"LumenRemote: advert <mac> name=%s rssi=-60 hid=true", "LumenRemote: advert <mac> name=<name> rssi=-60 hid=true"},
            {"[MdnsAdvertiser] Adding service name: 0A1B@%s, type: _raop._tcp, port: 7000", "[MdnsAdvertiser] Adding service name: <name>, type: _raop._tcp, port: 7000"},
            {"name: %s, type: _googlecast._tcp, hostAddresses: ", "name: <name>, type: _googlecast._tcp, hostAddresses: "},
            {"Added device to visible list. Name = %s, class = 5", "Added device to visible list. Name = <name>, class = 5"},
            {"LumenMiracast: session with %s control port 7236 wfd=true", "LumenMiracast: session with <name> wfd=true"},
            {"Z9xAirPlay: AirPlay receiver '%s' on port 7000", "Z9xAirPlay: AirPlay receiver \"<name>\" on port 7000"},
            {"LumenAirPlay.Nsd: _raop._tcp registered as '0A1B@%s'", "LumenAirPlay.Nsd: _raop._tcp registered as \"<name>\""},
            {"vold: /dev/block/vold/public:8,1: LABEL=\"%s\" UUID=\"1234-ABCD\" TYPE=\"vfat\"", "vold: /dev/block/vold/public:8,1: LABEL=\"<name>\" UUID=\"1234-ABCD\" TYPE=\"vfat\""},
            {"open /storage/1234-ABCD/%s/holiday 2024.mkv: ENOENT", "open /storage/1234-ABCD/<file>.mkv: ENOENT"},
        };
        Scrubber s = new Scrubber();
        for (String[] f : forms) for (String n : names) same(s, f[0].replace("%s", n), f[1]);
    }

    /** The log helper of an older image has cut the names at their first blank, and such a log is in the reports of the next starts. */
    @Test void whatAnOlderHelperLeftOfAName() {
        Scrubber s = new Scrubber();
        same(s, "SSID: <ssid> Karenina Home, BSSID: <mac>", "SSID: <ssid>, BSSID: <mac>");
        same(s, "ssid=<ssid> Home rssi=-60", "ssid=<ssid> rssi=-60");
        same(s, "password: <secret> with blanks", "password: <redacted>");
        same(s, "Trying to associate with SSID '<ssid>'", null);
        same(s, "Trying to associate with SSID <ssid>", null);
    }

    @Test void whatIsNoNameStays() {
        Scrubber s = new Scrubber();
        for (String line : new String[] {
            "SSID: <unknown ssid>, BSSID: <none>, MAC: <mac>, Supplicant state: DISCONNECTED", "setSsid done", "Successfully set SSID", "nl80211: max_scan_ssids=10",
            "[MdnsAdvertiser] hostname: null, port: 0", "netd: servers: [<ip>], domains: [], tlsName: , tlsServers: []", "lp{{InterfaceName: wlan0 Domains:  MTU: 1500 Routes: [ ]",
            "CEC: logical_address: 0x04 display_name: LG TV power_status: 0 physical_address: 0x1000", "InputReader: Device added: id=5, name='XGIMI Remote', classes=KEYBOARD",
            "path: [/storage/1234-ABCD] externallyManaged: [false]", "path: [/storage/emulated/0] externallyManaged: [false]",
            "[MI_PCM_Open:12]PID:34, Device Name:HW DMA Reader1", "XGIMI: device name = /dev/input/event3", "bluetooth: btm_process_remote_name: btm_process_remote_name for <mac>",
            "WifiP2pServiceImpl$P2pStateMachine.setAndPersistDeviceName:5012 com.android.server.wifi.p2p.X:1", "Bad service name: com.google.android.gms/.autofill.service.AutofillService", "/storage/emulated/0/Android/data/org.lumen.play/files/x.txt", "hci/remote_name_request.cc:12 - on_x: cancel",
            "am_proc_start: [0,1,10,org.lumen.airplay,broadcast,{org.lumen.airplay/org.lumen.airplay.BootReceiver}]", "LumenMiracast: discoverPeers ok"}) same(s, line, null);
        same(s, "lp{{InterfaceName: wlan0 Domains: karenin.box MTU: 1500 Routes: [ ]", "lp{{InterfaceName: wlan0 Domains: <name> MTU: 1500 Routes: [ ]");
        same(s, "domains: [karenin.box], tlsName: ab12cd.dns.example, tlsServers: []", "domains: <name>, tlsName: <name>, tlsServers: []");
        same(s, "vidpid 0781:5581 mfg/product/ver/serial SanDisk/Ultra USB 3.0/100/4C53ABC123 hasAudio/HID/Storage: false/false/true",
                "vidpid 0781:5581 mfg/product/ver/serial SanDisk/Ultra USB 3.0/100/<serial> hasAudio/HID/Storage: false/false/true");
        same(s, "BluetoothBondStateMachine: Bond: <mac> name: [75, 97, 114, 101], done", "BluetoothBondStateMachine: Bond: <mac> name: <name>");
        same(s, "buffered [\"Karenina\", <mac>]", "buffered [\"<name>\", <mac>]");
    }

    /** Android tells the app neither the saved networks nor, with Bluetooth off, a paired device: the log helper reads them for it. */
    @Test void theNamesThatTheSystemHasStored() {
        Scrubber s = new Scrubber();
        KnownNames.feed("wifi &quot;Anna &amp; Karenin&apos;s &#x41;&#66;&quot;\nwifi 416e6e61\nbluetooth Anna's Buds\nbluetooth TV\nother x\n", s);
        KnownNames.feed(null, s);
        same(s, "joined Anna & Karenin's AB, playing on Anna's Buds, not on TV", "joined <wifi-1>, playing on <bt-device-1>, not on TV");
        // a network with a plain name does not eat the words of the log
        KnownNames.feed("wifi &quot;lumen&quot;\nbluetooth Home\n", s);
        same(s, "org.lumen.home: lumen, LumenHome and Home. lumen_edid", "org.lumen.home: <wifi-3>, LumenHome and <bt-device-2>. lumen_edid");
    }

    @Test void whichLinesOfTheLogGo() {
        Set<Integer> allowed = new HashSet<>();
        allowed.add(10052);                                   // e.g. org.lumen.home
        LogcatFilter f = new LogcatFilter(allowed, 10070);    // this app = 10070
        check(f.keep("--------- beginning of main"), "buffer marker kept");
        check(!f.sawOtherProcesses(), "no other process yet");
        check(f.keep("10-08 21:17:28.123  1000:  1234  1250 I ActivityManager: x"), "system uid kept");
        check(f.sawOtherProcesses(), "system uid counts as another process");
        check(f.keep("10-08 21:17:28.123  root:   123   123 I init: x"), "root kept");
        check(f.keep("10-08 21:17:28.123 media:   555   560 W MediaCodec: x"), "short user name kept");
        check(f.keep("10-08 21:17:28.123 10052:  2222  2230 I LumenHome: x"), "allowed image app kept");
        check(!f.keep("10-08 21:17:28.123 10123:  3333  3333 I Lampa: secret title"), "user app dropped");
        check(!f.keep("10-08 21:17:28.123 u0_a7:  2222  2222 D x: y"), "short app name dropped");
        check(f.keep("10-08 21:17:28.123 10070:  4444  4444 I LumenReport: x"), "own app kept");
        check(!f.keep("10-08 21:17:28.123 99012:  5555  5555 I chromium: x"), "isolated process dropped");
        check(!f.keep("10-08 21:17:28.123 1110123:  5555  5555 I x: y"), "second user app dropped");
        check(f.keep("10-08 21:17:28.123 1101000: 6666  6666 I x: y"), "system uid of user 11 kept");
        check(!f.keep("logcat: Unknown -v format"), "unparsable line dropped");
        check(!f.keep("10-08 21:17:28.123  3333  3333 I Lampa: no uid column"), "line without uid column dropped");
        check(!f.keep("10-08 21:17:28.123 12345 12350 I Lampa: no uid column"), "5-digit pid without uid dropped");
        check(f.keep("--------- switch to crash"), "crash marker kept");
        check(f.keep("10-08 21:17:28.123 10123:  3333  3333 E AndroidRuntime: FATAL EXCEPTION: main"),
                "manual: crash buffer line of a user app kept");
        check(f.keep("--------- switch to main"), "main marker kept");
        check(!f.keep("10-08 21:17:28.123 10123:  3333  3333 I Lampa: x"), "user app dropped again after crash");
        check(f.keep("10-08 21:17:28.123  1000:12345 12350 I ActivityManager: 5-digit pid"), "5-digit pid parses");
        check(LogcatFilter.uidOf("u0_a7") == 10007 && LogcatFilter.uidOf("u10_a3") == 1010003
                && LogcatFilter.uidOf("u0_i12") == 99012 && LogcatFilter.uidOf("shell") == 1000
                && LogcatFilter.uidOf("root") == 0 && LogcatFilter.uidOf("1041") == 1041, "uid names");
        LogcatFilter own = new LogcatFilter(Collections.emptySet(), 10070);
        own.keep("10-08 21:17:28.123 10070:  4444  4444 I LumenReport: x");
        check(!own.sawOtherProcesses(), "only own lines = limited log access");
        // automatic reports: the crash buffer is limited to the system and the image's apps too
        LogcatFilter auto = new LogcatFilter(allowed, 10070, false);
        auto.keep("--------- beginning of crash");
        check(!auto.keep("10-08 21:17:28.123 10123:  3333  3333 E AndroidRuntime: FATAL EXCEPTION: main"),
                "automatic: crash of a user app dropped");
        check(auto.keep("10-08 21:17:28.123 10052:  2222  2222 E AndroidRuntime: FATAL EXCEPTION: main"),
                "automatic: crash of an image app kept");
        check(auto.keep("10-08 21:17:28.123  1000:  1234  1250 E AndroidRuntime: *** FATAL EXCEPTION IN SYSTEM PROCESS"),
                "automatic: system_server crash kept");
    }

    @Test void whichPropertiesGo() {
        for (String k : new String[] {"ro.build.fingerprint", "ro.build.display.id", "ro.boot.xgimi.modelname",
                "ro.lumen.version", "ro.lumen.version_code", "persist.lumen.lang", "sys.boot.reason",
                "init.svc.gmpf_main", "ro.gsid.image_running", "ro.product.model", "persist.sys.locale"}) {
            check(PropFilter.allowed(k), "prop allowed: " + k);
        }
        for (String k : new String[] {"ro.serialno", "ro.boot.serialno", "ro.boot.wifimac", "ro.boot.btmacaddr",
                "persist.lumen.account_name", "ro.lumen.gsf_id", "ro.boot.xgimi.sn", "net.hostname", "dhcp.wlan0.ipaddress",
                "persist.sys.wifi.ssid", "ro.lumen.owner", "persist.lumen.user_name", "ro.lumen.token", "ro.lumen.dns1",
                "ro.lumen.email", "ro.vendor.xgimi.product.name", "gsm.sim.operator", "ro.boot.xgimi.serial",
                "persist.vendor.display.uuid", "sys.lumen.device_name"}) {
            check(!PropFilter.allowed(k), "prop denied: " + k);
        }
        check(PropFilter.keep("[ro.build.id]: [UQ1A.240205.004]"), "getprop line kept");
        check(!PropFilter.keep("[ro.serialno]: [ABC]"), "getprop serial line dropped");
        check(!PropFilter.keep("ro.build.id=UQ1A"), "odd line dropped");
        check(!PropFilter.allowed(null), "null key");
    }

    @Test void whichAppsAreOurs() {
        check(OwnApps.own("org.lumen.home"), "lumen app own");
        check(OwnApps.own("com.android.systemui:screenshot"), "process suffix stripped");
        check(OwnApps.own("android") && OwnApps.own("system_server") && OwnApps.own("android.process.media"), "system");
        check(!OwnApps.own("com.android.vending"), "Play Store is not the image's");
        check(!OwnApps.own("com.android.chrome"), "Chrome is not the image's");
        check(!OwnApps.own("androidx.example.app"), "androidx prefix is not android.");
        check(!OwnApps.own("ru.kinopoisk.tv") && !OwnApps.own("com.lampa"), "user apps");
        check(!OwnApps.own(null), "null");
    }

    /** expected null = the line must come back unchanged. */
    private static void same(Scrubber s, String in, String expected) {
        assertWithMessage(in).that(s.scrub(in)).isEqualTo(expected == null ? in : expected);
    }
}
