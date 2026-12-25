// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.os.Handler;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

import org.junit.Before;
import org.junit.Test;
import org.lumen.audio.MediaPath;
import org.lumen.audio.PathSwitch;
import org.lumen.projector.audio.AiSoundEngine;
import org.lumen.projector.audio.VendorSoundWatch;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

/** The AI sound of the Z9X and the RS 20 line: which table of the amplifier the vendor is asked for as the user goes from app to app, sleeps and wakes. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class})
public final class HidlAiSoundTest extends GmpfSession {
    private static final int AI = 3, SPORTS = 12;
    private static final String FILM = "63(1)", MUSIC = "63(2)";
    private static final String SPOTIFY = "com.spotify.tv.android", KINO = "ru.kinopoisk.tv", HOME = "com.google.android.tvlauncher";
    private long opened = System.currentTimeMillis() - 60_000;

    @Before public void vendor() {
        ShadowProcess.setPid(4321);
        Vendor.ANSWERS.put("62", AI);
        output(MediaPath.SPEAKER);
        Object[][] fresh = {{"sInstalled", false}, {"sAiMode", false}, {"sScreenOn", true}, {"sLast", null}, {"sConfirmed", false}, {"sConnects", 0}, {"sFgPkg", null},
                {"sFgSince", 0L}, {"sLastEventTs", 0L}, {"sLastSendAt", -10_000L}, {"sBlockedUntil", 0L}, {"sInFlight", false}, {"sLoggedPostpone", null}};
        for (Object[] f : fresh) ReflectionHelpers.setStaticField(AiSoundEngine.class, (String) f[0], f[1]);
        ReflectionHelpers.<Map<?, ?>>getStaticField(AiSoundEngine.class, "sPlayers").clear();
        ReflectionHelpers.<Collection<?>>getStaticField(PathSwitch.class, "CONFIRMED").clear();
        ReflectionHelpers.<Collection<?>>getStaticField(VendorSoundWatch.class, "LISTENERS").clear();
        boot();
        prop("sys.boot_completed", "");                          // else the repeats after a boot come between
        AiSoundEngine.install(app);
        AiSoundEngine.noteMode(AI, "test");
    }

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        startProcess();
        Vendor.calls();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    private static void output(int path) {
        ReflectionHelpers.setStaticField(PathSwitch.class, "sConfirmed", path);
        prop("vender.xgimi.audio.ready", "1");
        Vendor.ANSWERS.put("60", path);
    }

    private void outputConfirmed(int path) {
        output(path);
        for (IntConsumer c : ReflectionHelpers.<Collection<IntConsumer>>getStaticField(PathSwitch.class, "CONFIRMED")) c.accept(path);
    }

    /** {@code ms} go by, also for the thread of the AI sound. */
    private void pass(long ms) {
        Handler engine = ReflectionHelpers.getStaticField(AiSoundEngine.class, "sH");
        for (long t = 0; t < ms; t += 500) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(500));
            shadowOf(engine.getLooper()).idle();
            settle();
        }
    }

    /** The engine compares these times with the clock on the wall, which no test moves: the user opened it a while ago. */
    private void opens(String app) {
        opened += 5_000;
        shadowOf(this.app.getSystemService(UsageStatsManager.class)).addEvent(app, opened, UsageEvents.Event.ACTIVITY_RESUMED);
    }

    /** The tables that were asked for since the last look. */
    private static List<String> tables() {
        List<String> out = new ArrayList<>();
        for (String c : order()) if (c.startsWith("63(")) out.add(c);
        return out;
    }

    @Test public void theSoundFollowsTheAppInFront() {
        opens(SPOTIFY);
        pass(5_000);
        assertThat(tables()).containsExactly(MUSIC);
        opens(HOME);
        pass(30_000);
        assertThat(tables()).isEmpty();                          // the launcher has no sound of its own
        opens(KINO);
        pass(15_000);
        assertThat(tables()).containsExactly(FILM);
    }

    @Test public void aWakeIsOneWrite() {
        opens(SPOTIFY);
        pass(15_000);
        assertThat(tables()).containsExactly(MUSIC);
        AiSoundEngine.onScreenOff();
        pass(300_000);
        assertThat(tables()).isEmpty();                          // nothing goes to a projector that sleeps
        AiSoundEngine.onScreenOn();
        pass(30_000);
        assertThat(tables()).containsExactly(MUSIC);
    }

    @Test public void aWakeOnTheLauncherBringsTheLastOneBack() {
        opens(SPOTIFY);
        pass(15_000);
        opens(HOME);
        pass(5_000);
        AiSoundEngine.onScreenOff();
        pass(60_000);
        tables();
        AiSoundEngine.onScreenOn();
        pass(30_000);
        assertThat(tables()).containsExactly(MUSIC);
    }

    /** The table sits in the amplifier of the projector: a receiver on HDMI is asked for nothing. */
    @Test public void overArcNothingGoesOutUntilTheSpeakerIsBack() {
        opens(SPOTIFY);
        pass(15_000);
        tables();
        outputConfirmed(MediaPath.ARC);
        AiSoundEngine.onScreenOff();
        pass(10_000);
        AiSoundEngine.onScreenOn();
        opens(KINO);
        pass(90_000);
        assertThat(tables()).isEmpty();
        outputConfirmed(MediaPath.SPEAKER);
        pass(5_000);
        assertThat(tables()).containsExactly(FILM);
    }

    @Test public void whatTheVendorRestoredIsWrittenOverOnce() {
        opens(SPOTIFY);
        pass(15_000);
        tables();
        for (VendorSoundWatch.Listener l : ReflectionHelpers.<Collection<VendorSoundWatch.Listener>>getStaticField(VendorSoundWatch.class, "LISTENERS")) {
            l.onVendorSoundWrite("vendor sound write");
        }
        pass(20_000);
        assertThat(tables()).containsExactly(MUSIC);
    }

    /** Another sound mode, chosen past our menu: the vendor is asked first, and the engine stops. */
    @Test public void anotherSoundModeEndsIt() {
        opens(SPOTIFY);
        pass(15_000);
        tables();
        Vendor.ANSWERS.put("62", SPORTS);
        opens(KINO);
        pass(30_000);
        assertThat(tables()).isEmpty();
        Vendor.ANSWERS.put("62", AI);
        pass(120_000);
        assertThat(tables()).isEmpty();
        AiSoundEngine.noteMode(AI, "user");
        pass(20_000);
        assertThat(tables()).containsExactly(FILM);
    }
}
