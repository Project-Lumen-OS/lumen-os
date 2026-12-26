// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.lensmemory;

import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import org.lumen.hal.HashRule;
import org.lumen.menu.FeatureId;
import org.lumen.projector.R;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.geometry.Mt9681Card;
import org.lumen.projector.hal.PictureGmpf;
import org.lumen.projector.model.ModelRows;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.MenuController;
import org.lumen.ui.Inter;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The stock lens memory page of the X50 Ultra and Ultra Max (newsettings lens_memory, DataViewModel), from the menu's
 * zoom.memory row: the first row saves where the lens is now under a typed name, every stored position is one row. OK
 * on a position asks what to do (move the lens there, rename, save the current position there, delete), as the stock
 * item menu (the RS30 Flagships too, whose stock AgileWall app sends the same calls). Every vendor
 * call runs on the page's HAL thread through {@link LensMemory}; LensMemoryGmpf refuses them on a gmpf hash whose firmware has not
 * the calls, and the page finishes at once on a model whose menu layer has no zoom.memory row or whose firmware has not.
 */
public final class LensMemoryActivity extends android.app.Activity {
    /** The menu's row to go back to (MenuHost.AndroidSide.open), run once when the page closes with BACK. */
    static Runnable sBack;

    /** Width of the list. */
    private static final int LIST_DP = 400;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Handler H;

    static {
        HandlerThread t = new HandlerThread("lumen-lensmem-hal");
        t.start();
        H = new Handler(t.getLooper());
    }

    private static LensMemory sMem;

    /** The page's list over the app's HAL client with the app's store of Lumen's own copies, one per process. */
    private static synchronized LensMemory mem(android.content.Context c) {
        if (sMem == null) sMem = LensMemory.withCopies(new LensMemoryGmpf(), new PictureGmpf(), store(c));
        return sMem;
    }

    /** The preferences file of Lumen's own copies of the stored positions. */
    static final String STORE = "lumen_lens_memory";

    /**
     * LensMemory's own copies of the stored positions and their option "restore without autofocus" in one
     * preferences file of the app, the same for this page and the network API's recall (the menu's Android side). The
     * vendor's list stays the vendor's: only Lumen's values live here.
     */
    static LensMemory.Store store(android.content.Context c) {
        final android.content.SharedPreferences p = c.getApplicationContext()
                .getSharedPreferences(STORE, android.content.Context.MODE_PRIVATE);
        return new LensMemory.Store() {
            @Override public String get(String key) {
                return p.getString(key, null);
            }

            @Override public void put(String key, String value) {
                if (value == null) p.edit().remove(key).apply();
                else p.edit().putString(key, value).apply();
            }
        };
    }

    private LensMemory mem;
    private LinearLayout list;
    private TextView status;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        mem = mem(this);
        // the model's menu layer names the row and its firmware has the calls (ModelRows.of: LENS_MEMORY)
        if (!Unit.known() || !MenuController.profile(this).has(FeatureId.ZOOM_MEMORY)
                || !ModelRows.of(Unit.model(), android.os.SystemProperties.get(HashRule.FIRMWARE_PROP, ""))
                        .contains(FeatureId.ZOOM_MEMORY)
                || !EyeCover.allows(this, "lens memory") || Mt9681Card.refused(this)) {
            finish();
            return;
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        FrameLayout root = new FrameLayout(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(Theme.Space.CARD_PAD_H / 2), dp(Theme.Space.CARD_PAD_V_MT9681_CARD_A / 2), dp(Theme.Space.CARD_PAD_H / 2),
                dp(Theme.Space.CARD_PAD_V_MT9681_CARD_A / 2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.Color.SHEET_1X);
        bg.setCornerRadius(dp(Theme.Radius.CARD_MT9681 / 2));
        card.setBackground(bg);
        TextView title = Ui.label(this, getString(R.string.lumen_m_lens_memory), Theme.Text.TITLE_MT9681_MEMORY, Theme.Color.WHITE);
        title.setPadding(dp(Theme.Space.INSET_MT9681_TITLE / 2), 0, dp(Theme.Space.INSET_MT9681_TITLE / 2), dp(Theme.Space.TITLE_GAP / 2));
        card.addView(title);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sv = new ScrollView(this);
        sv.addView(list);
        card.addView(sv, new LinearLayout.LayoutParams(dp(LIST_DP), LinearLayout.LayoutParams.WRAP_CONTENT));
        status = Ui.label(this, "", Theme.Text.HINT, Theme.Color.WHITE);
        status.setAlpha(Theme.Alpha.MUTED_MT9681_HINT_A);
        status.setPadding(dp(Theme.Space.INSET_MT9681_TITLE / 2), dp(Theme.Space.TEXT_GAP_MT9681 / 2), dp(Theme.Space.INSET_MT9681_TITLE / 2), 0);
        card.addView(status);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL | Gravity.START);
        lp.leftMargin = dp(Theme.Space.ITEM_GAP_MT9681 / 2);
        root.addView(card, lp);
        setContentView(root);
        refresh(0);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) back();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override protected void onPause() {
        super.onPause();
        if (!isFinishing()) finish();                                // never stays behind another window
    }

    private void back() {
        final Runnable r = sBack;
        sBack = null;
        finish();
        if (r != null) MAIN.post(r);
    }

    // ------------------------------------------------------------------ the list

    /** Reads the list and the current position (HAL thread), then draws it with row {@code focus} focused. */
    private void refresh(int focus) {
        H.post(() -> {
            List<LensMemory.Entry> l;
            int cur;
            try {
                l = mem.list();
                cur = mem.current();
            } catch (Exception e) {
                Log.w(Unit.TAG, "lens memory read: " + e);
                l = java.util.Collections.emptyList();
                cur = -1;
            }
            final List<LensMemory.Entry> got = l;
            final int at = cur;
            MAIN.post(() -> draw(got, at, focus));
        });
    }

    private void draw(List<LensMemory.Entry> l, int current, int focus) {
        if (list == null) return;
        list.removeAllViews();
        list.addView(row(getString(R.string.lm_save), false, v -> {
            if (LensMemory.full(l)) TvFocus.toast(this, R.string.lm_full, false);   // no name asked for a refused save
            else askName(null, LensMemory.newId(l));
        }));
        for (LensMemory.Entry e : l) {
            TextView r = row(e.name, e.id == current, v -> actions(e));
            r.setTag(e);
            list.addView(r);
        }
        status.setText(l.isEmpty() ? getString(R.string.lm_empty) : "");
        status.setVisibility(l.isEmpty() ? View.VISIBLE : View.GONE);
        View f = list.getChildAt(Math.max(0, Math.min(focus, list.getChildCount() - 1)));
        if (f != null) f.requestFocus();
    }

    /**
     * OK on a stored position: the stock item menu, then Lumen's option of that position, "restore without autofocus"
     * (off = the stock recall; on = LensMemory's own restore of its copy, no autofocus).
     */
    private void actions(LensMemory.Entry e) {
        final boolean noAf = mem.noAutofocus(e.id);
        CharSequence[] items = {getString(R.string.lm_go), getString(R.string.lm_rename), getString(R.string.lm_update),
                getString(R.string.lm_delete), getString(noAf ? R.string.lm_noaf_on : R.string.lm_noaf_off)};
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(e.name)
                .setItems(items, (x, which) -> {
                    switch (which) {
                        case 0: run(e, () -> go(e)); break;
                        case 1: askName(e, e.id); break;
                        case 2: run(e, () -> mem.update(e) ? R.string.lm_saved : R.string.lm_failed); break;
                        case 3: run(e, () -> mem.delete(e) ? 0 : R.string.lm_failed); break;
                        default: noAutofocus(e, !noAf); break;
                    }
                })
                .create();
        d.setOnShowListener(x -> TvFocus.dialog(d));
        d.show();
    }

    /** The option of one position: it counts from the next move on, or from the one after it when Lumen has yet to learn the position. */
    private void noAutofocus(LensMemory.Entry e, boolean on) {
        run(e, () -> {
            mem.noAutofocus(e.id, on);
            return on ? R.string.lm_noaf_on : R.string.lm_noaf_off;
        });
    }

    /** The move to a position (HAL thread) and what the page says after it; the log names what Lumen's copy knew. */
    private int go(LensMemory.Entry e) throws Exception {
        LensMemory.Recall r = mem.recall(e.id);
        Log.i(Unit.TAG, "lens memory " + e + ": " + r + ", copy " + mem.copyText(e.id));
        switch (r) {
            case DONE: return R.string.lm_moving;
            case WITH_AUTOFOCUS: return R.string.lm_with_autofocus;
            default: return R.string.lm_failed;
        }
    }

    /** A vendor call of a row; its answer is the text to show, 0 for none. */
    private interface Call { int go() throws Exception; }

    private void run(LensMemory.Entry e, Call c) {
        final int at = indexOf(e);
        H.post(() -> {
            int text;
            try {
                text = c.go();
            } catch (Exception ex) {
                Log.w(Unit.TAG, "lens memory " + e + ": " + ex);
                text = R.string.lm_failed;
            }
            final int say = text;
            if (say != 0) MAIN.post(() -> TvFocus.toast(this, say, false));
            refresh(at);
        });
    }

    /** The name question of a new position ({@code e} null) or of a rename, prefilled as stock (Position N / the name). */
    private void askName(LensMemory.Entry e, int id) {
        EditText in = new EditText(this);
        in.setSingleLine(true);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        in.setFilters(new InputFilter[]{new InputFilter.LengthFilter(LensMemoryHal.NAME_MAX)});
        in.setText(e != null ? e.name : getString(R.string.lm_default_name, id));
        in.setSelectAllOnFocus(true);
        in.setTextColor(Theme.Color.WHITE);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(dp(Theme.Space.CARD_PAD_H / 2), dp(Theme.Space.CARD_PAD_V_MT9681_ASK_NAME / 2), dp(Theme.Space.CARD_PAD_H / 2), 0);
        box.addView(in);
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.lm_name_title)
                .setView(box)
                .setPositiveButton(android.R.string.ok, (x, w) -> save(e, in.getText().toString()))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        d.setOnShowListener(x -> {
            TvFocus.dialog(d);
            in.requestFocus();
        });
        d.show();
    }

    private void save(LensMemory.Entry e, String name) {
        final int at = e == null ? Integer.MAX_VALUE : indexOf(e);
        H.post(() -> {
            LensMemory.Save s;
            try {
                s = e == null ? mem.create(name) : mem.rename(e, name);
            } catch (Exception ex) {
                Log.w(Unit.TAG, "lens memory save: " + ex);
                s = LensMemory.Save.REFUSED;
            }
            final int text = s == LensMemory.Save.DONE ? R.string.lm_saved : s == LensMemory.Save.EMPTY_NAME
                    ? R.string.lm_name_empty : s == LensMemory.Save.TAKEN_NAME ? R.string.lm_name_taken
                    : s == LensMemory.Save.FULL ? R.string.lm_full : R.string.lm_failed;
            MAIN.post(() -> TvFocus.toast(this, text, false));
            refresh(at);
        });
    }

    private int indexOf(LensMemory.Entry e) {
        for (int i = 0; i < list.getChildCount(); i++) if (list.getChildAt(i).getTag() == e) return i;
        return 0;
    }

    // ------------------------------------------------------------------ UI

    private TextView row(String s, boolean current, View.OnClickListener click) {
        TextView t = Ui.label(this, s, current ? Theme.Text.LABEL_MT9681_ROW_CURRENT : Theme.Text.LABEL_MT9681_ROW, Theme.Color.WHITE);
        t.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        t.setPadding(dp(Theme.Space.ROW_PAD_H_MT9681 / 2), dp(Theme.Space.ROW_PAD_V_MT9681 / 2), dp(Theme.Space.ROW_PAD_H_MT9681 / 2),
                dp(Theme.Space.ROW_PAD_V_MT9681 / 2));
        t.setSingleLine(true);
        t.setFocusable(true);
        if (current) t.setTextColor(Theme.Color.LUMEN_BLUE);
        StateListDrawable sl = new StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setColor(Theme.Color.WHITE_TINT_MT9681);
        on.setCornerRadius(dp(Theme.Radius.ROW_MT9681_ROW / 2));
        sl.addState(new int[]{android.R.attr.state_focused}, on);
        sl.addState(new int[0], new ColorDrawable(Color.TRANSPARENT));
        t.setBackground(sl);
        t.setOnClickListener(click);
        return t;
    }


    private int dp(int v) {
        return Ui.boxDp(this, v); // laid out in the 960x540 dp box: keeps its pixels at the stock density 240
    }
}
