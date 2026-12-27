// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.report;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Removes personal data from report text, one line at a time. Plain Java (no Android classes), so it is
 * RedactionTest has its cases.
 *
 * Two layers:
 *  1. literal values known on the device (saved Wi-Fi names, paired Bluetooth device names, the projector's
 *     own name, serial numbers: PersonalValues, KnownNames): every occurrence becomes a stable token (&lt;wifi-1&gt;, &lt;bt-device-2&gt;),
 *     so a log still shows that the same network or device came back;
 *  2. explicit regexes, in this order: credentials in URLs, authorization headers and secret keys, secret
 *     query parameters, e-mail addresses, MAC addresses, IPv6 and IPv4 addresses, Wi-Fi names next to their
 *     keys (and wpa_supplicant's URL-encoded id_str), names of devices, disks and files of the user, account and user names, phone
 *     numbers, serial numbers and device ids (also the Google services id: gsf_id, gaia_id), mDNS host names.
 * Kept on purpose: loopback / unspecified addresses (127.x, 0.0.0.0, ::1, ::), netmasks (255.255.255.x),
 * HIDL versions (foo@1.0, foo@7.1-impl.so) and product versions after a name ("Chrome/120.0.6099.230").
 * Best effort by design: free text that is not next to a known key can still slip through, which is why the
 * consent screen also excludes the logs of apps the user installed.
 * Not thread-safe (literal numbering); one instance per report. Lumen Installer has a copy: Java 8, Android 10.
 */
public final class Scrubber {
    private static final int CI = Pattern.CASE_INSENSITIVE;
    private static final String VALUE = "(\"[^\"]*\"|'[^']*'|[^\\s,;&}\\])]+)";
    private static final String SEP = "([\"']?\\s*[:=]\\s*)";
    /** getprop style "[key]: [value]" is accepted too. */
    private static final String PROP_SEP = "(\\]?[\"']?\\s*[:=]\\s*\\[?)";

    static final Pattern URL_CRED = Pattern.compile(
            "\\b([a-z][a-z0-9+.-]{1,15}://)[^/\\s:@'\"<>]+(?::[^/\\s@'\"<>]*)?@", CI);
    static final Pattern AUTH = Pattern.compile(
            "\\b((?:proxy-)?authorization[\"']?\\s*[:=]\\s*)(?:(?:bearer|basic|digest|token)\\s+)?[^\\s,;\"']+", CI);
    static final Pattern SECRET = Pattern.compile(
            "\\b([\\w.-]{0,40}?(?:password|passwd|passphrase|psk|pre[_-]?shared[_-]?key|wep[_-]?key\\d?|auth[_-]?token"
            + "|access[_-]?token|refresh[_-]?token|id[_-]?token|api[_-]?key|client[_-]?secret|secret|session[_-]?id"
            + "|cookie))" + SEP + VALUE, CI);
    static final Pattern QUERY = Pattern.compile(
            "([?&;](?:token|access_token|id_token|auth|key|api_key|apikey|sig|signature|password|pass|pwd|session"
            + "|sid|secret|code|ticket)=)[^&#\\s\"'<>]+", CI);
    static final Pattern EMAIL = Pattern.compile(
            "(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]+@([A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,})");
    private static final Pattern HIDL_VERSION = Pattern.compile("^\\d+\\.\\d");
    static final Pattern MAC = Pattern.compile(
            "(?<![0-9a-z])(?:(?:[0-9a-f]{2}|xx|\\*\\*)[:-]){5}(?:[0-9a-f]{2}|xx|\\*\\*)(?![0-9a-z]|[:-][0-9a-z])", CI);
    static final Pattern IPV6 = Pattern.compile(
            "(?<![0-9a-z:.])(?:[0-9a-f]{0,4}:){2,7}[0-9a-f]{0,4}(?:%[\\w.]+)?(?![0-9a-z:.])", CI);
    static final Pattern IPV4 = Pattern.compile(
            "(?<![\\w.])(?<![A-Za-z]/)((?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(?:\\.(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3})"
            + "(?!\\w|\\.\\d)");
    /** Behind the key of a name: : or =, or only blanks before a name in quotes. The quotes of a JSON text in a line have a backslash. */
    private static final String NAME_SEP = "(?:\\\\?[\"']?\\s*[:=]\\s*|\\s+(?=\\\\?[\"']))";
    static final Pattern WIFI_NAME = Pattern.compile("\\b(?:[\\w.]{0,40}(?<!b)ssid|network[_-]?name|hotspot[_-]?name|ap[_-]?name)" + NAME_SEP, CI);
    /** A passphrase may hold blanks as a name does. */
    static final Pattern PASSPHRASE = Pattern.compile(
            "\\b[\\w.-]{0,40}?(?:password|passwd|passphrase|psk|pre[_-]?shared[_-]?key|wep[_-]?key\\d?)\\\\?[\"']?\\s*[:=]\\s*", CI);
    /** wpa_supplicant and the drivers write "ssid MyNet, 5" too. */
    static final Pattern WIFI_NAME_BARE = Pattern.compile("(?<!\\w)ssid\\s+(?![\"'\\\\])(?=\\S)", CI);
    /** Android 14 lists networks as [StandardWifiEntry][MyNet][Connected][Level:4], and the warning of a bad one as network: "MyNet" or transport=Wi-Fi name=MyNet. */
    static final Pattern WIFI_ENTRY = Pattern.compile("(\\[\\w*(?:Wifi|Network)Entry\\]\\[).+?(?=\\]\\[[^\\[\\]]*\\]\\[Level:)");
    static final Pattern WIFI_NOTICE = Pattern.compile("(?:\\bnetwork:\\s*(?=\")|\\btransport=Wi-Fi name=)", CI);
    /** A name with the address of its device beside it: ["MyNet", aa:bb:...]. */
    static final Pattern BESIDE_MAC = Pattern.compile("\"[^\"]+\"(?=, <mac>)");
    /**
     * Where Android, the supplicant, the vendor and the receivers of Lumen (also older ones, which the Store has replaced or not) say the name of a
     * device: one that is paired or connected, and any phone and TV of the neighbours that Wi-Fi Direct finds. The CEC names stay, "LG TV" is a product.
     */
    static final Pattern DEVICE_NAME = Pattern.compile("(?:\\bP2P-[A-Z-]+ [^\\n]*?\\bname=(?=')"
            + "|\\b(?:[\\w.]{0,40}(?:device|remote|peer|friendly|host|client|receiver)[_ ]?name)\\s*[:=]\\s*+(?!HW |Cpu |/dev/|mtk-|btm_|ipsec|\\d+ com\\.)|\\b(?:Session|device)\\b [^\\n]+?\\bname = "
            + "|\\bname: (?=[^\\n]*?, type: _\\w+\\._(?:tcp|udp))"
            + "|\\b(?:Cached)?Bluetooth\\w*: (?:[^\\n]*?[ ,{])?name\\s*[:=]\\s*|\\bCachedBluetoothDevice\\{[^\\n]*?\\bname=|\\bAdapter name changed to\\s+"
            + "|\\btype:(?:bt|ble)_\\w+ [^\\n]*?\\bname:|\\bRouteInfo\\{ ?name=|\\badvert [^\\n]*?\\bname=|\\bWifiP2p\\w*[^\\n]*?\\bDevice:\\s*"
            + "|\\b\\w*(?:AirPlay|Miracast)\\w*(?:\\.\\w+)?\\s*: [^\\n]*?(?:receiver started as |listed as |session with |busy with |type=-?\\d+ from |registered as "
            + "|AirPlay receiver (?=')|created (?=')|trusted sender |setDeviceName |stage=NAME [^\\n]*?detail=|stage=REQUEST [^\\n]*?detail="
            + "))", CI);
    /** The name that the user gave a disk, the search domain of the network, and the host of a private DNS, which names an account there. */
    static final Pattern OTHER_NAME = Pattern.compile("\\b(?:(?-i:LABEL=(?=\"))|tlsName: ?|domains: ?)", CI);
    /** "mfg/product/ver/serial Generic/Mass Storage/1.00/ABC123 hasAudio/..." */
    static final Pattern USB_SERIAL = Pattern.compile("(mfg/product/ver/serial .*/)[^/]+(?= hasAudio)");
    /** A file of the user, in his storage or on a disk. What an app keeps for itself below Android/ stays, and so does the kind of the file. */
    static final Pattern USER_FILE = Pattern.compile("((?:/storage/(?:emulated/\\d+|(?!emulated/)[\\w-]+)|/sdcard|/mnt/(?:media_rw|user/\\d+)/[\\w-]+(?:/\\d+)?|/data/media/\\d+)/)(?!(?:\\d+/)?Android\\b|<)"
            + "(?:[^\\n]*?(\\.(?:mkv|mp4|m4v|avi|mov|wmv|webm|mpe?g|vob|iso|flv|3gp|m?ts|m2ts|mp3|flac|wav|aac|ogg|opus|m4a|ape|ds[fd]|dff|wma|jpe?g|png|gif|webp|bmp|heic|srt|ass|ssa|sub|vtt"
            + "|m3u8?|torrent|apk[sm]?|xapk|zip|rar|7z|tar|gz|img|bin|pdf|txt|log|json|xml))(?!\\w)|(?:(?!: | -> )[^\"',;)\\]}\\n])+)", CI);
    /** Words of Android in the place of a name. */
    private static final Pattern NO_NAME = Pattern.compile("\\s*|null|\\[\\]|\"\"|''");
    /** The key of the next value: a word with = behind it or one of these with a colon, and behind a comma any words with either. */
    private static final Pattern NEXT_KEY = Pattern.compile("\\s*(?:[a-z_][\\w.-]{0,40}\\s*=|(?:bssid|mac|rssi|freq|frequency|security|state|supplicant|nid|id|psk|pass"
            + "|password|passphrase|flags|level|caps|channel|link|score|linkspeed|hidden|mtu|profiles|description|addr|address|type|port|rssi)\\s*:)", CI);
    private static final Pattern NEXT_KEY_LOOSE = Pattern.compile("\\s*[a-z_][\\w. -]{0,40}[:=]", CI);
    private static final Pattern WIFI_TYPE = Pattern.compile("-?(?:wpa|wep|sae|owe|wapi|ieee8021x|none|open|suite_b|dpp|osen|passpoint)", CI);
    /** What stands there already is a token of this class or of the log helper, or a value of Android ("&lt;unknown ssid&gt;"). */
    private static final Pattern TOKEN = Pattern.compile("\\\\?[\"'\\[]?<[a-z][a-z0-9 -]{0,30}>\\\\?[\"'\\]]?", CI);
    private static final Pattern PLAIN_WORD = Pattern.compile("[A-Za-z0-9_]+");
    private static final String BEHIND_NAME = " \t,;.:)]}\\", BEFORE_NAME = " \t=:([{,<";
    /** WifiConfiguration config keys "MyNet"WPA_PSK and Android 14 network keys "MyNet"wpa2-psk (WifiInfo). */
    static final Pattern SSID_CONFIG_KEY = Pattern.compile(
            "\"[^\"\\n]{1,64}\"(?=(?:wpa|wep|sae|owe|wapi|ieee8021x|none|open|suite_b|dpp|osen|passpoint)(?![a-z]))", CI);
    /** wpa_supplicant "[id=0 id_str=%7B%22configKey%22%3A%22%5C%22MyNet%5C%22WPA_PSK..." (URL-encoded SSID). */
    static final Pattern ID_STR = Pattern.compile("\\b(id_str=)[^\\s\\]]+");
    static final Pattern ACCOUNT_OBJ = Pattern.compile("\\b(Account\\s*\\{\\s*name=)[^,}]*", CI);
    static final Pattern USER_INFO = Pattern.compile("\\b(UserInfo\\{\\d+:)[^:}]*");
    static final Pattern ACCOUNT_KEY = Pattern.compile(
            "\\b[\\w.]{0,40}?(?:account[_-]?name|user[_-]?name|login|owner[_-]?name|nick[_-]?name)[\"']?\\s*[:=]\\s*", CI);
    static final Pattern PHONE_KEY = Pattern.compile(
            "\\b([\\w.]{0,40}?(?:phone[_-]?number|phone|msisdn|line1[_-]?number|mdn))" + SEP + VALUE, CI);
    static final Pattern TEL = Pattern.compile("\\b(tel:)[+\\d][\\d().\\s-]{3,}\\d", CI);
    static final Pattern PHONE = Pattern.compile("(?<![\\w+])\\+\\d[\\d ().-]{6,18}\\d(?!\\w)");
    static final Pattern SERIAL_KEY = Pattern.compile(
            "\\b([\\w.]{0,40}?(?:serial(?:[_-]?(?:no|number|num))?|imei|meid|iccid|imsi)|(?:[A-Za-z0-9]{1,40}[._]){0,6}sn|s/n)"
            + PROP_SEP + "([^\\s,;&}\\])\\]]+)", CI);
    static final Pattern DEVICE_ID_KEY = Pattern.compile(
            "\\b([\\w.]{0,40}?(?:android[_-]?id|ssaid|advertising[_-]?id|device[_-]?id|chip[_-]?id|cpu[_-]?id|hw[_-]?id|gsf[_-]?id|gservices[_-]?id"
            + "|gaia[_-]?id|checkin[_-]?id))"
            + PROP_SEP + "([0-9a-f-]{8,})(?![0-9a-z])", CI);
    static final Pattern MAC_KEY = Pattern.compile(
            "\\b([\\w.]{0,40}?(?:mac|mac[_-]?addr(?:ess)?|bd[_-]?addr|bt[_-]?addr|ethaddr))" + PROP_SEP
            + "([0-9a-f]{12})(?![0-9a-z])", CI);
    static final Pattern MDNS = Pattern.compile("(?<![\\w.'’-])[\\w'’-]+(?:\\.[\\w-]+)*\\.local\\b\\.?", CI);

    /** What a line has to be for a rule to look at it, before the pattern costs time: the line as it is now, and the one that came to the list in small letters. */
    private interface Due { boolean test(String s, String lc); }

    /** One thing that goes, in the order of the lists: where to look, and what is done there. */
    private static final class Rule {
        final Due due;
        final BiFunction<Scrubber, String, String> change;

        Rule(Due due, BiFunction<Scrubber, String, String> change) {
            this.due = due;
            this.change = change;
        }
    }

    private static Due any(String... words) { return (s, lc) -> hasAny(lc, words); }

    /** What {@code p} finds becomes what {@code token} says; null leaves it as it is. */
    private static BiFunction<Scrubber, String, String> found(Pattern p, Function<Matcher, String> token) { return (b, s) -> b.sub(p, s, token); }

    /** The name behind {@code key} becomes {@code mark}, in quotes if {@code quotes} and it had some. */
    private static BiFunction<Scrubber, String, String> name(Pattern key, String mark, boolean quotes) { return (b, s) -> b.names(key, s, mark, quotes); }

    /** Credentials and addresses. */
    private static final Rule[] SECRETS = {
            new Rule((s, lc) -> lc.contains("://") && s.indexOf('@') >= 0, found(URL_CRED, m -> m.group(1) + "<redacted>@")),
            new Rule(any("authorization"), found(AUTH, m -> m.group(1) + "<redacted>")),
            new Rule(any("pass", "psk", "key"), name(PASSPHRASE, "<redacted>", false)),
            new Rule(any("pass", "psk", "key", "token", "secret", "session", "cookie"), found(SECRET, m -> m.group(1) + m.group(2) + "<redacted>")),
            new Rule((s, lc) -> s.indexOf('=') >= 0 && (s.indexOf('?') >= 0 || s.indexOf('&') >= 0 || s.indexOf(';') >= 0),
                    found(QUERY, m -> m.group(1) + "<redacted>")),
            new Rule((s, lc) -> s.indexOf('@') >= 0, found(EMAIL, m -> version(m.group(1)) ? null : "<email>")),
            new Rule((s, lc) -> count(s, ':') >= 5 || count(s, '-') >= 5, found(MAC, m -> "<mac>")),
            new Rule((s, lc) -> count(s, ':') >= 7 || s.contains("::"), found(IPV6, m -> somebodys6(m.group()) ? "<ip6>" : null)),
            new Rule((s, lc) -> count(s, '.') >= 3, found(IPV4, m -> somebodys4(m.group(1)) ? "<ip>" : null))};

    /** Names, files, accounts, numbers and ids. */
    private static final Rule[] NAMES = {
            new Rule(any("ssid", "network", "hotspot", "ap_name", "apname", "ap-name"), name(WIFI_NAME, "<ssid>", true)),
            new Rule((s, lc) -> lc.contains("ssid") && hasAny(lc, "supplicant", "[wlan]", "80211", "hostapd"), name(WIFI_NAME_BARE, "<ssid>", false)),
            new Rule(any("network:", "transport=wi-fi"), name(WIFI_NOTICE, "<ssid>", true)),
            new Rule(any("entry]["), found(WIFI_ENTRY, m -> m.group(1) + "<ssid>")),
            new Rule((s, lc) -> s.contains("\", <mac>"), found(BESIDE_MAC, m -> "\"<name>\"")),
            new Rule(any("p2p", "device", "remote", "peer", "friendly", "host", "client", "receiver", "bluetooth", "type:bt_", "type:ble_", "routeinfo",
                    "advert ", "airplay", "miracast", "._tcp", "._udp"), name(DEVICE_NAME, "<name>", true)),
            new Rule(any("label=\"", "tlsname:", "domains:"), name(OTHER_NAME, "<name>", true)),
            new Rule(any("/ver/serial "), found(USB_SERIAL, m -> m.group(1) + "<serial>")),
            new Rule(any("/storage/", "/sdcard/", "/media"), found(USER_FILE, m -> m.group(1) + "<file>" + (m.group(2) == null ? "" : m.group(2)))),
            new Rule((s, lc) -> s.indexOf('"') >= 0, found(SSID_CONFIG_KEY, m -> "\"<ssid>\"")),
            new Rule(any("id_str="), found(ID_STR, m -> m.group(1) + "<redacted>")),
            new Rule(any("account"), found(ACCOUNT_OBJ, m -> m.group(1) + "<account>")),
            new Rule(any("user"), found(USER_INFO, m -> m.group(1) + "<user>")),
            new Rule(any("account", "user", "login", "owner", "nick"), name(ACCOUNT_KEY, "<account>", false)),
            new Rule(any("phone", "msisdn", "line1", "mdn"), found(PHONE_KEY, m -> m.group(1) + m.group(2) + "<phone>")),
            new Rule(any("tel:"), found(TEL, m -> m.group(1) + "<phone>")),
            new Rule((s, lc) -> s.indexOf('+') >= 0, found(PHONE, m -> "<phone>")),
            new Rule(any("serial", "imei", "meid", "iccid", "imsi", "sn", "s/n"), found(SERIAL_KEY, m -> m.group(1) + m.group(2) + "<serial>")),
            new Rule(any("id"), found(DEVICE_ID_KEY, m -> m.group(1) + m.group(2) + "<id>")),
            new Rule(any("mac", "addr"), found(MAC_KEY, m -> m.group(1) + m.group(2) + "<mac>")),
            new Rule(any(".local"), found(MDNS, m -> "<host>.local"))};

    /** {value, token}, the longest value first. */
    private final List<String[]> literals = new ArrayList<>();
    private final Map<String, Integer> tokenCounts = new HashMap<>();
    private long replaced;

    /**
     * A value known on the device (saved Wi-Fi name, Bluetooth device name, the projector's name, a serial).
     * Values shorter than 3 characters are ignored (they would wreck unrelated text); the key regexes still
     * catch them next to their keys. {@code kind} names the token: "wifi" gives &lt;wifi-1&gt;, &lt;wifi-2&gt;.
     */
    public Scrubber addLiteral(String value, String kind) {
        if (value == null) return this;
        String v = value.trim();
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length() - 1);
        if (v.length() < 3) return this;
        if (known(v)) return this;
        int n = tokenCounts.merge(kind, 1, Integer::sum);
        String token = "serial".equals(kind) || "device-name".equals(kind) ? "<" + kind + ">" : "<" + kind + "-" + n + ">";
        insertLiteral(v, token);
        // the same name URL-encoded ("Cafe 5G" -> "Cafe+5G" / "Cafe%205G", non-ASCII as %XX), as wpa_supplicant
        // logs it in id_str; same token
        String enc = URLEncoder.encode(v, StandardCharsets.UTF_8);
        if (!enc.equals(v)) {
            insertLiteral(enc, token);
            if (enc.indexOf('+') >= 0) insertLiteral(enc.replace("+", "%20"), token);
        }
        return this;
    }

    private boolean known(String v) { return literals.stream().anyMatch(l -> l[0].equals(v)); }

    private void insertLiteral(String v, String token) {
        if (known(v)) return;
        literals.add(new String[] {v, token});
        literals.sort(Comparator.comparingInt(l -> -l[0].length()));
    }

    /** Number of replacements so far (summary line). */
    public long replacedCount() {
        return replaced;
    }

    /** Scrubs a multi-line text. */
    public String scrubText(String text) {
        if (text == null) return "";
        return Arrays.stream(text.split("\n", -1)).map(this::scrub).collect(Collectors.joining("\n"));
    }

    /** Scrubs one line (no '\n' inside). Returns the same instance when nothing changed. */
    public String scrub(String line) {
        if (line == null || line.isEmpty()) return line;
        String s = line;
        for (String[] l : literals) {
            if (!s.contains(l[0])) continue;
            String t = without(s, l[0], l[1]);
            if (!t.equals(s)) replaced++;
            s = t;
        }
        s = scrub(s, SECRETS);
        s = scrub(s, NAMES);
        return s.equals(line) ? line : s;
    }

    private String scrub(String s, Rule[] rules) {
        String lc = s.toLowerCase(Locale.ROOT);
        for (Rule r : rules) if (r.due.test(s, lc)) s = r.change.apply(this, s);
        return s;
    }

    // ------------------------------------------------------------------ names
    /**
     * Every name behind {@code key} goes as a whole: half of one still says whose projector this is, and no literal finds it any more. The log
     * helper of an older image has cut names at their first blank, so what follows its token goes too.
     */
    private String names(Pattern key, String s, String mark, boolean quotes) {
        Matcher m = key.matcher(s);
        StringBuilder sb = null;
        int last = 0, from = 0;
        while (from <= s.length() && m.find(from)) {
            int start = m.end(), end = nameEnd(s, start);
            from = Math.max(end, m.end());
            if (NO_NAME.matcher(s).region(start, end).matches() || TOKEN.matcher(s).region(start, end).matches()) continue;
            if (sb == null) sb = new StringBuilder(s.length());
            boolean quoted = quotes && (s.charAt(start) == '"' || s.charAt(start) == '\'');
            sb.append(s, last, start).append(quoted ? "\"" + mark + "\"" : mark);
            last = end;
            replaced++;
        }
        return sb == null ? s : sb.append(s, last, s.length()).toString();
    }

    /**
     * Where a name ends that begins at {@code i} (lumen_report.sh name_end does the same). It may hold blanks, commas, quotes and brackets: one in
     * quotes ends at the quote that closes it, a bare one where the next key begins, at a bracket that was open before it, or with the line.
     */
    private static int nameEnd(String s, int i) {
        int n = s.length(), open = 0;
        int q = i + 1 < n && s.charAt(i) == '\\' ? i + 1 : i;
        if (q < n && (s.charAt(q) == '"' || s.charAt(q) == '\'')) {
            for (int j = q + 1; j < n; j++) if (s.charAt(j) == s.charAt(q) && closes(s, j)) return j + 1;
            return n;
        }
        for (int j = i; j < n; j++) {
            char c = s.charAt(j);
            if (c == '(' || c == '[' || c == '{') open++;
            else if ((c == ')' || c == ']' || c == '}') && --open < 0) return j;
            else if ((c == ',' || c == ';') && NEXT_KEY_LOOSE.matcher(s).region(j + 1, n).lookingAt()) return j;
            else if ((c == ' ' || c == '\t' || c == '&') && NEXT_KEY.matcher(s).region(j + 1, n).lookingAt()) return j;
        }
        return n;
    }

    /** The quote at {@code j} closes a name: what follows is no letter of it, and the next quote that is not in a word opens another text. */
    private static boolean closes(String s, int j) {
        char q = s.charAt(j);
        int n = s.length();
        if (j + 1 < n && BEHIND_NAME.indexOf(s.charAt(j + 1)) < 0 && !(q == '"' && WIFI_TYPE.matcher(s).region(j + 1, n).lookingAt())) return false;
        for (int k = s.indexOf(q, j + 1); k >= 0; k = s.indexOf(q, k + 1)) {
            char before = s.charAt(k - 1) == '\\' ? s.charAt(k - 2) : s.charAt(k - 1);
            if (BEFORE_NAME.indexOf(before) >= 0) return true;
            if (k + 1 == n || BEHIND_NAME.indexOf(s.charAt(k + 1)) >= 0) return false;
        }
        return true;
    }

    /** {@code s} with the token in place of the name. A name of one plain word stays inside other words: a network "lumen" is not the one in org.lumen.home. */
    private static String without(String s, String name, String token) {
        if (!PLAIN_WORD.matcher(name).matches()) return s.replace(name, token);
        StringBuilder sb = new StringBuilder(s.length());
        int last = 0;
        for (int i = s.indexOf(name); i >= 0; i = s.indexOf(name, i + 1)) {
            int end = i + name.length();
            if (i < last || letter(s, i - 1) || letter(s, end) || at(s, i - 1) == '.' && letter(s, i - 2) || at(s, end) == '.' && letter(s, end + 1)) continue;
            sb.append(s, last, i).append(token);
            last = end;
        }
        return sb.append(s, last, s.length()).toString();
    }

    private static char at(String s, int i) {
        return i >= 0 && i < s.length() ? s.charAt(i) : ' ';
    }

    private static boolean letter(String s, int i) {
        return at(s, i) == '_' || Character.isLetterOrDigit(at(s, i));
    }

    // ------------------------------------------------------------------ helpers
    private String sub(Pattern p, String s, Function<Matcher, String> token) {
        Matcher m = p.matcher(s);
        StringBuilder sb = null;
        int last = 0;
        while (m.find()) {
            String t = token.apply(m);
            if (t == null) continue;
            if (sb == null) sb = new StringBuilder(s.length());
            sb.append(s, last, m.start()).append(t);
            last = m.end();
            replaced++;
        }
        return sb == null ? s : sb.append(s, last, s.length()).toString();
    }

    /** What stands behind the @ is the version of an interface or a package: android.hardware.foo@1.0, @7.1-impl.so, com.android.foo@350090000.decompressed.apex. */
    private static boolean version(String domain) {
        String d = domain.toLowerCase(Locale.ROOT);
        return HIDL_VERSION.matcher(d).find() || d.endsWith(".apex") || d.endsWith(".capex");
    }

    /** An IPv6 address of the network: whole or with ::, not the loopback and not the unspecified one. */
    private static boolean somebodys6(String found) {
        String a = found.split("%", 2)[0];
        return (a.contains("::") || count(a, ':') == 7) && !a.equals("::1") && a.chars().anyMatch(Character::isDigit);
    }

    /** Not unspecified, not the loopback, no netmask. */
    private static boolean somebodys4(String a) { return !a.equals("0.0.0.0") && !a.startsWith("127.") && !a.startsWith("255.255.255."); }

    private static boolean hasAny(String lc, String... needles) {
        for (String n : needles) if (lc.contains(n)) return true;
        return false;
    }

    private static int count(String s, char c) {
        int n = 0;
        for (int i = s.indexOf(c); i >= 0; i = s.indexOf(c, i + 1)) n++;
        return n;
    }
}
