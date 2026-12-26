// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.lumen.projector.R;
import org.lumen.projector.geometry.LensMemory;
import org.lumen.projector.geometry.LensMemoryHal;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The page of the stored lens positions, as lens_memory of the stock's settings: the first row saves where the lens is now under a typed name,
 * every stored position is one row. OK on a position asks what to do (move the lens there, rename, save the current position there, delete), as
 * the menu of the stock. Every call to the vendor goes through {@link LensMemory} on the thread of the {@link LensMemoryHost}. A window of its
 * own on every projector, because a name is typed into it.
 */
public final class LensMemoryActivity extends Activity {
    private static final String TAG = "LumenLensMemory";
    /** Width of the list. */
    private static final int LIST_DP = 400;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static LensMemoryHost sHost;
    /** The menu's row to go back to, run once when the page closes with BACK. */
    private static Runnable sBack;

    /** Main thread. {@code back} brings the menu back, null when the page was not opened from the menu. False: it could not be started. */
    public static boolean open(Context app, LensMemoryHost host, Runnable back) {
        sHost = host;
        sBack = back;
        try {
            app.startActivity(new Intent(app, LensMemoryActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "not opened: " + e);
            return false;
        }
    }

    private LensMemoryHost host;
    private LensMemory mem;
    private LinearLayout list;
    private TextView status;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        host = sHost;
        if (host == null || !host.mayOpen(this)) {                  // null: Android started the page again after the process died
            finish();
            return;
        }
        mem = host.memory();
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

    /** Reads the list and the current position (the vendor's thread), then draws it with row {@code focus} focused. */
    private void refresh(int focus) {
        host.run(() -> {
            List<LensMemory.Entry> l = null;
            int cur = -1;
            try {
                l = mem.list();
                cur = mem.current();
            } catch (Exception e) {
                Log.w(TAG, "read: " + e);
            }
            final List<LensMemory.Entry> got = l;
            final int at = cur;
            MAIN.post(() -> draw(got, at, focus));
        });
    }

    /** {@code got} null: the vendor has not answered. A save asks it again first. */
    private void draw(List<LensMemory.Entry> got, int current, int focus) {
        List<LensMemory.Entry> l = got == null ? Collections.emptyList() : got;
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
        status.setText(got == null ? getString(R.string.lumen_the_projector_is_not_ready) : l.isEmpty() ? getString(R.string.lm_empty) : "");
        status.setVisibility(l.isEmpty() ? View.VISIBLE : View.GONE);
        View f = list.getChildAt(Math.max(0, Math.min(focus, list.getChildCount() - 1)));
        if (f != null) f.requestFocus();
    }

    /**
     * OK on a stored position: the stock item menu, then, where Lumen moves the lens itself, its option of that position, "restore without
     * autofocus" (off = the stock recall; on = LensMemory's own restore of its copy, no autofocus).
     */
    private void actions(LensMemory.Entry e) {
        final boolean noAf = mem.noAutofocus(e.id);
        List<CharSequence> items = new ArrayList<>();
        for (int text : new int[] {R.string.lm_go, R.string.lm_rename, R.string.lm_update, R.string.lm_delete}) items.add(getString(text));
        if (mem.hasOwnWay()) items.add(getString(noAf ? R.string.lm_noaf_on : R.string.lm_noaf_off));
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(e.name)
                .setItems(items.toArray(new CharSequence[0]), (x, which) -> {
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

    /** The move to a position (the vendor's thread) and what the page says after it; the log names what Lumen's copy knew. */
    private int go(LensMemory.Entry e) throws Exception {
        LensMemory.Recall r = mem.recall(e.id);
        Log.i(TAG, e + ": " + r + ", copy " + mem.copyText(e.id));
        switch (r) {
            case DONE: return R.string.lumen_the_lens_is_moving;
            case WITH_AUTOFOCUS: return R.string.lm_with_autofocus;
            default: return R.string.lm_failed;
        }
    }

    /** A vendor call of a row; its answer is the text to show, 0 for none. */
    private interface Call { int go() throws Exception; }

    private void run(LensMemory.Entry e, Call c) {
        final int at = indexOf(e);
        host.run(() -> {
            int text;
            try {
                text = c.go();
            } catch (Exception ex) {
                Log.w(TAG, e + ": " + ex);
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
        host.run(() -> {
            LensMemory.Save s;
            try {
                s = e == null ? mem.create(name) : mem.rename(e, name);
            } catch (Exception ex) {
                Log.w(TAG, "save: " + ex);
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
