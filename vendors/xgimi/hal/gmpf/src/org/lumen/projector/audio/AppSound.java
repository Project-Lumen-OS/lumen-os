// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.audio;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.media.AudioAttributes;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.util.Log;

import org.lumen.projector.hal.SoundEffect;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Which of the vendor's sounds fits an app: a film, music, sports, karaoke, or none of them, then the sound stays as it is. */
final class AppSound {
    private static final String TAG = "LumenAiSound";
    static final String PKG_AIRPLAY = "org.lumen.airplay";
    private static final String PKG_MEDIASHELL = "com.google.android.apps.mediashell";

    /** Curated lists (category_map.json; stock auto_effect_pkg.json apps included). */
    private static final Set<String> MUSIC = set(
            "com.spotify.tv.android", "ru.yandex.music", "com.yandex.tv.music", "com.google.android.youtube.tvmusic",
            "deezer.android.tv", "com.zvooq.openplay", "com.vkontakte.android", "com.apple.android.music",
            "com.aspiro.tidal", "tunein.player", "com.hifimusic.xgimi", "com.kanjian.radio.tv", "fm.wawa.tv",
            "com.iptv.lxyy", "com.rainbowex", "cn.kuwo.music.tv", "com.kugou.android.tv", "tv.icntv.migu",
            "hk.reco.qqmusic", "com.tencent.qqmusictv", "com.xgimi.doubanfm");
    private static final Set<String> VIDEO = set(
            "ru.kinopoisk.tv", "com.google.android.youtube.tv", "com.teamsmart.videomanager.tv",
            "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv", "top.rootu.lampa", "org.videolan.vlc",
            "org.xbmc.kodi", "com.mxtech.videoplayer.ad", "is.xyz.mpv", "tv.twitch.android.app", "ru.ivi.client",
            "ru.okko.tv", "ru.more.play", "ru.rt.video.app.tv", "ru.mts.mtstv", "ru.start.androidmobile",
            "com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.disney.disneyplus", "com.plexapp.android",
            "org.jellyfin.androidtv", "com.xgimi.xhplayer", "com.gitvjimi.video", "com.xiaodianshi.tv.yst",
            "com.ktcp.tvvideo", "com.vcinema.client.tv", "cn.cibntv.ott_4k", "net.cibntv.ott.sk",
            "com.xgimi.gimiplayer", "net.myvst.v2", "com.hunantv.license", "com.cibn.tv",
            "com.bestv.ott.baseservices", "com.newtv.cboxtv", "com.huanxi.tv", "tv.fun.orange",
            "com.sohuott.tv.vod", "com.utv.android", "com.baofeng.tv", "com.moretv.android",
            "com.pptv.androidxl", "com.iptv.liyuanhang_ott", "tv.fun.foods", "cn.beevideo");
    private static final Set<String> KTV = set(
            "com.changba.sd", "com.tencent.karaoketv", "com.iflytek.aichang.tv", "cn.kuwo.sing.tv", "com.baosheng.ktv");
    private static final Set<String> SPORTS = set("com.pptv.tvsports", "com.dazn", "ru.matchtv.android");
    /** Foreground = KEEP (no request): launcher, settings, HDMI input, our apps. */
    private static final Set<String> KEEP = set(
            "com.google.android.tvlauncher", "com.google.android.apps.tv.launcherx", "com.android.tv.settings",
            "com.google.android.tungsten.setupwraith", "org.lumen.tvinput", "org.lumen.btpair", "com.android.vending");
    /** Not a foreground change at all (overlays / dialogs over the app the user watches). */
    static final Set<String> TRANSIENT = set(
            "com.android.systemui", "org.lumen.projector", "com.google.android.katniss",
            "com.android.inputmethod.leanback", "com.google.android.inputmethod.latin", "android",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller");

    private final Context app;
    private final PlayingApps players;

    AppSound(Context app, PlayingApps players) { this.app = app; this.players = players; }

    /** MOVIE / MUSIC / SPORTS / KARAOKE, or null = keep the current sub-mode. */
    SoundEffect of(String pkg) {
        if (pkg == null || KEEP.contains(pkg)) return null;
        if (PKG_AIRPLAY.equals(pkg)) return airplay();
        if (PKG_MEDIASHELL.equals(pkg)) return ofPlayers(pkg);
        if (SPORTS.contains(pkg)) return SoundEffect.SPORTS;
        if (VIDEO.contains(pkg)) return SoundEffect.MOVIE;
        if (MUSIC.contains(pkg)) return SoundEffect.MUSIC;
        if (KTV.contains(pkg)) return SoundEffect.KARAOKE;
        try {
            ApplicationInfo ai = app.getPackageManager().getApplicationInfo(pkg, 0);
            if (ai.category == ApplicationInfo.CATEGORY_AUDIO) return SoundEffect.MUSIC;
            if (ai.category == ApplicationInfo.CATEGORY_VIDEO) return SoundEffect.MOVIE;
        } catch (Throwable t) {
            Log.d(TAG, "category of " + pkg + ": " + t);
        }
        return null;                                                          // games, tools, unknown: keep
    }

    /**
     * org.lumen.airplay: its MediaSession is active with skip actions for AirPlay audio (music,
     * podcasts) and with fast-forward / rewind for AirPlay video; mirroring has no active session.
     * Its players always say CONTENT_TYPE_MOVIE, so they cannot tell music apart.
     */
    private SoundEffect airplay() {
        try {
            MediaSessionManager msm = app.getSystemService(MediaSessionManager.class);
            if (msm != null) {
                for (MediaController mc : msm.getActiveSessions(null)) {
                    if (!PKG_AIRPLAY.equals(mc.getPackageName())) continue;
                    return music(mc.getPlaybackState()) ? SoundEffect.MUSIC : SoundEffect.MOVIE;
                }
            }
        } catch (Throwable t) {
            Log.d(TAG, "airplay session: " + t);
        }
        return SoundEffect.MOVIE;                                  // mirroring / unknown
    }

    /**
     * Category of a PLAYING (or buffering) org.lumen.airplay media session, else null. Used when the
     * foreground app is KEEP / unknown: with MUSIC_SCREEN off LumenAirPlay plays audio without bringing
     * its screen to the front.
     */
    SoundEffect airplayPlaying() {
        try {
            MediaSessionManager msm = app.getSystemService(MediaSessionManager.class);
            if (msm == null) return null;
            for (MediaController mc : msm.getActiveSessions(null)) {
                if (!PKG_AIRPLAY.equals(mc.getPackageName())) continue;
                PlaybackState st = mc.getPlaybackState();
                if (st == null) continue;
                int s = st.getState();
                if (s != PlaybackState.STATE_PLAYING && s != PlaybackState.STATE_BUFFERING) continue;
                return music(st) ? SoundEffect.MUSIC : SoundEffect.MOVIE;
            }
        } catch (Throwable t) {
            Log.d(TAG, "airplay session (background): " + t);
        }
        return null;
    }

    /** Content type of the playing media players of {@code pkg}: MUSIC / MOVIE, else keep. */
    private SoundEffect ofPlayers(String pkg) {
        if (players.plays(pkg, AudioAttributes.CONTENT_TYPE_MOVIE)) return SoundEffect.MOVIE;
        return players.plays(pkg, AudioAttributes.CONTENT_TYPE_MUSIC) ? SoundEffect.MUSIC : null;
    }

    /** An active AirPlay session for music: it has the skip actions, a video has fast-forward and rewind. */
    private static boolean music(PlaybackState st) {
        long a = st == null ? 0 : st.getActions();
        return (a & PlaybackState.ACTION_SKIP_TO_NEXT) != 0 && (a & PlaybackState.ACTION_FAST_FORWARD) == 0;
    }

    private static Set<String> set(String... s) { return new HashSet<>(Arrays.asList(s)); }
}
