// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.lumen.icons.Icons;
import org.lumen.menu.FeatureId;
import org.lumen.menu.GamePictureOption;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.projector.cec.EarcLink;
import org.lumen.remote.RemotePairing;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.lumen.ui.Inter;
import org.lumen.ui.TvFocus;
import org.lumen.projector.power.SleepAlarm;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The gear-key menu: a side panel over the picture with the stock rows (Menu.rows) in sections, driven by DPAD. Every
 * HAL call runs on one worker thread, one at a time (Sequences); the values shown are always read back from the
 * vendor, on every open (onResume) and after every change. A normal activity (no overlay window), so the
 * eye-protection cover of LumenEyeGuard always comes on top of it. The gear key while the menu is in front closes it
 * (KeyReceiver sends EXTRA_CLOSE, onNewIntent).
 */
public final class MenuActivity extends Activity {
    static final String EXTRA_CLOSE = "org.lumen.x50.projector.extra.CLOSE";
    static final String EXTRA_ROW = "org.lumen.x50.projector.extra.ROW";

    /** Focused row: accent fill, white text, slight scale (readable on a projector); the rest is plain. */
    static final int ACCENT = Theme.Color.LUMEN_BLUE;
    static final int PANEL = Theme.Color.SHEET_1X;
    static final int VALUE = Theme.Color.VALUE_1X;
    static final int HEADER = Theme.Color.ACCENT_1X;
    /** Width of the side panel; the manual focus overlay opened from the menu keeps its pill left of it. */
    static final int PANEL_DP = 400;
    /**
     * Widest a row value may get: the title keeps the rest of the row and a longer value ends in an ellipsis (t14 live:
     * a long value squeezed the title of the HDMI rows into a one-letter column and the remote row into a tall block).
     */
    static final int VALUE_MAX_DP = 160;
    /** How long the auto keystone row shows its result (the vendor's AK with its auto focus takes a few seconds). */
    static final long AK_NOTICE_MS = 10_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-menu-hal"));
    private final AtomicBoolean stepping = new AtomicBoolean();
    private final Map<MenuRow, TextView> values = new EnumMap<>(MenuRow.class);
    private final Map<MenuRow, View> views = new EnumMap<>(MenuRow.class);
    private final Gmpf gmpf = new Gmpf();
    private final Hal hal = gmpf;
    private final ModelMenu stockMenu = ModelMenu.of(App.bootModel());
    private final HdmiHal hdmi = gmpf;
    private volatile boolean earcLinked;
    private final Sequences.Props props = SystemProperties::set;
    private TextView status;
    private ScrollView sv;
    private LinearLayout list;
    /** The picture mode list is in the panel instead of the rows (main thread); BACK returns to the rows. */
    private boolean pickerShown;
    /** The row whose list page is shown (picture mode or placement); BACK and a pick return the focus to it. */
    private MenuRow pickerRow = MenuRow.PICTURE_MODE;
    private final Runnable akClear = () -> show(MenuRow.AUTO_KEYSTONE, "");
    private volatile Boolean eyeOn;
    private volatile int put = -1;
    /** The last auto flip read (MotionDetectionManager 9); null = not read. The placement row shows it. */
    private volatile Boolean autoTurn;
    private volatile boolean resumed;
    /** The level angles, re-read every ANGLE_REFRESH_MS while the menu is in front (stock AngleMonitorDialog). */
    private final Runnable angleTick = this::readAngles;
    /**
     * Stock AngleMonitorDialog's calls around the angles (Sequences.AngleWatch: move AK paused, setMotionACalEnable
     * heartbeat) while the two angle rows are on screen; touched on the worker only.
     */
    private final Sequences.AngleWatch angleWatch = new Sequences.AngleWatch(hal);
    /** Main thread: whether the angle rows were on screen at the last check. */
    private boolean anglesShown;
    private final Runnable angleBeatTick = this::angleBeat;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!App.isX50()) {
            finish();
            return;
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        FrameLayout root = new FrameLayout(this);
        list = page();
        TextView title = Ui.label(this, getString(R.string.menu_title), Theme.Text.HEADLINE, Theme.Color.WHITE);
        title.setPadding(dp(Theme.Space.INSET / 2), 0, 0, dp(Theme.Space.TITLE_GAP_X50_TITLE / 2));
        list.addView(title);
        status = Ui.label(this, "", Theme.Text.BODY, Theme.Color.HAL_WARN_1X);
        status.setPadding(dp(Theme.Space.INSET / 2), 0, dp(Theme.Space.INSET / 2), dp(Theme.Space.TEXT_GAP / 2));
        status.setVisibility(View.GONE);
        list.addView(status);
        MenuSection last = null;
        for (MenuRow r : Menu.rows(App.bootModel())) {
            if (r.section != last) {
                last = r.section;
                TextView h = Ui.label(this, str(r.section.key()), Theme.Text.SECTION, HEADER);
                h.setAllCaps(true);
                h.setPadding(dp(Theme.Space.INSET / 2), dp(Theme.Space.SECTION_GAP_X50 / 2), dp(Theme.Space.INSET / 2),
                        dp(Theme.Space.TITLE_GAP_X50_TITLE / 2));
                list.addView(h);
            }
            list.addView(row(r));
        }
        sv = new ScrollView(this);
        sv.setClipToPadding(false);
        sv.addView(list);
        sv.getViewTreeObserver().addOnScrollChangedListener(this::angleVisibility);
        sv.getViewTreeObserver().addOnGlobalLayoutListener(this::angleVisibility);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL);
        sv.setBackground(bg);
        root.addView(sv, new FrameLayout.LayoutParams(dp(PANEL_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
        setContentView(root);
        focusRow(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (i.getBooleanExtra(EXTRA_CLOSE, false)) {
            finish();
            return;
        }
        if (pickerShown) closePicker();
        focusRow(i);
        refreshAll();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        refreshAll();
        main.removeCallbacks(angleTick);
        main.postDelayed(angleTick, Menu.ANGLE_REFRESH_MS);
        main.post(this::angleVisibility);
    }

    @Override protected void onPause() {
        resumed = false;
        main.removeCallbacks(angleTick);
        angleVisibility();
        super.onPause();
    }

    @Override protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }

    private void focusRow(Intent i) {
        MenuRow r = Menu.rowOf(i == null ? null : i.getStringExtra(EXTRA_ROW));
        View v = r == null ? null : views.get(r);
        if (v != null) main.post(v::requestFocus);
    }

    /**
     * One page of the panel (the rows, or the picture mode list): a column with room for the focused row's 1.04 scale
     * (clipToPadding off, so the scaled row's edges and outline are not cut by the page padding).
     */
    private LinearLayout page() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(Theme.Space.PAGE_PAD_H_X50_PAGE / 2), dp(Theme.Space.PAGE_PAD_V / 2), dp(Theme.Space.PAGE_PAD_H_X50_PAGE / 2),
                dp(Theme.Space.PAGE_PAD_V_X50_PAGE / 2));
        p.setClipToPadding(false);
        p.setClipChildren(false);
        return p;
    }

    /**
     * A row: the title takes the room the value leaves (at most two lines), the value one line of at most VALUE_MAX_DP
     * ending in an ellipsis, so no value can squeeze the title (t14 live: vertical one-letter titles on the HDMI rows,
     * a half-screen remote row). The focused look is the menu's TvFocus style.
     */
    private LinearLayout line(String titleText, TextView value) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(Theme.Space.ROW_PAD_H / 2), dp(Theme.Space.ROW_PAD_V / 2), dp(Theme.Space.ROW_PAD_H / 2),
                dp(Theme.Space.ROW_PAD_V / 2));
        TextView title = Ui.label(this, titleText, Theme.Text.LABEL_X50, Theme.Color.WHITE);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setMaxWidth(dp(VALUE_MAX_DP));
        l.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.setMarginStart(dp(Theme.Space.ICON_GAP_X50 / 2));
        l.addView(value, vp);
        GradientDrawable focused = new GradientDrawable();
        focused.setCornerRadius(dp(Theme.Radius.ROW / 2));
        focused.setColor(Color.TRANSPARENT);
        l.setBackground(focused);
        l.setOnFocusChangeListener((v, has) -> {
            focused.setColor(has ? ACCENT : Color.TRANSPARENT);
            focused.setStroke(has ? dp(Theme.Stroke.W4 / 2) : 0, Theme.Color.WHITE);
            title.setTypeface(Ui.font(this, has ? Theme.Text.LABEL_X50_FOCUSED : Theme.Text.LABEL_X50));
            value.setTextColor(has ? Theme.Color.WHITE : VALUE);
            v.animate().scaleX(has ? Theme.Focus.MENU_LIST : 1f).scaleY(has ? Theme.Focus.MENU_LIST : 1f)
                    .setDuration(Theme.Motion.MS90).start();
        });
        return l;
    }

    /** A row of a single choice list: the stock radio button at its end, the chosen one in the accent. */
    private LinearLayout choice(String titleText, boolean on) {
        LinearLayout l = line(titleText, Ui.label(this, "", Theme.Text.VALUE_X50_CHOICE, VALUE));
        ImageView radio = Icons.view(this, R.drawable.lumen_ic_radio_off, Icons.ROW_DP);
        Icons.radio(radio, on);
        end(l, radio, null);
        return l;
    }

    /** An icon at a row's end (apps/core/lumen-icons), in the row's focus colours when {@code tint} is given. */
    private void end(LinearLayout l, ImageView icon, ColorStateList tint) {
        if (tint != null) icon.setImageTintList(tint);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(Icons.ROW_DP), dp(Icons.ROW_DP));
        ip.setMarginStart(dp(Theme.Space.ICON_GAP / 2));
        l.addView(icon, ip);
    }

    private View row(MenuRow r) {
        TextView value = Ui.label(this, "", Theme.Text.VALUE, VALUE);
        LinearLayout l = line(str(r.key()), value);
        l.setFocusable(Menu.focusable(r));
        values.put(r, value);
        views.put(r, l);
        if (r.kind == RowKind.LINK) end(l, Icons.chevron(this), Icons.tint(VALUE, Theme.Color.WHITE, VALUE));
        // stock: the ALLM choice is on screen only while the game mode reads Auto, the game speed only while it reads
        // On (readHdmi / allmFor / speedFor show them then)
        if (r == MenuRow.ALLM || r == MenuRow.GAME_SPEED) l.setVisibility(View.GONE);
        l.setOnKeyListener((v, code, e) -> {
            MenuKey k = code == KeyEvent.KEYCODE_DPAD_LEFT ? MenuKey.LEFT
                    : code == KeyEvent.KEYCODE_DPAD_RIGHT ? MenuKey.RIGHT
                    : code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ? MenuKey.OK : null;
            if (k == null) return false;
            MenuAct a = Menu.act(r, k);
            if (a == null) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) act(r, a, e.getRepeatCount());
            return true;
        });
        return l;
    }

    private void act(MenuRow r, MenuAct a, int repeat) {
        if (repeat == 0) Log.i(App.TAG, "menu: " + r + " " + a);
        switch (a) {
            case FLIP:
                if (repeat > 0) return;
                if (r == MenuRow.EYE) eyeFlip();
                else if (r == MenuRow.DYNAMIC_BLACK) bg(r, this::dynamicBlackFlip);
                else if (r == MenuRow.DYNAMIC_CONTRAST) bg(r, () -> show(r, onOff(Sequences.dynamicContrastSet(hal, !hal.dynamicContrast()))));
                else if (r == MenuRow.EARC) bg(r, () -> {
                    boolean on = HdmiSequences.earcSet(hdmi, !hdmi.earc());
                    EarcLink.userChanged(on);
                    showEarc(on);
                });
                else if (r == MenuRow.REAR) bg(r, () -> showPut(Sequences.rear(hal, !Sequences.isRear(hal.putMode()))));
                else if (r == MenuRow.STATS) {
                    org.lumen.stats.PrefsState st = org.lumen.stats.PrefsState.get(this);
                    st.setOn(!st.on());
                    showStats();
                }
                else bg(r, () -> {
                    Sequences.toggle(hal, r.toggle, !hal.get(r.toggle));
                    readToggles();
                });
                return;
            case PREV:
            case NEXT:
                if (repeat > 0) return;
                int d = a == MenuAct.PREV ? -1 : 1;
                switch (r) {
                    case EYE_MODE: bg(r, () -> {
                        int m = Sequences.eyeMode(hal, hal.eyeMode() == Hal.EYE_MODE_FOLLOW ? Hal.EYE_MODE_FULL : Hal.EYE_MODE_FOLLOW);
                        showEye(Sequences.eyeSwitch(hal, props), m);
                    });
                        return;
                    case SOUND_MODE: bg(r, () -> show(r, str(Menu.soundKey(Sequences.soundStep(hal, d))))); return;
                    case SOUND_OUTPUT: bg(r, () -> {
                        String next = AudioRules.step(AudioOutput.rows(this), AudioOutput.kind(this), d);
                        main.post(() -> AudioOutput.choose(this, next));
                        show(r, str(Menu.outKey(next, earcLinked)));
                    });
                        return;
                    case AUDIO_FORMAT: {
                        String next = AudioRules.formatStep(AudioOutput.format(this), d);
                        AudioOutput.chooseFormat(this, next);
                        show(r, str(Menu.formatKey(next)));
                        return;
                    }
                    case HDMI_VERSION: bg(r, () -> show(r, str(Menu.edidKey(HdmiSequences.edidFlip(hdmi))))); return;
                    case HDMI_RANGE: bg(r, () -> show(r, str(Menu.rangeKey(HdmiSequences.rangeStep(hdmi, d))))); return;
                    case GAME_MODE: bg(r, () -> {
                        int cur = HdmiSequences.gameModeRead(hdmi);
                        int now = HdmiSequences.gameModeSet(hdmi, AudioRules.gameStep(cur, d));
                        show(r, str(Menu.gameKey(now)));
                        allmFor(now);
                        speedFor(now);
                    });
                        return;
                    case ALLM: bg(r, () -> show(r, str(Menu.allmKey(HdmiSequences.allmStep(hdmi))))); return;
                    case GAME_SPEED: bg(r, () -> {
                        if (!AudioRules.speedShown(HdmiSequences.gameModeRead(hdmi))) {
                            speedShown(false);
                            return;
                        }
                        int cur = HdmiSequences.gameSpeedRead(hdmi);
                        if (cur < 0) {
                            show(r, getString(R.string.unavailable));
                            return;
                        }
                        if (HdmiSequences.topSpeed(cur)) {
                            Log.i(App.TAG, "game speed: standard from option " + cur);
                            show(r, str(Menu.speedKey(HdmiSequences.gameSpeedBasic(hdmi))));
                            return;
                        }
                        // stock: top speed only after its dialog (the picture goes back to the default shape)
                        Log.i(App.TAG, "game speed: top speed dialog (option " + cur + ")");
                        main.post(() -> dialog(R.string.speed_top, R.string.speed_top_confirm, R.string.speed_switch,
                                R.string.cancel, ans -> {
                                    Log.i(App.TAG, "game speed: top speed dialog " + ans);
                                    if (ans == ConfirmAnswer.CONFIRM) bg(r, () -> show(r, str(Menu.speedKey(
                                            HdmiSequences.gameSpeedTop(hdmi, () -> Sequences.cornerReset(hal))))));
                                }));
                    });
                        return;
                    case SLEEP_TIMER:
                        SleepAlarm.set(this, Menu.sleepStep(SleepAlarm.chosenMinutes(this), d));
                        showSleep();
                        return;
                    default: return;
                }
            case DEC:
            case INC:
                if (r == MenuRow.LIGHT) {
                    lightPress(a == MenuAct.DEC ? -1 : 1);
                    return;
                }
                if (!stepping.compareAndSet(false, true)) return;
                int s = a == MenuAct.DEC ? -1 : 1;
                worker.execute(() -> {
                    try {
                        show(r, String.valueOf(Sequences.pictureStep(hal, r.picture(), s)));
                    } catch (Exception e) {
                        fail(r, e);
                    } finally {
                        stepping.set(false);
                    }
                });
                return;
            case OPEN:
                if (r == MenuRow.ANDROID_SETTINGS) {
                    startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    finish();
                } else if (r == MenuRow.MANUAL_FOCUS) {
                    // stock (consumer X50: newsettings closes its menu only on commercial units): the menu stays, the
                    // overlay comes on top with its arrows clear of the menu panel (SystemUI FocusAdjust from
                    // newsettings: 600 px side margins); BACK or 3 s idle there returns here
                    if (repeat == 0) FocusActivity.open(this, true);
                } else if (r == MenuRow.HDMI_INPUTS) {
                    // org.lumen.tvinput's settings: source at power-on, HDMI-CEC device options, auto switch
                    try {
                        startActivity(new Intent().setComponent(new ComponentName("org.lumen.tvinput",
                                "org.lumen.tvinput.SettingsActivity")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        finish();
                    } catch (RuntimeException e) {
                        Log.w(App.TAG, "tvinput settings: " + e);
                        show(r, getString(R.string.unavailable));
                    }
                } else if (r == MenuRow.ZOOM_SHIFT) {
                    // stock ZoomMoveWind sits over the settings and BACK returns to them: LensActivity reopens the
                    // menu on this row when it closes (EXTRA_FROM_MENU)
                    if (repeat > 0) return;
                    startActivity(new Intent(this, LensActivity.class).putExtra(LensActivity.EXTRA_FROM_MENU, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    finish();
                } else if (r == MenuRow.MANUAL_KEYSTONE) {
                    // stock KeyStoneWind sits over the open menu and BACK returns to it: the corner screen reopens the
                    // menu on this row when it closes (EXTRA_FROM_MENU)
                    startActivity(new Intent(this, CornerActivity.class).putExtra(CornerActivity.EXTRA_FROM_MENU, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    finish();
                }
                return;
            case RUN:
                if (repeat > 0) return;
                run(r);
                return;
            case PICK:
                if (repeat == 0 && r == MenuRow.PICTURE_MODE) openPicker();
                else if (repeat == 0 && r == MenuRow.PLACEMENT) openPlacement();
                return;
            default:
        }
    }

    private interface Job { void run() throws Exception; }

    private void bg(MenuRow r, Job j) {
        worker.execute(() -> {
            try {
                j.run();
            } catch (Exception e) {
                fail(r, e);
            }
        });
    }

    private void run(MenuRow r) {
        if (r == MenuRow.REMOTE) {
            RemotePairing.startPairing(getApplicationContext());
            show(r, getString(R.string.remote_searching));
            main.postDelayed(this::showRemote, 1500);
            return;
        }
        if (r == MenuRow.AUTO_FOCUS) {
            // stock: the focus runs with the picture free; the menu closes and a short notice stays
            TvFocus.toast(this, R.string.focusing, false);
            KeyReceiver.autoFocus(getApplicationContext());
            finish();
            return;
        }
        if (r == MenuRow.AUTO_KEYSTONE) main.removeCallbacks(akClear);
        show(r, getString(R.string.working));
        worker.execute(() -> {
            try {
                switch (r) {
                    case AUTO_KEYSTONE: {
                        int v = Sequences.autoKeystone(hal);
                        Log.i(App.TAG, "autoKst() -> " + v);
                        show(r, str(Menu.akResultKey(v)));
                        main.removeCallbacks(akClear);
                        main.postDelayed(akClear, AK_NOTICE_MS);
                        break;
                    }
                    case KEYSTONE_RESET: Sequences.keystoneReset(hal); show(r, getString(R.string.done)); break;
                    default:
                }
            } catch (Exception e) {
                Log.w(App.TAG, r + ": " + e);
                show(r, getString(R.string.failed));
            }
        });
    }

    // ------------------------------------------------------------------ eye protection (stock confirm dialogs)

    /**
     * The eye switch row: the stock confirm dialog first, the call after the answer (Menu.eyeAfter: off only after an
     * explicit "turn off", on after "turn on"; nothing is sent while the dialog is open, so LumenEyeGuard's cover, which
     * comes up as soon as 62 reads off, can never hide a dialog that still has to be answered).
     */
    private void eyeFlip() {
        Boolean on = eyeOn;
        if (on == null) return;
        final boolean wasOn = on;
        dialog(wasOn ? R.string.eye_off_title : R.string.eye_on_title, wasOn ? R.string.eye_off_desc : R.string.eye_on_desc,
                wasOn ? R.string.eye_off_confirm : R.string.eye_on_confirm, R.string.cancel, a -> {
                    Boolean v = Menu.eyeAfter(wasOn, a);
                    Log.i(App.TAG, "eye switch dialog (was " + (wasOn ? "on" : "off") + "): " + a + " -> "
                            + (v == null ? "nothing sent" : "61(" + v + ")"));
                    if (v != null) bg(MenuRow.EYE, () -> eyeApply(v));
                });
    }

    /** Worker thread: the stock switch (61 + property, read back 62), then both eye rows from the vendor. */
    private void eyeApply(boolean v) throws Exception {
        boolean on = Sequences.eyeSet(hal, props, v);
        Integer mode = null;
        try {
            mode = hal.eyeMode();
        } catch (Exception e) {
            Log.w(App.TAG, "eye mode read: " + e);
        }
        showEye(on, mode);
    }

    // ------------------------------------------------------------------ placement list (stock projection_settings)

    /** OK / RIGHT on the placement row: 9 and 3 read on the worker (as the stock page shows), then the radio list. */
    private void openPlacement() {
        bg(MenuRow.PLACEMENT, () -> {
            boolean auto = hal.autoReverse();
            int p = hal.putMode();
            showPlacement(auto, p);
            main.post(() -> showPlacementList(auto, p));
        });
    }

    /**
     * Main thread: the stock projection page's radios in the settings tree order (Sequences.PLACEMENTS: Auto, desk,
     * ceiling), the one stock shows checked (Sequences.shownPlacement: Auto while the auto flip is on, desk and ceiling
     * then both unchecked) marked and focused. OK picks (pickPlacement), BACK returns to the rows without a change.
     */
    private void showPlacementList(boolean auto, int p) {
        if (isFinishing() || !resumed) return;
        LinearLayout l = page();
        TextView title = Ui.label(this, str(MenuRow.PLACEMENT.key()), Theme.Text.HEADLINE, Theme.Color.WHITE);
        title.setPadding(dp(Theme.Space.INSET / 2), 0, 0, dp(Theme.Space.TITLE_GAP_X50_PLACEMENT_LIST / 2));
        l.addView(title);
        Placement shown = Sequences.shownPlacement(auto, p);
        View first = null, current = null;
        for (Placement c : Sequences.PLACEMENTS) {
            LinearLayout item = choice(str(Menu.placementKey(c)), c == shown);
            item.setFocusable(true);
            item.setOnKeyListener((v, code, e) -> {
                if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) pickPlacement(c, auto);
                return true;
            });
            l.addView(item);
            if (first == null) first = item;
            if (c == shown) current = item;
        }
        sv.removeAllViews();
        sv.addView(l);
        sv.scrollTo(0, 0);
        pickerShown = true;
        pickerRow = MenuRow.PLACEMENT;
        View f = current != null ? current : first;
        if (f != null) f.requestFocus();
        Log.i(App.TAG, "placement list open, auto flip " + auto + ", put mode " + p);
    }

    /**
     * A placement radio picked (back to the rows at once), stock ProjectionViewModel.postAction on the X50:
     * Auto = setAutoVerticalTurnV5(the flipped check): Sequences.autoTurn(Sequences.autoTurnTarget(auto before)), so
     * on, or off when Auto was already checked (then desk / ceiling from the put mode); desk = setProjectorPutModeV5(10)
     * every time (Sequences.placement: 3, setAutoReverse(false), 2); ceiling = the X50 hoist rule on the put mode read
     * now (1 / 3: V5(11) at once; else the stock confirm dialog, "change" = Sequences.ceilingConfirmed, nothing sent on
     * cancel). After a V5 the row shows desk / ceiling as stock does (Auto unchecked, no 9 read that could be stale).
     */
    private void pickPlacement(Placement c, boolean autoBefore) {
        closePicker();
        Log.i(App.TAG, "placement picked " + c + " (auto flip was " + autoBefore + ")");
        switch (c) {
            case AUTO: {
                boolean target = Sequences.autoTurnTarget(autoBefore);
                show(MenuRow.PLACEMENT, getString(R.string.working));
                bg(MenuRow.PLACEMENT, () -> {
                    boolean now = Sequences.autoTurn(hal, target, SystemClock::sleep);
                    Log.i(App.TAG, "auto flip " + target + " sent, vendor reports " + now);
                    showPlacement(now, hal.putMode());
                });
                return;
            }
            case DESK:
                show(MenuRow.PLACEMENT, getString(R.string.working));
                bg(MenuRow.PLACEMENT, () -> showPlacement(false, Sequences.placement(hal, false)));
                return;
            case CEILING:
                bg(MenuRow.PLACEMENT, () -> {
                    int cur = hal.putMode();
                    if (!Sequences.ceilingNeedsConfirm(cur)) {
                        showPlacement(false, Sequences.placement(hal, true));
                        return;
                    }
                    main.post(() -> dialog(R.string.ceiling_title, R.string.ceiling_desc, R.string.ceiling_confirm, R.string.cancel,
                            a -> {
                                if (a == ConfirmAnswer.CONFIRM) bg(MenuRow.PLACEMENT, () -> showPlacement(false, Sequences.ceilingConfirmed(hal)));
                            }));
                });
                return;
            default:
        }
    }

    private interface Answered { void on(ConfirmAnswer a); }

    /**
     * A confirm dialog: the answer is delivered once (a button, Back, or a dismiss for any other reason), the focus
     * starts on the cancel button (stock default), every colour from TvFocus (the DeviceDefault buttons of this image
     * were unreadable).
     */
    private void dialog(int title, int msg, int yes, int no, Answered done) {
        AtomicBoolean once = new AtomicBoolean();
        Answered one = a -> { if (once.compareAndSet(false, true)) done.on(a); };
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setMessage(msg)
                .setPositiveButton(yes, (x, w) -> one.on(ConfirmAnswer.CONFIRM))
                .setNegativeButton(no, (x, w) -> one.on(ConfirmAnswer.CANCEL))
                .setOnCancelListener(x -> one.on(ConfirmAnswer.BACK))
                .setOnDismissListener(x -> one.on(ConfirmAnswer.DISMISS))
                .create();
        d.setOnShowListener(x -> {
            TvFocus.dialog(d);
            d.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
        });
        d.show();
    }

    // ------------------------------------------------------------------ reads

    /** The light level on screen (main thread): 1..10, Hal.LIGHT_BOOST, or -1 while unknown. */
    private int lightShown = -1;
    private final Runnable lightSend = () -> {
        final int want = lightShown;
        worker.execute(() -> {
            try {
                int now = Sequences.lightSend(hal, want, StockLight.boost(App.bootModel()));
                Log.i(App.TAG, "light: sent " + want + ", reads " + now);
                showLight(now);
            } catch (Exception e) {
                fail(MenuRow.LIGHT, e);
            }
        });
    };

    /** LEFT / RIGHT on the light row (main thread): the new level shows at once, the send follows 200 ms after the last key. */
    private void lightPress(int dir) {
        int n = Sequences.lightNext(lightShown, dir);
        if (n == lightShown) return;
        lightShown = n;
        show(MenuRow.LIGHT, String.valueOf(n));
        main.removeCallbacks(lightSend);
        main.postDelayed(lightSend, Sequences.LIGHT_SEND_DELAY_MS);
    }

    /** A level read from the vendor (any thread). */
    private void showLight(int level) {
        String t = Menu.lightText(level);
        String v = t == null ? getString(R.string.eye_unknown) : "light_boost".equals(t) ? getString(R.string.light_boost) : t;
        main.post(() -> {
            if (main.hasCallbacks(lightSend)) return;                // a newer level waits for its send
            lightShown = level;
            show(MenuRow.LIGHT, v);
        });
    }

    private void refreshAll() {
        showRemote();
        showSleep();
        showPermissions();
        showStats();
        worker.execute(() -> {
            readToggles();
            Boolean on = null;
            Integer mode = null;
            try {
                on = Sequences.eyeSwitch(hal, props);
                mode = hal.eyeMode();
            } catch (Exception e) {
                Log.w(App.TAG, "eye read: " + e);
                problem(e);
            }
            showEye(on, mode);
            try {
                int p = hal.putMode();
                Boolean auto = null;
                try {
                    auto = hal.autoReverse();
                } catch (Exception e) {
                    Log.w(App.TAG, "auto flip read: " + e);
                }
                showPlacement(auto, p);
            } catch (Exception e) {
                fail(MenuRow.PLACEMENT, e);
                fail(MenuRow.REAR, e);
            }
            for (MenuRow r : Menu.rows(App.bootModel())) {
                if (r.kind != RowKind.SLIDER) continue;
                try {
                    if (r == MenuRow.LIGHT) {
                        showLight(Sequences.lightRead(hal, StockLight.boost(App.bootModel())));
                        continue;
                    }
                    show(r, String.valueOf(hal.pictureGet(r.picture())));
                } catch (Exception e) {
                    fail(r, e);
                }
            }
            try {
                show(MenuRow.SOUND_MODE, str(Menu.soundKey(hal.soundEffect())));
            } catch (Exception e) {
                fail(MenuRow.SOUND_MODE, e);
            }
            readPicture();
            showAngles();
            readHdmi();
        });
    }

    // ------------------------------------------------------------------ picture page

    /**
     * Worker thread: picture mode (34), dynamic contrast (114), dynamic black (174; greyed in the modes where the
     * vendor refuses it). Also after every picture mode change: the vendor keeps dynamic black per mode and restores it
     * itself, stock only re-reads it (PictureRepository.refreshBlackEnhance).
     */
    private void readPicture() {
        int mode = -1;
        try {
            mode = hal.pictureMode();
            show(MenuRow.PICTURE_MODE, str(Menu.pictureModeKey(stockMenu, mode)));
        } catch (Exception e) {
            fail(MenuRow.PICTURE_MODE, e);
        }
        try {
            show(MenuRow.DYNAMIC_CONTRAST, onOff(hal.dynamicContrast()));
        } catch (Exception e) {
            fail(MenuRow.DYNAMIC_CONTRAST, e);
        }
        if (!StockLight.has(App.bootModel(), FeatureId.PICTURE_DYNAMIC_BLACK)) return;   // no stock row, nothing read
        try {
            showBlack(Sequences.dynamicBlackOn(hal.dynamicBlack()), mode);
        } catch (Exception e) {
            fail(MenuRow.DYNAMIC_BLACK, e);
        }
    }

    /**
     * The dynamic black switch, worker thread: the picture mode read first; in a mode where the vendor refuses it
     * (Sequences.dynamicBlackAllowed) nothing is sent; else stock setDynamicBlackType(on ? 1 : 0) and 174 read back.
     */
    private void dynamicBlackFlip() throws Exception {
        int mode = hal.pictureMode();
        if (!Sequences.dynamicBlackAllowed(mode)) {
            showBlack(Sequences.dynamicBlackOn(hal.dynamicBlack()), mode);
            return;
        }
        showBlack(Sequences.dynamicBlackSet(hal, !Sequences.dynamicBlackOn(hal.dynamicBlack())), mode);
    }

    /** The dynamic black row: On / Off, or greyed with the reason in a mode where the vendor refuses it. */
    private void showBlack(boolean on, int mode) {
        boolean allowed = mode < 0 || Sequences.dynamicBlackAllowed(mode);
        show(MenuRow.DYNAMIC_BLACK, allowed ? onOff(on) : str(Menu.dynamicBlackBlockedKey(mode)));
        main.post(() -> {
            View v = views.get(MenuRow.DYNAMIC_BLACK);
            if (v != null) v.setAlpha(allowed ? 1f : Theme.Alpha.DIM_X50);
        });
    }

    // ------------------------------------------------------------------ picture mode list (stock image_mode_4_state)

    /**
     * OK / RIGHT on the picture mode row: 34 read on the worker, then the list page with the current mode marked. While
     * the game mode runs the list stays closed with the stock toast (shared PictureSettingsRule, as the new menu).
     */
    private void openPicker() {
        bg(MenuRow.PICTURE_MODE, () -> {
            String closed = PictureSettingsRule.check(X50ProPictureRows.PICTURE_PAGES, FeatureId.PICTURE_MODE,
                    () -> HdmiSequences.gameOn(hdmi.gameProp()), hal::pictureMode, () -> null);
            if (closed != null) {
                Log.i(App.TAG, "picture mode list refused: game mode runs");
                main.post(() -> TvFocus.toast(this, R.string.lumen_m_ps_game, false));
                return;
            }
            int cur = hal.pictureMode();
            main.post(() -> showPicker(cur));
        });
    }

    /**
     * Main thread: the list page in the panel instead of the rows, as the stock sub-page: the title, then every mode of
     * Sequences.pickerModes (AI, the factory default, first; the mode the vendor reports now always included), the
     * current one marked and focused. OK picks, BACK returns to the rows without a change.
     */
    private void showPicker(int cur) {
        if (isFinishing() || !resumed) return;
        LinearLayout p = page();
        TextView title = Ui.label(this, str(MenuRow.PICTURE_MODE.key()), Theme.Text.HEADLINE, Theme.Color.WHITE);
        title.setPadding(dp(Theme.Space.INSET / 2), 0, 0, dp(Theme.Space.TITLE_GAP_X50_PLACEMENT_LIST / 2));
        p.addView(title);
        View first = null, current = null;
        for (int m : Sequences.pickerModes(stockMenu, cur)) {
            LinearLayout item = choice(str(Menu.pictureModeKey(stockMenu, m)), m == cur);
            item.setFocusable(true);
            final int id = m;
            item.setOnKeyListener((v, code, e) -> {
                if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) pick(id);
                return true;
            });
            p.addView(item);
            if (first == null) first = item;
            if (m == cur) current = item;
        }
        sv.removeAllViews();
        sv.addView(p);
        sv.scrollTo(0, 0);
        pickerShown = true;
        pickerRow = MenuRow.PICTURE_MODE;
        View f = current != null ? current : first;
        if (f != null) f.requestFocus();
        Log.i(App.TAG, "picture mode list open, current " + cur);
    }

    /** Main thread: back to the rows, the focus on the row of the list (picture mode or placement). */
    private void closePicker() {
        if (!pickerShown) return;
        pickerShown = false;
        sv.removeAllViews();
        sv.addView(list);
        View v = views.get(pickerRow);
        if (v != null) main.post(v::requestFocus);
    }

    /**
     * A mode picked in the list: back to the rows at once, then on the worker stock setImageMode
     * (Sequences.pictureModeChoose: nothing sent for the current mode, 34 read back until the vendor reports the new
     * one) and the whole picture page read again (dynamic black and contrast follow the mode in the vendor).
     */
    private void pick(int id) {
        closePicker();
        show(MenuRow.PICTURE_MODE, getString(R.string.working));
        bg(MenuRow.PICTURE_MODE, () -> {
            int now = Sequences.pictureModeChoose(hal, stockMenu, id, SystemClock::sleep);
            Log.i(App.TAG, "picture mode picked " + id + ", vendor reports " + now);
            if (now == id && GamePictureOption.on()) {          // the option's pick of the game mode, latency settings off
                try {
                    X50GamePicture.picked(X50GamePicture.vendor(gmpf, gmpf, gmpf, gmpf, stockMenu, SystemClock::sleep,
                            X50Features.featuresOf(App.bootModel())), id);
                } catch (Throwable t) {
                    Log.w(App.TAG, "picture mode in game: " + t);
                }
            }
            readPicture();
        });
    }

    /** BACK on the picture mode list returns to the rows (its UP, as Activity's own BACK); elsewhere the default. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (pickerShown && e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) closePicker();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // ------------------------------------------------------------------ level angles: stock dialog calls

    /**
     * Main thread, on every scroll / layout / resume / pause: are the angle rows on screen in a resumed menu? On the
     * change, the worker starts (show) or stops (dismiss) Sequences.AngleWatch, and the 5 s heartbeat runs while on.
     */
    private void angleVisibility() {
        View v = views.get(MenuRow.HORIZONTAL_ANGLE);
        boolean on = resumed && v != null && v.isShown() && v.getLocalVisibleRect(new Rect());
        if (on == anglesShown) return;
        anglesShown = on;
        main.removeCallbacks(angleBeatTick);
        Log.i(App.TAG, "level angles " + (on ? "on screen: stock calibration heartbeat on" : "off screen: heartbeat off"));
        worker.execute(() -> {
            try {
                if (on) angleWatch.start();
                else angleWatch.stop();
            } catch (Exception e) {
                Log.w(App.TAG, "angle watch " + (on ? "start" : "stop") + ": " + e);
            }
        });
        if (on) main.postDelayed(angleBeatTick, Sequences.ANGLE_HEARTBEAT_MS);
    }

    /** Stock keepHeartBeat: setMotionACalEnable(true) every ANGLE_HEARTBEAT_MS while the rows are on screen. */
    private void angleBeat() {
        if (!anglesShown) return;
        worker.execute(() -> {
            try {
                angleWatch.beat();
            } catch (Exception e) {
                Log.w(App.TAG, "angle heartbeat: " + e);
            }
        });
        main.postDelayed(angleBeatTick, Sequences.ANGLE_HEARTBEAT_MS);
    }

    /** One read of the level angles on the worker, then the next one ANGLE_REFRESH_MS later (stops on a failure). */
    private void readAngles() {
        if (!resumed) return;
        worker.execute(() -> {
            if (showAngles() && resumed) main.postDelayed(angleTick, Menu.ANGLE_REFRESH_MS);
        });
    }

    /** MotionDetectionManager 25, read only. Worker thread. False when the angles cannot be read. */
    private boolean showAngles() {
        try {
            float[] a = Sequences.levelAngles(hal);
            if (a == null) {
                show(MenuRow.HORIZONTAL_ANGLE, getString(R.string.unavailable));
                show(MenuRow.VERTICAL_ANGLE, getString(R.string.unavailable));
                return false;
            }
            show(MenuRow.HORIZONTAL_ANGLE, Menu.angleText(a[0]));
            show(MenuRow.VERTICAL_ANGLE, Menu.angleText(a[1]));
            return true;
        } catch (Exception e) {
            fail(MenuRow.HORIZONTAL_ANGLE, e);
            fail(MenuRow.VERTICAL_ANGLE, e);
            return false;
        }
    }

    /**
     * x50-hdmi rows, worker thread: sound output (stored choice; eARC label while TV 79 reads linked), audio format (row
     * shown only with a soundbar), eARC (TV 66), ALLM (TV 130); HDMI version / range / game mode only with an HDMI input
     * on screen (TV 4), else the "HDMI only" note.
     */
    private void readHdmi() {
        try {
            earcLinked = hdmi.earcStatus() == HdmiHal.EARC_LINKED;
        } catch (Exception e) {
            earcLinked = false;
        }
        show(MenuRow.SOUND_OUTPUT, str(Menu.outKey(AudioOutput.kind(this), earcLinked)));
        boolean fmt = AudioOutput.formatRowVisible(this);
        main.post(() -> {
            View v = views.get(MenuRow.AUDIO_FORMAT);
            if (v != null) v.setVisibility(fmt ? View.VISIBLE : View.GONE);
        });
        show(MenuRow.AUDIO_FORMAT, str(Menu.formatKey(AudioOutput.format(this))));
        try {
            showEarc(hdmi.earc());
        } catch (Exception e) {
            fail(MenuRow.EARC, e);
        }
        try {
            HdmiSequences.needHdmi(hdmi);
            show(MenuRow.HDMI_VERSION, str(Menu.edidKey(hdmi.edidVersion())));
            show(MenuRow.HDMI_RANGE, str(Menu.rangeKey(hdmi.hdmiRange())));
            int level = HdmiSequences.gameModeRead(hdmi);
            show(MenuRow.GAME_MODE, str(Menu.gameKey(level)));
            allmFor(level);
            speedFor(level);
        } catch (Exception e) {
            fail(MenuRow.HDMI_VERSION, e);
            fail(MenuRow.HDMI_RANGE, e);
            fail(MenuRow.GAME_MODE, e);
            allmShown(false);
            speedShown(false);
        }
    }

    /**
     * The ALLM row for game mode LEVEL, worker thread: on screen only in Auto (AudioRules.allmShown, stock PictureFactory),
     * then its value from TV 130 (Menu.allmKey).
     */
    private void allmFor(int level) {
        boolean shown = AudioRules.allmShown(level);
        allmShown(shown);
        if (!shown) return;
        try {
            show(MenuRow.ALLM, str(Menu.allmKey(hdmi.allm())));
        } catch (Exception e) {
            fail(MenuRow.ALLM, e);
        }
    }

    /** The game speed row for game mode LEVEL, worker thread: on screen only while On (AudioRules.speedShown). */
    private void speedFor(int level) {
        boolean shown = AudioRules.speedShown(level);
        speedShown(shown);
        if (!shown) return;
        try {
            show(MenuRow.GAME_SPEED, str(Menu.speedKey(HdmiSequences.gameSpeedRead(hdmi))));
        } catch (Exception e) {
            fail(MenuRow.GAME_SPEED, e);
        }
    }

    private void allmShown(boolean shown) { rowShown(MenuRow.ALLM, shown); }

    private void speedShown(boolean shown) { rowShown(MenuRow.GAME_SPEED, shown); }

    /** Shows or hides a game row (ALLM, game speed); a hidden row hands its focus to the game mode row above it. */
    private void rowShown(MenuRow row, boolean shown) {
        main.post(() -> {
            View v = views.get(row);
            if (v == null) return;
            if (!shown && v.hasFocus()) {
                View g = views.get(MenuRow.GAME_MODE);
                if (g != null) g.requestFocus();
            }
            v.setVisibility(shown ? View.VISIBLE : View.GONE);
        });
    }

    private void showEarc(boolean on) {
        show(MenuRow.EARC, onOff(on));
    }

    private String onOff(boolean on) {
        return getString(on ? R.string.on : R.string.off);
    }

    /** Every switch, read back (a Smart AF flip also changes "auto focus when moved"). Worker thread. */
    private void readToggles() {
        for (MenuRow r : Menu.rows(App.bootModel())) {
            if (r.kind != RowKind.TOGGLE) continue;
            try {
                show(r, getString(hal.get(r.toggle) ? R.string.on : R.string.off));
            } catch (Exception e) {
                fail(r, e);
            }
        }
    }

    private void showEye(Boolean on, Integer mode) {
        eyeOn = on;
        show(MenuRow.EYE, str(Menu.eyeKey(on, mode)));
        String m = mode == null ? getString(R.string.unavailable)
                : mode == Hal.EYE_MODE_FOLLOW ? getString(R.string.eye_mode_follow)
                : mode == Hal.EYE_MODE_FULL ? getString(R.string.eye_mode_full) : String.valueOf(mode);
        show(MenuRow.EYE_MODE, m);
    }

    /** The rear switch leaves the auto flip as it is (stock setRearProjection writes only the put mode). */
    private void showPut(int p) {
        showPlacement(autoTurn, p);
    }

    /** Placement row = the radio stock shows checked (Menu.placementKey: "Auto" while the flip is on), rear from 3. */
    private void showPlacement(Boolean auto, int p) {
        put = p;
        autoTurn = auto;
        show(MenuRow.PLACEMENT, str(Menu.placementKey(auto, p)));
        show(MenuRow.REAR, getString(Sequences.isRear(p) ? R.string.on : R.string.off));
    }

    private void showSleep() {
        long left = SleepAlarm.minutesLeft(this);
        show(MenuRow.SLEEP_TIMER, left <= 0 ? getString(R.string.off) : getString(R.string.sleep_left, left));
    }

    private void showPermissions() {
        boolean scan = checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
        boolean conn = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        show(MenuRow.PERMISSIONS, scan && conn ? getString(R.string.perms_ok) : getString(R.string.perms_missing));
    }

    private void showStats() {
        show(MenuRow.STATS, onOff(org.lumen.stats.PrefsState.get(this).on()));
    }

    private void showRemote() {
        show(MenuRow.REMOTE, remoteText(this, RemotePairing.state(this).bundle()));
    }

    /** The remote row's value from RemotePairing.state (also the quick menu's remote page, X50MenuPages). */
    static String remoteText(Context c, Bundle s) {
        if ("missing_permission".equals(s.getString("err"))) return c.getString(R.string.perms_missing);
        if (s.getBoolean("connected")) return c.getString(R.string.remote_connected, s.getString("name", ""));
        if (s.getBoolean("scanning") || s.getBoolean("pairing")) return c.getString(R.string.remote_searching);
        if (s.getInt("bonded", 0) > 0 || s.getBoolean("bonded")) return c.getString(R.string.remote_bonded);
        return c.getString(R.string.remote_none);
    }

    private void show(MenuRow r, String v) {
        main.post(() -> {
            TextView t = values.get(r);
            if (t != null) t.setText(v);
        });
    }

    private void fail(MenuRow r, Exception e) {
        if (e instanceof HdmiSequences.NoHdmi) {
            // no HDMI input on screen: no game mode, so no ALLM choice either (stock shows it only in Auto)
            if (r == MenuRow.ALLM || r == MenuRow.GAME_MODE) allmShown(false);
            if (r == MenuRow.GAME_SPEED || r == MenuRow.GAME_MODE) speedShown(false);
            if (r != MenuRow.ALLM && r != MenuRow.GAME_SPEED) show(r, getString(R.string.hdmi_only));
            return;
        }
        if (e instanceof HdmiSequences.NotAuto) {
            // the game mode left Auto since the row was shown (another app or the vendor): stock hides the choice
            allmShown(false);
            return;
        }
        Log.w(App.TAG, r + ": " + e);
        problem(e);
        show(r, getString(R.string.unavailable));
    }

    /** One header line when the vendor service cannot be reached or the version guard closed an interface. */
    private void problem(Exception e) {
        String m = String.valueOf(e.getMessage());
        if (!m.contains("not available") && !m.contains("version guard") && !m.contains("mismatch")) return;
        main.post(() -> {
            status.setText(getString(R.string.hal_unreachable, m));
            status.setVisibility(View.VISIBLE);
        });
    }

    private String str(String name) {
        int id = getResources().getIdentifier(name, "string", getPackageName());
        return id == 0 ? name : getString(id);
    }


    private int dp(int v) {
        return Ui.boxDp(this, v); // laid out in the 960x540 dp box: keeps its pixels at the stock density 240
    }
}
