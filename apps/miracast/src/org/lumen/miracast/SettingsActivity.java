// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;

import java.util.EnumMap;
import java.util.Map;

import org.lumen.miracast.core.MirrorPage;
import org.lumen.miracast.core.ReceiverStatus;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.ThemeFade;
import org.lumen.ui.page.Ask;
import org.lumen.ui.page.AskDialog;
import org.lumen.ui.page.PaneRow;
import org.lumen.ui.page.TwoPane;

/**
 * The page of screen mirroring (action org.lumen.miracast.SETTINGS: Lumen Home's tile, the popup of the quick menu, the
 * notification of the receiver): what the receiver does now and how to connect, the switch, the question before every
 * connection, the name phones and computers list and the picture quality. Which rows show is {@link MirrorPage}. Where
 * Lumen AirPlay is installed its casting screen has the same rows beside the AirPlay ones, and this page opens that one.
 * The extra "edit" = "name" opens the name field at once.
 */
public final class SettingsActivity extends Activity implements MiracastService.UiListener {
    static final String EXTRA_EDIT = "edit", CAST_SCREEN = "org.lumen.cast.SCREEN";

    private ThemeFade theme;
    private Palette pal;
    private TwoPane page;
    private MirrorPage shown;
    private final Map<MirrorPage.Row, PaneRow> rows = new EnumMap<>(MirrorPage.Row.class);
    /** This opening of the page already turned Wi-Fi on. */
    private boolean wifiDone;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (castScreen()) {
            finish();
            return;
        }
        pal = LumenTheme.palette(this);
        theme = ThemeFade.activity(this, p -> {
            pal = p;
            build();
        });
    }

    /** The casting screen of Lumen AirPlay; false where it is not installed. */
    private boolean castScreen() {
        try {
            startActivity(new Intent(CAST_SCREEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_EDIT, getIntent().getStringExtra(EXTRA_EDIT)));
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        } catch (RuntimeException e) {
            Log.w(MiracastService.TAG, "casting screen: " + e);
            return false;
        }
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (theme == null) return;
        theme.start();
        MiracastService.addListener(this);
        wifiDone = false;
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (theme == null || !"name".equals(getIntent().getStringExtra(EXTRA_EDIT))) return;
        getIntent().removeExtra(EXTRA_EDIT);
        editName();
    }

    @Override
    protected void onStop() {
        if (theme != null) {
            theme.stop();
            MiracastService.removeListener(this);
        }
        super.onStop();
    }

    @Override
    public void onMiracastState() {
        refresh();
    }

    // ------------------------------------------------------------------ the page
    private void build() {
        MirrorPage.Row focus = MirrorPage.Row.ENABLED;
        for (Map.Entry<MirrorPage.Row, PaneRow> e : rows.entrySet()) if (e.getValue().isFocused()) focus = e.getKey();
        rows.clear();
        shown = MirrorPage.of(StatusText.status(this));
        page = new TwoPane(this, pal);
        for (MirrorPage.Row r : shown.rows) rows.put(r, row(r));
        refresh();
        setContentView(page);
        PaneRow f = rows.get(focus);
        if (f != null) f.requestFocus();
    }

    private PaneRow row(MirrorPage.Row r) {
        PaneRow v;
        switch (r) {
            case ENABLED:
                v = page.row(getDrawable(R.drawable.ic_mirroring), getText(R.string.page_on), null).withSwitch(Prefs.enabled(this));
                v.setOnClickListener(x -> { Prefs.setEnabled(this, !Prefs.enabled(this)); refresh(); });
                break;
            case ASK:
                v = page.row(getDrawable(R.drawable.lumen_ic_verified), getText(R.string.page_ask), null).withSwitch(Prefs.ask(this));
                v.setOnClickListener(x -> { Prefs.setAsk(this, !Prefs.ask(this)); refresh(); });
                break;
            case NAME:
                v = page.row(getDrawable(R.drawable.lumen_ic_edit), getText(R.string.page_name), "");
                v.setOnClickListener(x -> editName());
                break;
            default:
                v = page.row(getDrawable(R.drawable.lumen_ic_picture_mode), getText(R.string.page_quality), "");
                v.setOnClickListener(x -> quality(1));
                v.setOnKeyListener(this::qualityKey);
        }
        return v;
    }

    /** LEFT and RIGHT on the quality row take the choice before and the next one, in the reading direction. */
    private boolean qualityKey(View v, int key, KeyEvent e) {
        if (key != KeyEvent.KEYCODE_DPAD_LEFT && key != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
        boolean on = (key == KeyEvent.KEYCODE_DPAD_RIGHT) != (v.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL);
        if (e.getAction() == KeyEvent.ACTION_UP) quality(on ? 1 : -1);
        return true;
    }

    private void quality(int step) {
        Prefs.stepQuality(this, step);
        refresh();
    }

    /** The state of the receiver as it is now, in the views that are there. */
    private void refresh() {
        ReceiverStatus st = StatusText.status(this);
        MirrorPage now = MirrorPage.of(st);
        if (!now.rows.equals(shown.rows)) {
            build();
            return;
        }
        String name = Prefs.name(this), words = StatusText.of(this, st);
        page.guide(null, getText(R.string.app_name), now.how ? words + "\n\n" + getString(R.string.page_how, name) : words);
        for (Map.Entry<MirrorPage.Row, PaneRow> e : rows.entrySet()) {
            switch (e.getKey()) {
                case ENABLED: e.getValue().setOn(Prefs.enabled(this)); break;
                case ASK: e.getValue().setOn(Prefs.ask(this)); break;
                case NAME: e.getValue().setSecond(name); break;
                default: e.getValue().setSecond(StatusText.quality(this, Prefs.quality(this)));
            }
        }
        wifi(st);
    }

    @SuppressWarnings("deprecation")   // setWifiEnabled: allowed for an app with NETWORK_SETTINGS
    private void wifi(ReceiverStatus st) {
        WifiManager wm = getSystemService(WifiManager.class);
        if (wm == null || !MirrorPage.turnWifiOn(st, wm.isWifiEnabled(), wifiDone)) return;
        wifiDone = true;
        Log.i(MiracastService.TAG, "screen mirroring needs Wi-Fi (" + st + "): turned on" + (wm.setWifiEnabled(true) ? "" : ", refused"));
    }

    private void editName() {
        Ask ask = new Ask(this, pal);
        String now = Prefs.name(this);
        ask.form(getText(R.string.page_name), null, new Ask.Field[] {new Ask.Field(null, now, null)
                .input(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS)},
                getText(android.R.string.ok), getText(android.R.string.cancel), v -> {
                    ask.hide();
                    Prefs.rename(this, v[0]);
                    refresh();
                    return null;
                });
        ask.select(now.length());
        AskDialog.show(this, ask);
    }
}
