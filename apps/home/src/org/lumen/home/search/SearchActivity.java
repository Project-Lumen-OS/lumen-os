// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.search;

import android.app.Activity;
import android.app.SearchManager;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.lumen.home.App;
import org.lumen.home.FilesLink;
import org.lumen.home.Launch;
import org.lumen.home.Prefs;
import org.lumen.home.R;
import org.lumen.home.data.AppSource;
import org.lumen.home.data.Card;
import org.lumen.home.img.ArtUrl;
import org.lumen.home.img.ImageLoader;
import org.lumen.home.ui.FieldView;
import org.lumen.home.ui.Keys;
import org.lumen.home.ui.Theme;
import org.lumen.home.ui.TileView;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Elevation;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.voice.SpeechTurn;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.lumen.ui.theme.Theme.Text;

/**
 * Lumen search (the mic key of the remote, web search intents, "Смотреть" on a showcase title), in the Home 2.0 look:
 * the field with the mic on top, then rows of matching apps, results the apps publish, "Search in" an app, recent
 * searches. Voice is push to talk: org.lumen.projector's HomeSearch starts VoiceSearchAlias on mic DOWN (with the
 * key's down time) and MicUpReceiver ends listening on UP; a short tap means keyboard search. Languages without an
 * IME layout get our own on-screen keyboard ({@link TvKeyboard}).
 */
public class SearchActivity extends Activity implements VoiceInput.Listener, TvKeyboard.Listener {
    static volatile SearchActivity sActive;
    public static final String EXTRA_HELD = "held";
    public static final String EXTRA_DOWN_TIME = "down_uptime";
    /** org.lumen.projector HomeSearch.EXTRA_TAP: tap-to-talk (classic launcher voice orb), listen at once. */
    public static final String EXTRA_TAP = "tap_voice";
    private static final String ALIAS = "org.lumen.home.search.VoiceSearchAlias";
    private static final long DEBOUNCE_MS = 250;
    static final long TAP_MS = 400;
    private static final String KEYBOARD_APP = "com.google.android.inputmethod.latin";
    /** Zones: the mic, the field, then the visible result rows. */
    private static final int Z_MIC = -1, Z_FIELD = 0;
    /** The field's text and the mic sit above the field box, whose own elevation (up to 10) once hid the query. */
    static final int FIELD_Z = Elevation.E12;

    private FrameLayout mRoot;
    private ResultRows mResults;
    private EditText mField;
    private FieldBox mFieldBg;
    private MicView mMic;
    private TextView mStatus;
    private TvKeyboard mKb;
    private VoiceInput mVoice;
    private long mVoiceDown;
    private boolean mVoiceOk = true;
    private int mZone = Z_FIELD;
    private Searcher mSearcher;
    private String mQuery = "";
    private final Runnable mRun = () -> runSearch(mField.getText().toString());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.init(this);
        sActive = this;
        mSearcher = new Searcher(this, this::bindResults);
        getWindow().setBackgroundDrawable(new ColorDrawable(Theme.P.bg));
        build();
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handle(i);
    }

    @Override
    protected void onStart() {
        super.onStart();
        mSearcher.shown(true);
    }

    @Override
    protected void onStop() {
        super.onStop();
        mSearcher.shown(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        sActive = this;
        mVoiceOk = VoiceInput.available(this);
        mMic.setVisibility(mVoiceOk ? View.VISIBLE : View.GONE);
        if (!mVoiceOk && mZone == Z_MIC) setZone(Z_FIELD);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (mVoice != null) mVoice.cancel();
        mMic.setListening(false);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mSearcher.cancel();
        if (sActive == this) sActive = null;
        if (mVoice != null) mVoice.destroy();
        mRoot.removeCallbacks(mRun);
    }

    private void handle(Intent i) {
        mVoiceOk = VoiceInput.available(this);
        boolean voice = i.getComponent() != null && ALIAS.equals(i.getComponent().getClassName());
        boolean held = voice && i.getBooleanExtra(EXTRA_HELD, false);
        String q = i.getStringExtra(SearchManager.QUERY);
        Log.i(App.TAG, "search open voice=" + voice + " held=" + held + " action=" + i.getAction());
        if (q != null && !q.isEmpty()) {
            mField.setText(q);
            mField.setSelection(q.length());
            mRoot.removeCallbacks(mRun);
            runSearch(q);
        }
        setZone(Z_FIELD);
        if (voice) {
            if (!mVoiceOk) {
                showStatus(getString(SpeechTurn.ownHears(Locale.getDefault().getLanguage()) ? R.string.voice_get : R.string.voice_none));
                showIme();
                return;
            }
            if (VoiceInput.recentlyFailed()) {
                showStatus(getString(R.string.voice_unavailable_hint));
                showIme();
                return;
            }
            if (!held) {
                if (i.getBooleanExtra(EXTRA_TAP, false)) startVoice(0);
                return;
            }
            long down = i.getLongExtra(EXTRA_DOWN_TIME, 0);
            if (down > 0 && MicUpReceiver.lastUp() >= down) {
                showStatus(getString(R.string.voice_hold));
                showIme();
                return;
            }
            startVoice(down);
        } else if (mKb != null && (q == null || q.isEmpty())) {
            showIme();
        }
    }

    // ------------------------------------------------------------------ UI

    private void build() {
        mRoot = new FrameLayout(this);
        mRoot.setClipChildren(false);
        mRoot.addView(new FieldView(this), new FrameLayout.LayoutParams(-1, -1));
        mFieldBg = new FieldBox(this);
        FrameLayout.LayoutParams fb = new FrameLayout.LayoutParams(Theme.px(1728), Theme.px(88));
        fb.setMarginStart(Theme.px(Space.MARGIN));
        fb.topMargin = Theme.px(Space.SECTION_GAP_HOME_C);
        mRoot.addView(mFieldBg, fb);
        mMic = new MicView(this);
        FrameLayout.LayoutParams ml = new FrameLayout.LayoutParams(Theme.px(64), Theme.px(64));
        ml.setMarginStart(Theme.px(Space.MARGIN + Space.ITEM_GAP_HOME_DESIGN_HEIGHT));
        ml.topMargin = Theme.px(Space.SECTION_GAP_HOME_D);
        mMic.setOnClickListener(v -> {
            setZone(Z_MIC);
            startVoice(0);
        });
        mMic.setElevation(Theme.pxf(FIELD_Z));
        mRoot.addView(mMic, ml);
        mField = new EditText(this);
        mField.setBackground(null);
        Theme.text(mField, Text.BODY, Theme.P.text1);
        mField.setHintTextColor(Theme.P.text3);
        mField.setHint(R.string.search_hint);
        mField.setSingleLine(true);
        mField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        mField.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        mField.setGravity(Gravity.CENTER_VERTICAL);
        mField.setPadding(0, 0, 0, 0);
        mField.setTextCursorDrawable(R.drawable.cursor);
        mField.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                mRoot.removeCallbacks(mRun);
                mRoot.postDelayed(mRun, DEBOUNCE_MS);
            }
        });
        mField.setOnEditorActionListener((v, id, ev) -> {
            submitQuery();
            return true;
        });
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(Theme.px(1560), Theme.px(88));
        fl.setMarginStart(Theme.px(Space.MARGIN + Space.PAGE_PAD_H_HOME_START));
        fl.topMargin = Theme.px(Space.SECTION_GAP_HOME_C);
        mField.setElevation(Theme.pxf(FIELD_Z));
        mRoot.addView(mField, fl);
        mStatus = new TextView(this);
        Theme.text(mStatus, Text.BODY, Theme.P.text2);
        mStatus.setSingleLine(true);
        mStatus.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(Theme.px(1728), -2);
        sl.setMarginStart(Theme.px(Space.MARGIN + Space.ICON_GAP_HOME_START));
        sl.topMargin = Theme.px(Space.SECTION_GAP_HOME_E);
        mRoot.addView(mStatus, sl);
        FrameLayout results = new FrameLayout(this);
        results.setClipChildren(false);
        mRoot.addView(results, new FrameLayout.LayoutParams(-1, -1));
        mResults = new ResultRows(results, row -> setZone(row + 1));
        String kbLang = TvKeyboard.nativeLayout(this);
        if (kbLang != null) {
            mField.setShowSoftInputOnFocus(false);
            mKb = new TvKeyboard(this, kbLang, this);
            mKb.setVisibility(View.GONE);
            // a sheet at the bottom (it slides up into place), never under the field
            mRoot.addView(mKb, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        }
        setContentView(mRoot);
        showRecent();
    }

    private void showStatus(String s) {
        mStatus.setText(s == null ? "" : s);
    }

    private void setZone(int z) {
        mZone = z;
        mFieldBg.setRing(z == Z_FIELD);
        mFieldBg.setElevation(z == Z_FIELD ? Theme.pxf(Elevation.E10) : Theme.pxf(Elevation.E2));
        mMic.setFocusedState(z == Z_MIC);
        if (z == Z_FIELD) mField.requestFocus();
        else mField.clearFocus();
        mResults.focus(z - 1);
    }

    private void showIme() {
        if (mZone != Z_FIELD) setZone(Z_FIELD);
        mField.requestFocus();
        if (mKb != null) {
            if (mKb.getVisibility() != View.VISIBLE) {
                mKb.reset();
                mKb.setVisibility(View.VISIBLE);
                mKb.setAlpha(0f);
                mKb.setTranslationY(Theme.pxf(40));
                mKb.animate().translationY(0f).alpha(1f).setDuration(Theme.PANEL_MS).setInterpolator(Theme.EMPHASIZED).start();
            }
            return;
        }
        InputMethodManager im = getSystemService(InputMethodManager.class);
        mField.post(() -> im.showSoftInput(mField, 0));
    }

    private void hideIme() {
        if (mKb != null) {
            mKb.animate().cancel();
            mKb.setVisibility(View.GONE);
            return;
        }
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(mField.getWindowToken(), 0);
    }

    private boolean kbShown() {
        return mKb != null && mKb.getVisibility() == View.VISIBLE;
    }

    // ------------------------------------------------------------------ keyboard

    @Override
    public void onKbText(String t) {
        Editable ed = mField.getText();
        int a = Math.max(0, Math.min(mField.getSelectionStart(), mField.getSelectionEnd()));
        int b = Math.max(0, Math.max(mField.getSelectionStart(), mField.getSelectionEnd()));
        if (ed.length() + t.length() > 200) return;
        ed.replace(a, b, t);
        mField.setSelection(Math.min(ed.length(), a + t.length()));
    }

    @Override
    public void onKbBackspace() {
        Editable ed = mField.getText();
        int a = mField.getSelectionStart(), b = mField.getSelectionEnd();
        if (a < 0) a = ed.length();
        if (b < 0) b = a;
        if (a != b) ed.delete(Math.min(a, b), Math.max(a, b));
        else if (a > 0) ed.delete(Character.offsetByCodePoints(ed, a, -1), a);
    }

    @Override
    public void onKbAction() {
        submitQuery();
    }

    private void submitQuery() {
        String q = mField.getText().toString().trim();
        if (!q.isEmpty()) remember(q);
        mRoot.removeCallbacks(mRun);
        runSearch(q);
        hideIme();
        mRoot.postDelayed(() -> {
            if (mResults.size() > 0) setZone(1);
        }, 300);
    }

    // ------------------------------------------------------------------ search

    private void runSearch(String q) {
        mQuery = q.trim();
        if (mQuery.isEmpty()) {
            mSearcher.cancel();
            showRecent();
        } else {
            mSearcher.start(mQuery);
        }
    }

    private void bindResults(String q, List<Card> apps, List<Card> content, List<SearchIn> in, boolean done) {
        mResults.clear();
        Map<TileView, Runnable> row = new LinkedHashMap<>();
        for (Card k : apps) {
            TileView v = new TileView(this, TileView.BANNER);
            v.setTitle(k.title, null);
            load(v, k.image, ImageLoader.KIND_BANNER, k.pkg, k.title);
            row.put(v, () -> open(k));
        }
        mResults.add(getString(R.string.search_apps), null, row);

        content = Relevance.rank(content, k -> k.title, q);
        row = new LinkedHashMap<>();
        for (Card k : content) {
            TileView v = new TileView(this, TileView.REC);
            v.setTitle(k.title, k.appLabel);
            v.setPlaceholder(k.color != 0 ? k.color : Color.ART_PLACEHOLDER);
            String u = k.image != null && ArtUrl.isKeyArt(k.image) ? ArtUrl.landscapeCard(k.image) : k.image;
            load(v, u, ImageLoader.KIND_POSTER, k.pkg, k.title);
            badge(v, k.pkg);
            row.put(v, () -> open(k));
        }
        String from = content.stream().map(k -> k.appLabel).filter(l -> !l.isEmpty()).distinct().limit(3).collect(Collectors.joining(", "));
        mResults.add(getString(R.string.search_from_apps), from, row);

        row = new LinkedHashMap<>();
        for (SearchIn o : in) {
            TileView v = new TileView(this, TileView.INPUT);
            v.setTitle(o.label, o.searches ? q : getString(R.string.search_open_app));
            if (o.icon != null) v.setAppIcon(o.icon);
            row.put(v, () -> {
                remember(q);
                o.open(this, q);
            });
        }
        mResults.add(getString(R.string.search_in), null, row);

        if (done && apps.isEmpty() && content.isEmpty()) showStatus(getString(R.string.search_no_results));
        else if (mVoice == null || !mVoice.active()) showStatus("");
        if (mZone > mResults.size()) mZone = mResults.size() == 0 ? Z_FIELD : 1;
        setZone(mZone);
    }

    private void showRecent() {
        mResults.clear();
        List<String> rec = App.get().prefs().list(Prefs.K_RECENT_SEARCH);
        Map<TileView, Runnable> row = new LinkedHashMap<>();
        for (String s : rec) {
            row.put(tile(s, R.drawable.ic_history), () -> {
                mField.setText(s);
                mField.setSelection(s.length());
                mRoot.removeCallbacks(mRun);
                runSearch(s);
            });
        }
        if (!rec.isEmpty()) row.put(tile(getString(R.string.search_clear), R.drawable.ic_trash), () -> {
            App.get().prefs().putList(Prefs.K_RECENT_SEARCH, new ArrayList<>());
            showRecent();
            setZone(Z_FIELD);
        });
        mResults.add(getString(R.string.search_recent), null, row);
        if (TvKeyboard.needsKeyboardApp(this)) {
            Locale l = Locale.getDefault();
            mResults.add(getString(R.string.kb_title), null,
                    Map.of(tile(getString(R.string.kb_get_app, l.getDisplayLanguage(l)), R.drawable.ic_keyboard), this::openKeyboardApp));
        }
        if (mZone > mResults.size()) mZone = Z_FIELD;
        setZone(mZone);
    }

    private TileView tile(String title, int icon) {
        TileView v = new TileView(this, TileView.INPUT);
        v.setTitle(title, null);
        v.setIcon(getDrawable(icon).mutate());
        return v;
    }

    private void load(TileView t, String uri, int kind, String pkg, String label) {
        if (uri == null || uri.isEmpty()) return;
        App.get().images().load(uri, Theme.px(t.designW()), Theme.px(t.designH()), kind, pkg, label, b -> {
            if (b != null) t.setBitmap(b);
        });
    }

    private void open(Card k) {
        if (!mQuery.isEmpty()) remember(mQuery);
        Launch.open(this, k);
    }

    private void remember(String q) {
        Prefs p = App.get().prefs();
        List<String> l = p.list(Prefs.K_RECENT_SEARCH);
        l.remove(q);
        l.add(0, q.length() > 80 ? q.substring(0, 80) : q);
        while (l.size() > 8) l.remove(l.size() - 1);
        p.putList(Prefs.K_RECENT_SEARCH, l);
    }

    /** The icon of the app a result comes from, on the result's tile. */
    private void badge(TileView v, String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        App.get().images().load("icon:" + pkg, Theme.px(40), Theme.px(40), ImageLoader.KIND_ICON, pkg, null, b -> {
            if (b != null) v.setBadge(b);
        });
    }

    private void openKeyboardApp() {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + KEYBOARD_APP))
                .setPackage(AppSource.PKG_PLAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (getPackageManager().resolveActivity(i, 0) == null) {
            String hint = getString(R.string.kb_no_store);
            showStatus(hint);
            Launch.app(this, FilesLink.PKG, FilesLink.apps(), "files apps (keyboard)");
            return;
        }
        Launch.app(this, AppSource.PKG_PLAY, i, "keyboard app");
    }

    // ------------------------------------------------------------------ voice

    private void startVoice(long downUptime) {
        if (mVoice == null) mVoice = new VoiceInput(this, this);
        mVoiceDown = downUptime;
        hideIme();
        mVoice.start(downUptime);
    }

    /** MIC_UP (main thread): end of push-to-talk; a short tap (under TAP_MS) means keyboard search. */
    void onMicUp(long upUptime) {
        if (mVoice == null || !mVoice.active() || mVoiceDown <= 0 || upUptime < mVoiceDown) return;
        if (upUptime - mVoiceDown < TAP_MS) {
            mVoice.cancel();
            mMic.setListening(false);
            mField.setTextColor(Theme.P.text1);
            showStatus(getString(R.string.voice_hold));
            showIme();
            return;
        }
        mMic.setListening(false);
        showStatus(getString(R.string.voice_thinking));
        mVoice.stop();
    }

    @Override
    public void onListening() {
        mMic.setListening(true);
        showStatus(getString(R.string.voice_listening));
    }

    @Override
    public void onRms(float rmsDb) {
        mMic.setLevel(rmsDb);
    }

    @Override
    public void onPartial(String text) {
        mField.setTextColor(Theme.P.text2);
        mField.setText(text);
        mField.setSelection(text.length());
    }

    @Override
    public void onFinal(String text) {
        mMic.setListening(false);
        mField.setTextColor(Theme.P.text1);
        mField.setText(text);
        mField.setSelection(text.length());
        remember(text);
        showStatus("");
        mRoot.removeCallbacks(mRun);
        runSearch(text);
    }

    @Override
    public void onFailed(boolean remembered) {
        mMic.setListening(false);
        mField.setTextColor(Theme.P.text1);
        showStatus(getString(R.string.voice_unavailable));
        showIme();
    }

    @Override
    public void onPack(boolean question) {
        mMic.setListening(false);
        mField.setTextColor(Theme.P.text1);
        showStatus(getString(R.string.lumen_voice_downloading));
        if (!question) showIme();
    }

    @Override
    public void onEnd() {
        mMic.setListening(false);
        mField.setTextColor(Theme.P.text1);
        showStatus(mField.length() == 0 ? getString(R.string.voice_nothing_heard) : "");
    }

    // ------------------------------------------------------------------ keys

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, typing = kbShown() && mZone == Z_FIELD;
        if (k == KeyEvent.KEYCODE_BACK) {
            if (!down) back(typing);
            return true;
        }
        if (typing && mKb.onKey(k, e)) return true;
        if (Keys.ok(k)) {
            if (!down) ok();
            return true;
        }
        if (!moves(k)) return super.dispatchKeyEvent(e);
        if (down) move(k);
        return true;
    }

    private void back(boolean typing) {
        if (typing) hideIme();
        else if (mZone > Z_FIELD) setZone(Z_FIELD);
        else finish();
    }

    /** The key is an arrow for this screen. In the field left and right move its own cursor, until left is pressed at its start with the mic beside it. */
    private boolean moves(int k) {
        return switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true;
            case KeyEvent.KEYCODE_DPAD_LEFT -> mZone != Z_FIELD || mField.getSelectionStart() == 0 && mVoiceOk;
            case KeyEvent.KEYCODE_DPAD_RIGHT -> mZone != Z_FIELD;
            default -> false;
        };
    }

    private void move(int k) {
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP -> {
                if (mZone > Z_FIELD) setZone(mZone - 1);
            }
            case KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (mZone == Z_MIC) {
                    setZone(Z_FIELD);
                } else if (mZone < mResults.size()) {
                    hideIme();
                    setZone(mZone + 1);
                }
            }
            default -> {
                boolean right = k == KeyEvent.KEYCODE_DPAD_RIGHT;
                if (mZone == Z_FIELD) setZone(Z_MIC);
                else if (mZone == Z_MIC && right) setZone(Z_FIELD);
                else if (mZone >= 1 && mResults.move(mZone - 1, right ? 1 : -1)) setZone(mZone);
            }
        }
    }

    private void ok() {
        if (mZone == Z_MIC) {
            startVoice(0);
        } else if (mZone == Z_FIELD) {
            if (kbShown()) return;
            showIme();
        } else {
            mResults.press(mZone - 1);
        }
    }
}
