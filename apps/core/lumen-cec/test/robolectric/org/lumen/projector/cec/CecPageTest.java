// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import org.lumen.hdmiports.HdmiPorts;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.projector.cec.CecVendorWake.Writer.PAGE;
import static org.lumen.projector.cec.CecVendorWake.Writer.SWITCHES;
import static org.lumen.testkit.FakeCec.CEC;
import static org.lumen.testkit.FakeCec.STANDBY;
import static org.lumen.testkit.FakeCec.SWITCH;
import static org.lumen.testkit.FakeCec.VOLUME;
import static org.lumen.testkit.FakeCec.WAKE;
import static org.robolectric.Shadows.shadowOf;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Executor;

import org.junit.Before;
import org.junit.Test;
import org.lumen.cec.CecDriver;
import org.lumen.cec.CecRow;
import org.lumen.projector.ui.HeaderRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.TextRow;
import org.lumen.projector.ui.ToggleRow;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.FakeCec;
import org.lumen.testkit.NamedResources;
import org.robolectric.Robolectric;
import org.robolectric.util.ReflectionHelpers;

/** The HDMI-CEC page: its rows on both kinds of projectors, what a press of each writes, and the connected devices. */
public final class CecPageTest extends CecSession {
    private static final String MASTER = "lumen_cec_master", TURN_ON = "lumen_cec_wake", FOLLOW = "lumen_cec_switch", OFF = "lumen_cec_send_standby",
            SOUNDBAR = "lumen_cec_soundbar", SOUNDBAR_ON = "lumen_cec_avr_on", REMOTE = "lumen_cec_control", LEAVE = "lumen_cec_internal_exit";

    /** The switches of the HDMI app. */
    public static final class HdmiApp extends ContentProvider {
        static final Map<String, Boolean> PREFS = new TreeMap<>();
        static boolean refuses;

        @Override public boolean onCreate() { return true; }

        @Override public Bundle call(String method, String key, Bundle extras) {
            Bundle b = new Bundle();
            if ("get_cec_prefs".equals(method)) PREFS.forEach(b::putBoolean);
            if ("set_cec_pref".equals(method)) {
                if (!refuses) PREFS.put(key, extras.getBoolean("value"));
                b.putBoolean("ok", !refuses);
            }
            return b;
        }

        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

        @Override public String getType(Uri u) { return null; }

        @Override public Uri insert(Uri u, ContentValues v) { return null; }

        @Override public int delete(Uri u, String s, String[] a) { return 0; }

        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    /** The menu around the page. */
    private final class Menu implements CecPage.Host {
        final List<String> asked = new ArrayList<>();
        boolean setup = true;

        @Override public void refreshPage(Page p) { ReflectionHelpers.callInstanceMethod(p, "shown"); }

        @Override public void closeThen(Runnable r) {
            asked.add("close");
            r.run();
        }

        @Override public void openHdmiOptions() { asked.add("hdmi options"); }

        @Override public boolean setupDone(String what) { return setup; }
    }

    /** A projector whose stock has three rows and couples the switches in its own calls. */
    private final class Stock implements CecDriver {
        final List<String> calls = new ArrayList<>();

        @Override public Set<CecRow> rows() { return EnumSet.of(CecRow.MASTER, CecRow.MASTER_NOTE, CecRow.WAKE, CecRow.WAKE_NOTE, CecRow.SWITCH); }

        @Override public Executor worker() { return CecVendorWake.worker()::post; }

        @Override public Boolean masterOn(Context c) { return CecSettings.masterOn(c); }

        @Override public boolean setMaster(Context c, boolean on) { return calls.add("master " + on); }

        @Override public Boolean wakeOn(Context c) { return vendor.flag; }

        @Override public boolean setWake(Context c, boolean on) { return calls.add("wake " + on); }

        @Override public boolean rowsNeedMaster() { return false; }
    }

    private final Menu menu = new Menu();
    private Page page;

    @Before public void hdmiApp() {
        HdmiApp.PREFS.clear();
        HdmiApp.refuses = false;
        for (String on : new String[] {CecSettings.TV_OTP, CecSettings.TV_CONTROL}) HdmiApp.PREFS.put(on, true);
        HdmiApp.PREFS.put(CecSettings.TV_INTERNAL_ON_EXIT, false);
        ProviderInfo i = new ProviderInfo();
        i.authority = HdmiPorts.AUTHORITY;
        i.name = HdmiApp.class.getName();
        i.packageName = app.getPackageName();
        i.applicationInfo = app.getApplicationInfo();
        shadowOf(app.getPackageManager()).addOrUpdateProvider(i);
        Robolectric.setupContentProvider(HdmiApp.class, i.authority);
        cec.sources.add(FakeCec.device(4, 2, HdmiDeviceInfo.DEVICE_PLAYBACK, "PS5"));
        Settings.Global.putString(app.getContentResolver(), Settings.Global.DEVICE_NAME, "Living room");
    }

    private void open(CecDriver driver) {
        page = CecPage.build(app, menu, driver);
        show();
    }

    private void show() {
        ReflectionHelpers.callInstanceMethod(page, "shown");
        AppProcess.settle();
    }

    private static String title(View v) {
        return (v instanceof Row ? ((Row) v).getTitle() : ReflectionHelpers.<CharSequence>getField(v, "text")).toString();
    }

    private List<String> titles(Class<?> of) {
        List<String> out = new ArrayList<>();
        for (View v : page.rows()) if (of.isInstance(v) && v.getVisibility() == View.VISIBLE) out.add(title(v));
        return out;
    }

    private Row row(String title) {
        for (View v : page.rows()) if (v instanceof Row && title(v).equals(title)) return (Row) v;
        throw new AssertionError("no row " + title + " in " + titles(View.class));
    }

    private Boolean shown(String title) { return ((ToggleRow) row(title)).isChecked(); }

    private void press(String title) {
        long now = SystemClock.uptimeMillis();
        row(title).onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        row(title).onKeyUp(KeyEvent.KEYCODE_DPAD_CENTER, new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        AppProcess.settle();
    }

    // ------------------------------------------------------------------ the rows

    @Test public void theRowsOfTheProjectorsWithTheSwitchesOfAndroid() {
        start(SWITCHES);
        open(new CecSwitches());
        assertThat(titles(ToggleRow.class)).containsExactly(MASTER, TURN_ON, FOLLOW, OFF, SOUNDBAR, SOUNDBAR_ON, REMOTE, LEAVE).inOrder();
        assertThat(titles(HeaderRow.class)).containsExactly("lumen_cec_devices");
        assertThat(titles(NavRow.class)).containsExactly("PS5", "LG SOUND BAR", "lumen_m_hdmi_options").inOrder();
        for (String on : new String[] {MASTER, TURN_ON, FOLLOW, OFF, SOUNDBAR, SOUNDBAR_ON, REMOTE}) assertWithMessage(on).that(shown(on)).isTrue();
        assertThat(shown(LEAVE)).isFalse();
    }

    @Test public void theRowsOfAStockWithThree() {
        start(PAGE);
        cec.settings.put(CEC, 0);
        open(new Stock());
        assertThat(titles(View.class)).containsExactly(MASTER, "lumen_cec_master_note", TURN_ON, "lumen_cec_wake_note", FOLLOW).inOrder();
        assertThat(shown(MASTER)).isFalse();
        assertWithMessage("its rows work without HDMI-CEC").that(row(TURN_ON).isRowEnabled()).isTrue();
    }

    @Test public void withoutHdmiCecTheRestIsGreyAndNoDeviceIsListed() {
        start(SWITCHES);
        cec.settings.put(CEC, 0);
        open(new CecSwitches());
        assertThat(row(MASTER).isRowEnabled()).isTrue();
        for (String r : new String[] {TURN_ON, FOLLOW, OFF, SOUNDBAR, SOUNDBAR_ON, REMOTE, LEAVE}) assertWithMessage(r).that(row(r).isRowEnabled()).isFalse();
        assertThat(titles(NavRow.class)).containsExactly("lumen_m_hdmi_options");
        assertThat(titles(TextRow.class)).contains("lumen_cec_no_devices");
    }

    @Test public void theSoundbarOnRowNeedsTheSoundbar() {
        start(SWITCHES);
        cec.settings.put(SWITCH, 0);
        open(new CecSwitches());
        assertThat(row(SOUNDBAR_ON).isRowEnabled()).isFalse();
        assertThat(row(SOUNDBAR).isRowEnabled()).isTrue();
    }

    @Test public void withoutTheServiceThePageSaysSo() {
        start(SWITCHES);
        cec.up = false;
        open(new CecSwitches());
        assertThat(titles(TextRow.class)).contains("lumen_cec_unavailable");
        assertThat(shown(MASTER)).isNull();
        assertThat(row(MASTER).isRowEnabled()).isFalse();
        cec.up = true;
        show();
        assertThat(titles(TextRow.class)).doesNotContain("lumen_cec_unavailable");
        assertThat(shown(MASTER)).isTrue();
    }

    // ------------------------------------------------------------------ the presses

    @Test public void everyRowWritesItsOwnValue() {
        start(SWITCHES);
        open(new CecSwitches());
        cec.taken();
        vendor.writes.clear();
        press(TURN_ON);
        assertThat(cec.taken()).containsExactly(WAKE + "=0");
        assertThat(vendor.writes).containsExactly(false);
        press(OFF);
        assertThat(cec.taken()).containsExactly(STANDBY + "=0");
        press(SOUNDBAR);
        assertThat(cec.taken()).containsExactly(SWITCH + "=0", VOLUME + "=0").inOrder();
        press(SOUNDBAR);
        cec.taken();
        press(SOUNDBAR_ON);
        assertThat(CecSettings.avrOn(app)).isFalse();
        press(FOLLOW);
        press(REMOTE);
        press(LEAVE);
        assertThat(cec.taken()).isEmpty();
        assertThat(HdmiApp.PREFS).containsExactly(CecSettings.TV_OTP, false, CecSettings.TV_CONTROL, false, CecSettings.TV_INTERNAL_ON_EXIT, true);
        for (String off : new String[] {TURN_ON, OFF, SOUNDBAR_ON, FOLLOW, REMOTE}) assertWithMessage(off).that(shown(off)).isFalse();
        assertThat(shown(LEAVE)).isTrue();
        press(MASTER);
        assertThat(cec.taken()).containsExactly(CEC + "=0");
        assertWithMessage("the greyed rows keep their values").that(shown(SOUNDBAR)).isTrue();
    }

    @Test public void aProjectorWithCallsOfItsOwnGetsThem() {
        Stock stock = new Stock();
        start(PAGE);
        open(stock);
        press(MASTER);
        press(TURN_ON);
        assertThat(stock.calls).containsExactly("master false", "wake true").inOrder();
        assertThat(cec.taken()).isEmpty();
    }

    @Test public void onlyAChangeThatWentThroughIsAChoiceOfTheUser() {
        start(SWITCHES);
        open(new CecSwitches());
        cec.writable = false;
        HdmiApp.refuses = true;
        press(OFF);
        press(FOLLOW);
        assertThat(shown(OFF)).isTrue();
        assertThat(shown(FOLLOW)).isTrue();
        assertThat(CecSettings.userChose(app, CecRow.SEND_STANDBY)).isFalse();
        assertThat(CecSettings.userChose(app, CecRow.SWITCH)).isFalse();
        cec.writable = true;
        press(OFF);
        assertThat(CecSettings.userChose(app, CecRow.SEND_STANDBY)).isTrue();
        assertThat(CecSettings.userChose(app, CecRow.MASTER)).isFalse();
        press(MASTER);
        assertThat(CecSettings.userChose(app, CecRow.MASTER)).isTrue();
    }

    // ------------------------------------------------------------------ the devices

    @Test public void theDevicesHaveTheirPortAndTheProjectorItsName() {
        NamedResources.texts(Map.of("lumen_cec_dev_value", "HDMI %1$d %2$s", "lumen_cec_state_on", "on", "lumen_cec_name_on_hdmi", "Name %1$s"));
        start(SWITCHES);
        open(new CecSwitches());
        assertThat(((NavRow) row("PS5")).getValue().toString()).isEqualTo("HDMI 2 on");
        assertThat(((NavRow) row("LG SOUND BAR")).getValue().toString()).isEqualTo("HDMI 1 on");
        assertThat(titles(TextRow.class)).contains("Name Living room");
    }

    @Test public void theListFollowsWhatIsConnected() {
        start(SWITCHES);
        open(new CecSwitches());
        cec.sources.clear();
        cec.soundbar = false;
        show();
        assertThat(titles(NavRow.class)).containsExactly("lumen_m_hdmi_options");
        cec.soundbar = true;
        show();
        assertThat(titles(NavRow.class)).containsExactly("LG SOUND BAR", "lumen_m_hdmi_options").inOrder();
    }

    @Test public void aSourceOpensItsInput() {
        start(SWITCHES);
        open(new CecSwitches());
        press("LG SOUND BAR");
        assertThat(menu.asked).isEmpty();
        press("PS5");
        assertThat(menu.asked).containsExactly("close");
        Intent i = shadowOf(app).getNextStartedActivity();
        assertThat(i.getComponent().getClassName()).isEqualTo("org.lumen.tvinput.PassthroughActivity");
        assertThat(i.getData().getLastPathSegment()).isEqualTo("org.lumen.tvinput/.HdmiInputService/HW2");
        press("lumen_m_hdmi_options");
        assertThat(menu.asked).containsExactly("close", "hdmi options").inOrder();
    }

    @Test public void duringTheFirstSetupNothingOpens() {
        start(SWITCHES);
        open(new CecSwitches());
        menu.setup = false;
        press("PS5");
        press("lumen_m_hdmi_options");
        assertThat(menu.asked).isEmpty();
    }
}
