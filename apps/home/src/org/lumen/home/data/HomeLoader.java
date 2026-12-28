// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import org.lumen.home.FilesLink;

import android.content.Context;
import android.content.res.Resources;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.hdmiports.HdmiPorts;
import org.lumen.home.App;
import org.lumen.home.Prefs;
import org.lumen.home.R;
import org.lumen.home.model.Dock;
import org.lumen.home.model.HomeLayout;
import org.lumen.home.model.ContinueRules;
import org.lumen.home.model.ContinueText;
import org.lumen.home.model.Recommendations;
import org.lumen.home.model.RowPlan;
import org.lumen.home.proj.MirrorReceiver;
import org.lumen.home.tmdb.TmdbArt;
import org.lumen.home.tmdb.Trending;
import org.lumen.home.tvp.ProgramsInitializer;
import org.lumen.system.HomeApp;
import org.lumen.system.HomeChoice;
import org.lumen.system.ProjectorApp;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds {@link HomeData} on the screen's data lane (model/Lanes.LOAD): apps, Watch Next, inputs and the cached TMDB
 * showcase. Local reads only: nothing here waits for a server (the showcase and the key art are fetched on the network
 * lane and stored, then a reload reads them). Each step's time goes to the log line, a slow one is named.
 */
public final class HomeLoader {
    public static final String K_UNHIDDEN_APPS = "unhidden_apps";
    private static final String K_LAST_MODE = "last_launcher_mode";

    private HomeLoader() {}

    /** A step slower than this is named in the log (slow= list), the live measurement script greps for it. */
    static final long SLOW_MS = 700;

    public static HomeData load(Context c, App app) {
        long t0 = SystemClock.uptimeMillis();
        Steps st = new Steps();
        Prefs p = app.prefs();
        HomeData d = new HomeData();
        Resources res = c.getResources();
        AppList apps = AppList.load(c, app);
        trackPackages(c, p, apps.installed);
        st.done("apps");
        HomeLayout lay = app.layout().get();
        d.apps.addAll(apps.shown);
        d.hidden.addAll(apps.hidden);
        dock(d, lay, apps.shown);
        // hidden in Customize Home: the list is not even read
        List<Card> begun = lay.cont ? TvpSource.load(c, apps.labels) : new ArrayList<>();
        st.done("tvp");
        TmdbArt tmdb = app.tmdb();
        List<Card> cont = ContinueRules.pick(begun, ContinueRules.MAX);
        if (tmdb != null) tmdb.apply(cont);
        ContinueText.Words words = words(res);
        for (Card k : cont) {
            k.meta = ContinueText.seasonLine(k.season, k.episode, k.episodeTitle, k.title, words);
            k.left = ContinueText.leftLine(k.wnType, k.durationMs, k.positionMs, words);
            k.desc = ContinueText.description(k.desc, k.episodic, k.episodeTitle, "");
            k.progress = ContinueText.showsProgress(k.wnType, k.durationMs, k.positionMs)
                    ? ContinueText.permille(k.durationMs, k.positionMs) : -1;
            d.cont.add(k);
        }
        st.done("tmdb");
        inputs(c, p, d);
        st.done("inputs");
        d.online = online(c);
        List<List<Card>> from = new ArrayList<>();
        if (lay.showcase && lay.recommend.contains(HomeLayout.POPULAR)) from.add(Trending.load(c));
        Set<String> ask = lay.recommendingApps();
        ask.retainAll(d.apps.stream().map(k -> k.pkg).toList());         // not of an app that is hidden, or kept back in child mode
        from.addAll(TvpSource.recommended(c, ask, apps.labels));
        d.hero.addAll(Recommendations.mix(from));
        st.done("showcase");
        d.plan = RowPlan.of(d.hero.size(), d.cont.size(), d.dock.size());
        Log.i(App.TAG, "home apps=" + d.apps.size() + " dock=" + d.dock.size() + " cont=" + d.cont.size() + " hero=" + d.hero.size()
                + " inputs=" + d.inputs.size() + " online=" + d.online + " calm=" + d.plan.calm
                + " ms=" + (SystemClock.uptimeMillis() - t0) + st.slow());
        return d;
    }

    /** Times of the loader's steps; only the slow ones reach the log. */
    private static final class Steps {
        private long mAt = SystemClock.uptimeMillis();
        private final StringBuilder mSlow = new StringBuilder();

        void done(String name) {
            long now = SystemClock.uptimeMillis();
            if (now - mAt >= SLOW_MS) mSlow.append(mSlow.length() == 0 ? " slow=" : ",").append(name).append(':').append(now - mAt);
            mAt = now;
        }

        String slow() {
            return mSlow.toString();
        }
    }

    /** The top level (model/Dock): the app cards and a card per folder that has a visible app. */
    static void dock(HomeData d, HomeLayout lay, List<Card> shown) {
        Map<String, Card> apps = new LinkedHashMap<>();
        for (Card k : shown) apps.put(k.pkg, k);
        for (String t : Dock.tokens(new ArrayList<>(apps.keySet()), lay)) {
            String fid = HomeLayout.folderId(t);
            if (fid == null) {
                Card k = apps.get(t);
                if (k != null) d.dock.add(k);
                continue;
            }
            HomeLayout.Folder f = lay.folder(fid);
            List<String> in = Dock.members(f, apps.keySet());
            Card k = new Card(Card.FOLDER, t, f.name);
            k.members = String.join("\n", in);
            k.color = TvpSource.placeholder(in.get(0));
            d.dock.add(k);
        }
    }

    public static ContinueText.Words words(Resources r) {
        return new ContinueText.Words() {
            public String seasonEpisode(String s, String e) { return r.getString(R.string.se_line, s, e); }
            public String episode(String e) { return r.getString(R.string.meta_episode, e); }
            public String leftMin(int m) { return r.getString(R.string.left_min, m); }
            public String leftHour(int h) { return r.getString(R.string.left_h, h); }
            public String leftHourMin(int h, int m) { return r.getString(R.string.left_h_min, h, m); }
            public String nextEpisode() { return r.getString(R.string.hero_kind_next); }
            public String newEpisode() { return r.getString(R.string.new_episode); }
        };
    }

    /** HDMI ports with their CEC names, screen mirroring, USB drives ("Входы"). */
    private static void inputs(Context c, Prefs p, HomeData d) {
        Resources r = c.getResources();
        InputNames.moveOnce(c, p);
        for (Card k : InputSource.inputs(c)) {
            // the port's name over the device's or the state's word (the one wording, lumen-hdmiports)
            PortChip.lines(k, state -> HdmiPorts.words(c, state));
            if (k.icon != R.drawable.ic_gamepad) k.icon = R.drawable.ic_hdmi;
            d.inputs.add(k);
        }
        if (MirrorReceiver.offered(c)) {
            Card m = new Card(Card.TILE, "miracast", r.getString(R.string.tile_miracast));
            m.meta = r.getString(R.string.mirror_sub);
            m.intent = "miracast";
            m.icon = R.drawable.ic_cast;
            d.inputs.add(m);
        }
        for (UsbVolumes.Drive v : UsbVolumes.list(c)) {
            Card u = new Card(Card.MORE_APPS, "usb:" + v.name, r.getString(R.string.usb_drive));
            String size = v.bytes > 0 ? r.getString(R.string.size_gb, UsbVolumes.gb(v.bytes)) : "";
            u.meta = v.name.isEmpty() ? size : size.isEmpty() ? v.name : r.getString(R.string.name_size, v.name, size);
            u.intent = FilesLink.FILES + v.path;
            u.icon = R.drawable.ic_usb;
            d.inputs.add(u);
        }
    }

    public static boolean online(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * INITIALIZE_PROGRAMS (kept from 1.x): to every package on the first run and after a switch back from the classic
     * launcher, then to each new package, so apps publish their channels and Watch Next.
     */
    private static void trackPackages(Context c, Prefs p, List<AppSource.Entry> raw) {
        HashSet<String> current = new HashSet<>();
        for (AppSource.Entry a : raw) current.add(a.cn.getPackageName());
        Map<String, String> known = p.map(Prefs.K_KNOWN_PKGS);
        boolean first = !p.bool(Prefs.K_INIT_DONE, false);
        HomeChoice choice = HomeChoice.read(c);
        String mode = choice.word;
        String lastMode = p.str(K_LAST_MODE, "");
        boolean backFromClassic = HomeApp.of(lastMode) == HomeApp.CLASSIC && choice.read && choice.app() != HomeApp.CLASSIC;
        if (mode != null && !mode.equals(lastMode)) p.putStr(K_LAST_MODE, mode);
        ArrayList<String> fresh = new ArrayList<>();
        boolean changed = false;
        long now = System.currentTimeMillis();
        for (String pkg : current) {
            if (!known.containsKey(pkg)) {
                if (!first) fresh.add(pkg);
                known.put(pkg, Long.toString(first ? 0 : now));
                changed = true;
            }
        }
        if (known.keySet().retainAll(current)) changed = true;
        if (changed) p.putMap(Prefs.K_KNOWN_PKGS, known);
        if (first || backFromClassic) {
            int n = ProgramsInitializer.send(c, current);
            p.putBool(Prefs.K_INIT_DONE, true);
            Log.i(App.TAG, "init-programs all receivers=" + n);
        } else if (!fresh.isEmpty()) {
            ProgramsInitializer.send(c, fresh);
        }
    }

    /** The classic Android TV launcher can be chosen only if it is installed (possibly disabled) and the projector app switches to it. */
    public static boolean classicAvailable(Context c) {
        return ProjectorApp.answers(c, ProjectorApp.SET_LAUNCHER) && HomeApp.CLASSIC.installed(c);
    }
}
