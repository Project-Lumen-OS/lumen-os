// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleweb.android;

import static com.google.common.truth.Truth.assertThat;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.ModuleLink;
import org.lumen.moduleweb.WebAccess;
import org.lumen.netapi.Http;
import org.lumen.qr.QrView;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.FakeCore;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.R;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

/** The web page of a Store module: served while its row is on, with the code under the row, and the screen of the module that shows both. */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {NamedResources.class, NoVirtualDevices.class})
public final class WebPageTest {
    private static int port;
    private ServiceController<Page> running;

    /** The service of a module that answers /api/name. */
    public static final class Page extends WebService {
        @Override protected int port() { return port; }

        @Override protected String row() { return "web"; }

        @Override protected WebAccess.Api api(ModuleLink link) { return (r, path, client) -> path.equals("name") ? new Http.Response(200, "{\"name\":\"tool\"}") : null; }
    }

    /** The screen of that module. */
    public static final class Screen extends WebScreen {
        @Override protected String title() { return "Tool"; }

        @Override protected List<String> status(CorePort core) { return List.of("Ready"); }

        @Override protected String credits() { return "By a maker"; }
    }

    @Before public void aProjectorWithCore() throws Exception {
        NamedResources.use(R.class);
        NamedResources.texts(AppTexts.of(new File(System.getProperty("web.res")), "lumen_web_strings.xml", ""));
        FakeCore.install();
        try (ServerSocket free = new ServerSocket(0)) { port = free.getLocalPort(); }
    }

    @After public void theRowGoesOff() { if (running != null) stop("off"); }

    private void start() {
        running = Robolectric.buildService(Page.class).create();
        AppProcess.settle();                                                    // a service begins on a thread beside the main one
    }

    private void stop(String row) {
        Bundle value = new Bundle();
        value.putString("value", row);
        FakeCore.answers("rows.value", value);
        running.destroy();
        AppProcess.settle();
        running = null;
    }

    /** The answer of the page: its status and its text. */
    private static String ask(String method, String path, String token, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
        c.setRequestMethod(method);
        if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) {
            c.setDoOutput(true);
            c.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
        }
        int status = c.getResponseCode();
        return status + " " + (status < 400 ? new String(c.getInputStream().readAllBytes(), StandardCharsets.UTF_8) : "");
    }

    private static String pair() throws IOException {
        String answer = ask("POST", "/api/pair", null, "{\"pin\":\"" + WebService.page()[1] + "\",\"client\":\"phone\"}");
        assertThat(answer).startsWith("200 ");
        return answer.replaceAll("(?s).*\"token\"\\s*:\\s*\"([^\"]+)\".*", "$1");
    }

    @Test public void theCodeStandsUnderTheRowWhileThePageIsServed() throws Exception {
        assertThat(WebService.page()).isNull();
        start();
        String code = WebService.page()[1];
        assertThat(WebService.page()[0]).endsWith(":" + port + "/");
        assertThat(FakeCore.asked().stream().filter(a -> a.startsWith("settings.put ")).reduce((a, b) -> b).get()).contains("Code " + code + ", ");
        String token = pair();
        assertThat(ask("GET", "/api/name", token, null)).isEqualTo("200 {\"name\":\"tool\"}");
        assertThat(WebService.page()[1]).isNotEqualTo(code);
        stop("off");
        assertThat(FakeCore.asked().stream().filter(a -> a.startsWith("settings.")).reduce((a, b) -> b).get()).startsWith("settings.remove ");
        assertThat(WebService.page()).isNull();
        try {
            ask("GET", "/api/name", token, null);
        } catch (IOException nobodyListens) {
            return;
        }
        throw new AssertionError("the page is served with its row off");
    }

    @Test public void aSleepKeepsThePairedPhonesAndTheRowForgetsThem() throws Exception {
        start();
        String token = pair();
        stop("on");
        start();
        assertThat(ask("GET", "/api/name", token, null)).startsWith("200 ");
        stop("off");
        start();
        assertThat(ask("GET", "/api/name", token, null)).startsWith("401 ");
    }

    /** The port is still held by somebody when the module starts: the page comes as soon as it is free, without the row off and on again. */
    @Test public void aPortThatIsTakenIsAskedForAgain() throws Exception {
        try (ServerSocket other = new ServerSocket(port)) {
            start();
            assertThat(WebService.page()).isNull();
        }
        for (int i = 0; i < 6_000 && WebService.page() == null; i++) {
            AppProcess.settle();
            Thread.sleep(10);
        }
        assertThat(ask("GET", "/api/name", pair(), null)).startsWith("200 ");
    }

    @Test public void theScreenShowsTheAddressTheCodeAndTheQrCode() throws Exception {
        Screen off = Robolectric.setupActivity(Screen.class);
        assertThat(texts(off, "Ready")).containsExactly("Tool", "Ready", "By a maker").inOrder();
        start();
        Screen on = Robolectric.setupActivity(Screen.class);
        assertThat(texts(on, "Ready")).containsExactly("Tool", "Ready", "Open on a phone or a computer", WebService.page()[0], "Code " + WebService.page()[1], "a QR code", "By a maker").inOrder();
    }

    /** What the screen shows once {@code last} is there, which it asks Core for beside the main thread. */
    private static List<String> texts(Screen s, String last) throws InterruptedException {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 6_000 && !out.contains(last); i++) {
            AppProcess.settle();
            out.clear();
            read(s.findViewById(android.R.id.content), out);
            Thread.sleep(10);
        }
        return out;
    }

    private static void read(View v, List<String> out) {
        if (v instanceof TextView) out.add(((TextView) v).getText().toString());
        else if (v instanceof QrView) out.add("a QR code");
        else if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) read(((ViewGroup) v).getChildAt(i), out);
    }
}
