// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;

/** A projector that takes every value at once and answers with what it holds. */
class TestProjector implements ProjectorFeatures {
    final Map<FeatureId, String> holds = new TreeMap<>();
    final List<String> sent = new ArrayList<>();
    final Set<FeatureId> implemented = EnumSet.noneOf(FeatureId.class);
    HdrFormat format = HdrFormat.SDR;
    boolean ready = true;
    int reads, input = 1;
    Note refusal, sectionRefusal;
    /** The rows that it keeps closed now. */
    final Set<FeatureId> closed = EnumSet.noneOf(FeatureId.class);
    /** What else it says with every answer: rows it hides or closes, names of its own. */
    Consumer<MenuState.Builder> extra = b -> { };
    /** It takes no value, and says so. */
    boolean refuses;
    /** A read does not come back before the test lets it: {@link #answer}. */
    boolean slow;
    private Consumer<MenuState> late;

    void answer() { late.accept(state()); }

    TestProjector(FeatureId... f) { for (FeatureId x : f) implemented.add(x); }

    MenuState state() {
        MenuState.Builder b = MenuState.builder().hdr(format);
        holds.forEach(b::put);
        extra.accept(b);
        return b.build();
    }

    @Override public Set<FeatureId> implemented() { return implemented; }
    @Override public boolean ready() { return ready; }
    @Override public void read(Consumer<MenuState> cb) {
        reads++;
        if (slow) late = cb; else cb.accept(state());
    }
    @Override public void readInput(Consumer<Integer> cb) { cb.accept(input); }
    @Override public Note blocked(FeatureId f, String value, MenuState now) { return refusal; }
    @Override public Note locked(FeatureId f, MenuState now) { return closed.contains(f) ? Note.of("lumen_m_toast_failed") : null; }
    @Override public Note blockedPage(String section, MenuState now) { return sectionRefusal; }
    @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
        sent.add(f + "=" + value);
        if (refuses) { cb.accept(Result.refused("lumen_m_toast_failed", state())); return; }
        holds.put(f, value);
        cb.accept(Result.done(state()));
    }
    @Override public void run(FeatureId action, Consumer<Result> cb) { sent.add(action.id); cb.accept(Result.done(state())); }
    @Override public boolean open(FeatureId screen, Runnable back) { sent.add("open " + screen); return true; }

    /** Makes {@code features}, the inside of the object, the profile of the app. */
    static void profile(Context app, String features) throws Exception { profile(app, features, ""); }

    /** The same with the model's own order of its pages in {@code sections}, the inside of that object. */
    static void profile(Context app, String features, String sections) throws Exception {
        install(app, "{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {" + features
                + "}, \"sections\": {" + sections + "}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");
    }

    /** Makes {@code profile} the menu.json of the app. */
    static void install(Context app, String profile) throws Exception {
        File assets = File.createTempFile("profile", ".zip", app.getCacheDir());     // the last one added is the one read
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(assets))) {
            z.putNextEntry(new ZipEntry("assets/" + MenuController.PROFILE_ASSET));
            z.write(profile.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        if (app.getAssets().addAssetPath(assets.getPath()) == 0) throw new AssertionError("no profile");
        if (!MenuController.profile(app).ok()) throw new AssertionError(MenuController.profile(app).problems().toString());
    }
}
