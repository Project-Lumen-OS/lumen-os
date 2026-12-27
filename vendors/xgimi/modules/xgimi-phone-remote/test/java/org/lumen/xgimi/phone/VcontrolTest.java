// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.phone;

import static org.lumen.xgimi.phone.Say.eq;
import static org.lumen.xgimi.phone.Say.yes;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The phone remote. The packets are real ones: what the XGIMI app (com.xgimi.zhushou, ConnectManagerV2) and the open Home
 * Assistant client send; the answers are what stock vcontrol 2.5.x writes for them, field for field (CallBackCenter + Gson).
 */
final class VcontrolTest {
    private static final String PHONE = "192.0.2.20";
    private static final String TCP_PHONE = "/192.0.2.20:50000";
    private static final String UDP_AGREEMENT_1 =
            "\"agreement\":{\"agreementType\":0,\"isTcp\":true,\"msgId\":\"1\",\"phoneIp\":\"192.0.2.20\",\"port\":13145}}";

    private final FakeSink sink = new FakeSink();
    private final FakeFacts facts = new FakeFacts();
    private final Vcontrol x50 = new Vcontrol(VcontrolModels.of("G0111"), facts, sink);

    private String udp(String msg) {
        return x50.handle(Request.parse(msg), Peer.udp(PHONE), Endpoints.STOCK.tcp());
    }

    private String tcp(String msg) {
        return x50.handle(Request.parse(msg), Peer.tcp(TCP_PHONE), Endpoints.STOCK.tcp());
    }

    private static String status(int action, String msgid, int state) {
        return "{\"action\":" + action + ",\"endScreenCapTime\":0,\"msgid\":\"" + msgid + "\",\"startScreenCapTime\":0,"
                + "\"status\":{\"state\":" + state + "},\"type\":0,\"agreement\":{\"agreementType\":0,\"isTcp\":true,"
                + "\"msgId\":\"" + msgid + "\",\"phoneIp\":\"192.0.2.20\",\"port\":13145}}";
    }

    @Test void aMessageThatIsNestedTooDeepIsDropped() {
        eq("a deep message is dropped", null, Request.parse("{\"action\":9998,\"x\":" + "[".repeat(5000) + "}"));
    }

    /** The XGIMI app's discovery broadcast to UDP 16752. */
    @Test void discovery() {
        eq("discovery answer", "{\"action\":9999,\"deviceInfo\":{\"currentVolume\":0,\"device\":\"horse_popular\","
                + "\"deviceip\":\"192.0.2.50\",\"devicename\":\"XGIMI X50 Ultra\",\"devicetype\":\"unkonwn\","
                + "\"maxVolume\":0,\"pid\":\"0123456789ABCDEF\",\"productName\":\"Product_dianapro\",\"versioncode\":0},"
                + "\"endScreenCapTime\":0,\"msgid\":\"1\",\"startScreenCapTime\":0,\"type\":0," + UDP_AGREEMENT_1,
                udp("{\"action\":9998,\"msgid\":\"1\",\"appid\":\"1\"}"));
        eq("discovery runs nothing", "", sink.all());
        facts.name = "A&B <x>='y'";
        yes("names escaped as Gson does", udp("{\"action\":9998,\"msgid\":\"1\"}")
                .contains("\"devicename\":\"A\\u0026B \\u003cx\\u003e\\u003d\\u0027y\\u0027\""));
        facts.name = "XGIMI X50 Ultra";
    }

    /** Connect over TCP with an auth code of a phone stock would ask a code from: answered at once. */
    @Test void connect() {
        eq("connect answer", "{\"action\":10001,\"deviceInfo\":{\"currentVolume\":7,\"device\":\"horse_popular\","
                + "\"devicetype\":\"unkonwn\",\"ipaddress\":\"/192.0.2.20:50000\",\"mac\":\"\",\"maxVolume\":15,"
                + "\"pid\":\"0123456789ABCDEF\",\"productName\":\"Product_dianapro\",\"versioncode\":20500408},"
                + "\"endScreenCapTime\":0,\"msgid\":\"7\",\"startScreenCapTime\":0,\"type\":0,\"agreement\":{"
                + "\"agreementType\":1,\"isTcp\":true,\"msgId\":\"7\",\"phoneIp\":\"/192.0.2.20:50000\",\"port\":13145}}",
                tcp("{\"action\":10000,\"msgid\":\"7\",\"authCode\":{\"authState\":2,\"phoneUid\":\"u1\"}}"));
        Vcontrol z9x = new Vcontrol(VcontrolModels.of("G0082"), facts, sink);
        yes("Z9X connect: its own version code",
                z9x.handle(Request.parse("{\"action\":10000}"), Peer.udp(PHONE), Endpoints.STOCK.tcp()).contains("\"versioncode\":20500320"));
    }

    @Test void heartbeat() {
        eq("heartbeat, blank msgid is 0, no TCP", "{\"action\":10003,\"endScreenCapTime\":0,\"msgid\":\"0\","
                + "\"startScreenCapTime\":0,\"type\":0,\"agreement\":{\"agreementType\":0,\"isTcp\":false,\"msgId\":\"0\","
                + "\"phoneIp\":\"192.0.2.20\"}}",
                x50.handle(Request.parse("{\"action\":10002,\"msgid\":\" \"}"), Peer.udp(PHONE), null));
    }

    @Test void aCommandOfTheRemote() {
        String[] want = {"LEFT", "UP", "RIGHT", "DOWN", "OK", "BACK", "MENU", "HOME", "VOLUME_UP", "VOLUME_DOWN"};
        for (int t = 1; t <= 10; t++) {
            eq("keyMode " + t + " no answer", null, udp("{\"action\":20000,\"controlCmd\":{\"mode\":0,\"type\":" + t + "}}"));
            eq("keyMode " + t, "REMOTE_KEY " + want[t - 1] + " CLICK", sink.ran.get(sink.ran.size() - 1));
        }
        sink.ran.clear();
        eq("keyMode 11 ignored", null, udp("{\"action\":20000,\"controlCmd\":{\"mode\":0,\"type\":11}}"));
        eq("keyMode 0 ignored", null, udp("{\"action\":20000,\"controlCmd\":{\"mode\":0,\"type\":0}}"));
        eq("keyMode unknown types run nothing", "", sink.all());
        eq("power off: 20001 with the msgid as sent (none)", "{\"action\":20001,\"endScreenCapTime\":0,"
                + "\"startScreenCapTime\":0,\"type\":0,\"agreement\":{\"agreementType\":0,\"isTcp\":true,\"msgId\":\"0\","
                + "\"phoneIp\":\"192.0.2.20\",\"port\":13145}}",
                udp("{\"action\":20000,\"controlCmd\":{\"mode\":6,\"type\":0}}"));
        eq("power off is the power key", "REMOTE_KEY POWER CLICK", sink.all());
        sink.ran.clear();
        eq("reboot not served", null, udp("{\"action\":20000,\"controlCmd\":{\"mode\":6,\"type\":1}}"));
        eq("no controlCmd: stock gets no answer", null, udp("{\"action\":20000,\"msgid\":\"3\"}"));
        // Home Assistant's advanced command (Python str(dict), mode 5 = voice text): parsed, not served
        yes("HA heartbeat in single quotes", udp("{'action': 10002, 'msgid': '2'}").contains("\"msgid\":\"2\""));
        eq("HA voice command", null, udp("{'action': 20000, 'controlCmd': {'data': 'volumeup', 'delayTime': 0, "
                + "'mode': 5, 'time': 0, 'type': 0}, 'msgid': '2'}"));
        eq("mobile AF and zoom not served", null, udp("{\"action\":20000,\"controlCmd\":{\"mode\":31,\"data\":\"1\"}}"));
        eq("zoom not served", null, udp("{\"action\":20000,\"controlCmd\":{\"mode\":2,\"type\":1}}"));
        eq("nothing ran", "", sink.all());
    }

    private String key(String type, String action, String code) {
        return udp("{\"action\":50036,\"msgid\":\"5\",\"commonCmd\":{\"type\":" + type + ",\"action\":" + action
                + ",\"code\":" + code + "}}");
    }

    @Test void aKey() {
        String[] want = {"LEFT", "RIGHT", "UP", "DOWN", "OK", "BACK", "MENU", "HOME", "VOLUME_UP", "VOLUME_DOWN",
            "POWER", "GEAR", "POWER", "FOCUS_LEFT", "FOCUS_RIGHT"};
        for (int c = 1; c <= 15; c++) {
            sink.ran.clear();
            eq("key code " + c, status(50036, "5", 1), key("\"inst\"", "\"3\"", "\"" + c + "\""));
            eq("key code " + c + " runs", "REMOTE_KEY " + want[c - 1] + " CLICK", sink.all());
        }
        sink.ran.clear();
        key("\"inst\"", "\"1\"", "\"14\"");
        key("\"inst\"", "\"2\"", "\"14\"");
        eq("held focus key: down then up", "REMOTE_KEY FOCUS_LEFT DOWN;REMOTE_KEY FOCUS_LEFT UP", sink.all());
        sink.ran.clear();
        eq("an Android key code passes", status(50036, "5", 1), key("\"inst\"", "\"3\"", "\"66\""));
        eq("an Android key code runs", "ANDROID_KEY 66 CLICK", sink.all());
        eq("key code 0 passes as stock", status(50036, "5", 1), key("\"inst\"", "\"3\"", "\"0\""));
        sink.ran.clear();
        eq("other sender", status(50036, "5", 0), key("\"adb\"", "\"3\"", "\"5\""));
        eq("no sender", status(50036, "5", 0), key("\"\"", "\"3\"", "\"5\""));
        eq("negative code", status(50036, "5", 0), key("\"inst\"", "\"3\"", "\"-1\""));
        eq("action 4", status(50036, "5", 0), key("\"inst\"", "\"4\"", "\"5\""));
        eq("action 0", status(50036, "5", 0), key("\"inst\"", "\"0\"", "\"5\""));
        eq("code a JSON number (stock reads a Double, not a String)", status(50036, "5", 0), key("\"inst\"", "\"3\"", "5"));
        eq("code with a space", status(50036, "5", 0), key("\"inst\"", "\"3\"", "\" 5\""));
        eq("refused keys ran nothing", "", sink.all());
        eq("sign accepted as Kotlin toIntOrNull", status(50036, "5", 1), key("\"inst\"", "\"+3\"", "\"+5\""));
        eq("no commonCmd: stock gets no answer", null, udp("{\"action\":50036,\"msgid\":\"5\"}"));
        sink.ok = false;
        eq("a key that did not happen", status(50036, "5", 0), key("\"inst\"", "\"3\"", "\"5\""));
        sink.ok = true;
    }

    /**
     * The exact bytes of the XGIMI app com.xgimi.zhushou 4.10.31 (versionCode 40423, signer CN=xgimi, certificate
     * sha256 73860369...ddbb): Gson writes its beans' fields in dex order (VcontrolCmd, AuthCode, TcpKeyCommand of
     * ConnectManagerV2, ToolManager.handleAuth and GMKeyTcpCommandFactory).
     */
    @Test void theAppOfXgimi() {
        sink.ran.clear();
        yes("app search", udp("{\"action\":9998,\"appid\":\"1\",\"msgid\":\"1\"}").startsWith("{\"action\":9999,\"deviceInfo\":{"));
        for (int state : new int[] {-1, 0, 1, 2}) {
            String r = tcp("{\"action\":10000,\"appid\":\"1\",\"authCode\":{\"authState\":" + state + ",\"ip\":\"192.0.2.50\","
                    + "\"phoneName\":\"Pixel 7\",\"phoneUid\":\"6f1c\",\"timeOut\":0},\"msgid\":\"1\"}");
            yes("app connect, auth state " + state + ": 10001 (the app logs it as paired)", r != null && r.startsWith("{\"action\":10001,"));
        }
        eq("app heartbeat after connect", true, tcp("{\"action\":10002,\"msgid\":\"2\"}").startsWith("{\"action\":10003,"));
        String back = tcp("{\"action\":50036,\"commonCmd\":{\"action\":\"3\",\"code\":\"6\",\"type\":\"inst\"}}");
        yes("app BACK answered", back.startsWith("{\"action\":50036,") && back.contains("\"msgid\":\"0\"") && back.contains("\"status\":{\"state\":1}"));
        tcp("{\"action\":50036,\"commonCmd\":{\"action\":\"3\",\"code\":\"131\",\"type\":\"inst\"}}");
        tcp("{\"action\":50036,\"commonCmd\":{\"action\":\"1\",\"code\":\"14\",\"type\":\"inst\"}}");
        tcp("{\"action\":50036,\"commonCmd\":{\"action\":\"2\",\"code\":\"14\",\"type\":\"inst\"}}");
        tcp("{\"action\":50036,\"commonCmd\":{\"action\":\"3\",\"code\":\"11\",\"type\":\"inst\"}}");
        eq("app keys", "REMOTE_KEY BACK CLICK;ANDROID_KEY 131 CLICK;REMOTE_KEY FOCUS_LEFT DOWN;REMOTE_KEY FOCUS_LEFT UP;"
                + "REMOTE_KEY POWER CLICK", sink.all());
    }

    @Test void volume() {
        sink.ran.clear();
        eq("volume", status(50009, "6", 1), udp("{\"action\":50009,\"msgid\":\"6\",\"commonCmd\":{\"volume\":\"12\"}}"));
        eq("volume runs", "AUDIO_VOLUME 12 CLICK", sink.all());
        sink.ran.clear();
        eq("volume as a number", status(50009, "6", 0), udp("{\"action\":50009,\"msgid\":\"6\",\"commonCmd\":{\"volume\":12}}"));
        eq("no volume", status(50009, "6", 0), udp("{\"action\":50009,\"msgid\":\"6\"}"));
        eq("volume not a number: no answer", null, udp("{\"action\":50009,\"msgid\":\"6\",\"commonCmd\":{\"volume\":\"x\"}}"));
        eq("refused volumes ran nothing", "", sink.all());
    }

    @Test void smallActions() {
        sink.ran.clear();
        eq("autofocus", status(46000, "8", 1), udp("{\"action\":46000,\"msgid\":\"8\"}"));
        eq("autofocus runs the focus key", "REMOTE_KEY AUTOFOCUS CLICK", sink.all());
        Vcontrol noAf = new Vcontrol(new VcontrolModels("x", 1, "v1", false), facts, sink);
        sink.ran.clear();
        eq("no autofocus on the model", status(46000, "8", 0),
                noAf.handle(Request.parse("{\"action\":46000,\"msgid\":\"8\"}"), Peer.udp(PHONE), Endpoints.STOCK.tcp()));
        eq("no autofocus runs nothing", "", sink.all());
        eq("sound off", status(50012, "8", 1), udp("{\"action\":50012,\"msgid\":\"8\"}"));
        eq("sound off is mute", "REMOTE_KEY MUTE CLICK", sink.all());
        sink.ran.clear();
        eq("dormancy", status(50021, "8", 1), udp("{\"action\":50021,\"msgid\":\"8\"}"));
        eq("dormancy is the power key (Lumen: short press = sleep)", "REMOTE_KEY POWER CLICK", sink.all());
        sink.ran.clear();
        eq("auth code shown", status(50000, "8", 1), udp("{\"action\":50000,\"msgid\":\"8\"}"));
        eq("auth code typed: no answer", null, udp("{\"action\":50001,\"msgid\":\"8\",\"authCode\":{\"verificationCode\":\"1234\"}}"));
        eq("auth accepted", status(50002, "8", 1), udp("{\"action\":50002,\"msgid\":\"8\",\"status\":{\"state\":1}}"));
        eq("auth refused", status(50002, "8", 0), udp("{\"action\":50002,\"msgid\":\"8\",\"status\":{\"state\":2}}"));
        eq("auth no status", status(50002, "8", 0), udp("{\"action\":50002,\"msgid\":\"8\"}"));
        eq("phone connected: no answer", null, udp("{\"action\":50010}"));
        eq("phone gone: no answer", null, udp("{\"action\":50011}"));
        eq("small actions ran nothing more", "", sink.all());
    }

    @Test void unknownAndBroken() {
        sink.ran.clear();
        eq("a stock action Lumen does not do", status(50003, "9", 0), udp("{\"action\":50003,\"msgid\":\"9\"}"));
        eq("picture wall", status(70004, "9", 0), udp("{\"action\":70004,\"msgid\":\"9\"}"));
        eq("unknown action", "{\"action\":12346,\"endScreenCapTime\":0,\"extraInfo\":{\"message\":\"Unknown exception\"},"
                + "\"msgid\":\"9\",\"startScreenCapTime\":0,\"type\":0,\"agreement\":{\"agreementType\":0,\"isTcp\":true,"
                + "\"msgId\":\"9\",\"phoneIp\":\"192.0.2.20\",\"port\":13145}}", udp("{\"action\":12345,\"msgid\":\"9\"}"));
        eq("no action is action 0", true, udp("{}").startsWith("{\"action\":1,"));
        eq("not JSON", null, udp("KEYPRESSES:49"));
        eq("an array", null, udp("[1,2]"));
        eq("text after the object", null, udp("{\"action\":9998} x"));
        eq("action not a number", null, udp("{\"action\":\"x\"}"));
        eq("action 9998.5", null, udp("{\"action\":9998.5}"));
        eq("controlCmd not an object", null, udp("{\"action\":20000,\"controlCmd\":\"x\"}"));
        yes("action as a numeric string", udp("{\"action\":\"9998\",\"msgid\":\"1\"}").startsWith("{\"action\":9999,"));
        yes("action 9998.0", udp("{\"action\":9998.0}").startsWith("{\"action\":9999,"));
        yes("msgid as a number", udp("{\"action\":10002,\"msgid\":42}").contains("\"msgid\":\"42\""));
        yes("msgid as a boolean", udp("{\"action\":10002,\"msgid\":true}").contains("\"msgid\":\"true\""));
        eq("msgid an object", null, udp("{\"action\":10002,\"msgid\":{}}"));
        yes("action with spaces (Gson parses the double)", udp("{\"action\":\" 9998 \"}").startsWith("{\"action\":9999,"));
        eq("broken messages ran nothing", "", sink.all());
        eq("null request", null, x50.handle(null, Peer.udp(PHONE), Endpoints.STOCK.tcp()));
    }

    @Test void models() {
        Map<String, String> want = new HashMap<>();
        want.put("G0082", "horse_popular 20500320 v2.5.3.20");
        want.put("G0130", "goat_elegant 20500406 v2.5.4.6");
        want.put("G0148", "goat_elegant 20500502 v2.5.5.2");
        want.put("G0118", "goat_elegant 20500502 v2.5.5.2");   // a user report: the G0148 6.17.12 vcontrol
        want.put("G0058", "dragon_healthy 20500319 v2.5.3.19");
        want.put("G0111", "horse_popular 20500408 v2.5.4.8");
        want.put("G0100", "horse_popular 20500408 v2.5.4.8");
        want.put("G0155", "horse_popular 20500502 v2.5.5.2");
        want.put("H0062", "horse_popular 20500408 v2.5.4.8");
        want.put("H0061", "horse_popular 20500408 v2.5.4.8");
        want.put("H0063", "horse_popular 20500408 v2.5.4.8");
        for (Map.Entry<String, String> e : want.entrySet()) {
            VcontrolModels m = VcontrolModels.of(e.getKey());
            eq("model " + e.getKey(), e.getValue(), m == null ? null : m.device + " " + m.versionCode + " " + m.versionName);
            yes("model " + e.getKey() + " autofocus", m != null && m.autofocus);
        }
        yes("model code trimmed", VcontrolModels.of(" G0130\n") != null);
        eq("unknown model", null, VcontrolModels.of("G9999"));
        eq("no model", null, VcontrolModels.of(null));
    }
}
