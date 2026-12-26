// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.net.ConnectivityManager;
import android.net.NetworkInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * The user is always offered the newest version, whatever is published while the updater looks, loads or waits, and
 * whatever a cache or a broken line answers. The projector runs a beta, so it reads the releases and the betas.
 */
public final class NewestTest extends OnAProjector {
    @Before
    public void aBetaRuns() {
        p.runs("1.1.0-beta2");
        publish("1.0.10");
        publish("1.1.0-beta2");
        Newest.pairPauseMs = 5;
    }

    /** Every read went past every cache on the way. */
    @After
    public void neverFromACache() {
        assertThat(p.github.cacheable).isEmpty();
        assertThat(new HashSet<>(p.github.fresh)).hasSize(p.github.fresh.size());
    }

    private static String file(String version) { return VersionScheme.prerelease(version) ? Projector.BETA : Projector.STABLE; }

    private FakeGitHub.Release publish(String version) { return p.github.release("hb", file(version), version, null).publish(); }

    private CheckResult look() { return Checker.check(p.app); }

    private String offered() {
        UpdateManifest m = Newest.saved(p.store());
        return m == null ? "nothing" : m.version;
    }

    private void load() {
        p.ask(UpdateService.ACTION_DOWNLOAD, false);
        p.until("the end of the service", p::idle);
    }

    private static Set<String> filesOf(String version) {
        String zip = "lumen-" + version + "-full.zip";
        return new TreeSet<>(Set.of(zip, zip + ".metadata"));
    }

    private void check(String version, UpdateState s) {
        assertThat(offered()).isEqualTo(version);
        assertThat(p.store().state()).isEqualTo(s);
        assertThat(p.files()).isEqualTo(s == UpdateState.DOWNLOADED ? filesOf(version) : Set.of());
    }

    @Test
    public void whatRunsIsNoUpdate() {
        assertThat(look().outcome).isEqualTo(CheckOutcome.UP_TO_DATE);
        check("nothing", UpdateState.IDLE);
        assertWithMessage("the switch for betas can be shown").that(p.store().betaPublished()).isTrue();
        publish("1.1.0-beta3");
        assertThat(look().outcome).isEqualTo(CheckOutcome.OFFER);
        check("1.1.0-beta3", UpdateState.AVAILABLE);
    }

    @Test
    public void aNewerVersionDuringTheDownload() {
        publish("1.1.0-beta3");
        look();
        AtomicBoolean came = new AtomicBoolean();
        Set<UpdateState> meanwhile = new ConcurrentSkipListSet<>();
        p.github.onRead = () -> {
            if (came.get()) meanwhile.add(p.store().state());
            else if (p.github.asked.contains("lumen-1.1.0-beta3-full.zip") && came.compareAndSet(false, true)) publish("1.1.0-beta4");
        };
        load();
        check("1.1.0-beta4", UpdateState.DOWNLOADED);
        assertWithMessage("the screen shows a download all the time").that(meanwhile).containsExactly(UpdateState.DOWNLOADING);
    }

    /** It came in the moment in which the older one was complete. */
    @Test
    public void aNewerVersionAsTheDownloadEnds() {
        publish("1.1.0-beta3");
        look();
        List<String> loaded = new ArrayList<>();
        assertThat(Newest.downloadNewest(p.store(), pkg -> {
            loaded.add(offered());
            p.store().setState(UpdateState.DOWNLOADING);
            if (loaded.size() == 1) {
                publish("1.1.0-beta4");
                look();
            }
            return true;
        })).isTrue();
        assertThat(loaded).containsExactly("1.1.0-beta3", "1.1.0-beta4").inOrder();
        assertThat(p.store().state()).isEqualTo(UpdateState.DOWNLOADED);
    }

    @Test
    public void aNewerVersionAfterTheDownload() {
        publish("1.1.0-beta3");
        look();
        load();
        check("1.1.0-beta3", UpdateState.DOWNLOADED);
        publish("1.1.0-beta4");
        look();
        check("1.1.0-beta4", UpdateState.AVAILABLE);
    }

    @Test
    public void withoutANetworkWhatIsLoadedStays() {
        publish("1.1.0-beta3");
        look();
        load();
        publish("1.1.0-beta4");
        p.github.offline = true;
        assertThat(look().outcome).isEqualTo(CheckOutcome.ERROR);
        check("1.1.0-beta3", UpdateState.DOWNLOADED);
        p.github.offline = false;
        look();
        check("1.1.0-beta4", UpdateState.AVAILABLE);
    }

    /** The line was gone for a while during a download. Before it goes on the updater looks whether it still loads the newest. */
    @Test
    public void aBreakOfTheLineDuringTheDownload() {
        ConnectivityManager net = p.app.getSystemService(ConnectivityManager.class);
        NetworkInfo line = net.getActiveNetworkInfo();
        publish("1.1.0-beta3");
        look();
        p.github.onRead = () -> {
            if (!p.github.asked.contains("lumen-1.1.0-beta3-full.zip") || p.github.offline) return;
            p.github.offline = true;
            shadowOf(net).setActiveNetworkInfo(null);
        };
        p.ask(UpdateService.ACTION_DOWNLOAD, false);
        p.until("the break", () -> p.github.offline);
        p.github.onRead = () -> { };
        publish("1.1.0-beta4");
        Projector.pass(300);
        assertThat(p.store().state()).isEqualTo(UpdateState.DOWNLOADING);
        p.github.offline = false;
        shadowOf(net).setActiveNetworkInfo(line);
        p.until("the end of the service", p::idle);
        check("1.1.0-beta4", UpdateState.DOWNLOADED);
    }

    /** A cache still has the manifest of last week, with its good signature. */
    @Test
    public void anOldAnswerTakesNothingAway() {
        FakeGitHub.Release old = publish("1.1.0-beta3");
        publish("1.1.0-beta4");
        look();
        load();
        byte[] json = old.json().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        p.github.answerFirst(Projector.BETA, json, 1);
        p.github.answerFirst(Projector.BETA + ".sig", FakeGitHub.sign(json), 1);
        assertThat(look().kept).isTrue();
        check("1.1.0-beta4", UpdateState.DOWNLOADED);
        look();
        check("1.1.0-beta4", UpdateState.DOWNLOADED);
    }

    /** A release goes up file by file: for a moment the manifest is new and its signature is still the old one. */
    @Test
    public void aReleaseThatIsStillGoingUp() {
        publish("1.1.0-beta3");
        byte[] before = p.github.get(Projector.BETA + ".sig");
        publish("1.1.0-beta4");
        p.github.answerFirst(Projector.BETA + ".sig", before, 1);
        look();
        check("1.1.0-beta4", UpdateState.AVAILABLE);
        // and for a moment a file is not there at all
        byte[] beta = p.github.get(Projector.BETA), stable = p.github.get(Projector.STABLE);
        p.github.remove(Projector.BETA);
        assertThat(look().kept).isTrue();
        check("1.1.0-beta4", UpdateState.AVAILABLE);
        p.github.remove(Projector.STABLE);
        assertThat(look().outcome).isEqualTo(CheckOutcome.UP_TO_DATE);
        check("1.1.0-beta4", UpdateState.AVAILABLE);
        p.github.put(Projector.BETA, beta);
        p.github.put(Projector.STABLE, stable);
    }

    @Test
    public void whatHasBeenInstalledIsNotOfferedAgain() {
        FakeGitHub.Release old = publish("1.1.0-beta3");
        publish("1.1.0-beta4");
        p.runs("1.1.0-beta4");
        assertThat(look().outcome).isEqualTo(CheckOutcome.UP_TO_DATE);
        old.publish();
        assertThat(look().outcome).isEqualTo(CheckOutcome.UP_TO_DATE);
        check("nothing", UpdateState.IDLE);
    }

    @Test
    public void theReleaseAfterItsBetas() {
        publish("1.1.0-beta10");
        publish("1.1.0");
        look();
        check("1.1.0", UpdateState.AVAILABLE);
        // the releases go back to the one before: that is no update
        publish("1.0.10");
        assertThat(look().kept).isTrue();
        check("1.1.0", UpdateState.AVAILABLE);
    }

    @Test
    public void withoutBetasTheirOfferGoes() {
        publish("1.1.0-beta3");
        look();
        check("1.1.0-beta3", UpdateState.AVAILABLE);
        p.store().setBeta(false);
        assertThat(look().outcome).isEqualTo(CheckOutcome.UP_TO_DATE);
        check("nothing", UpdateState.IDLE);
    }

    /** Beta 3 was loaded, and then somebody installed a newer version from a computer. */
    @Test
    public void whatIsOlderThanTheSystemIsNeverInstalled() {
        for (String way : new String[] {"the start of the projector", UpdateService.ACTION_DOWNLOAD, UpdateService.ACTION_INSTALL}) {
            p.runs("1.1.0-beta2");
            publish("1.1.0-beta3");
            look();
            load();
            p.store().setConfirmedSha(FakeGitHub.sha(p.github.get("lumen-1.1.0-beta3-full.zip")));
            p.runs("1.1.0-beta5");
            if (way.startsWith("the")) {
                BootReceiver.evaluate(p.app);
            } else {
                p.ask(way, true);
                p.until("the end of the service", p::idle);
            }
            check("nothing", UpdateState.IDLE);
            assertWithMessage(way).that(p.engine).isEmpty();
        }
    }

    @Test
    public void nobodyLooksWhileAnInstallRunsOrWaits() {
        publish("1.1.0-beta3");
        look();
        int asked = p.github.asked.size();
        for (UpdateState s : new UpdateState[] {UpdateState.INSTALLING, UpdateState.READY}) {
            p.store().setState(s);
            assertThat(look().outcome).isEqualTo(CheckOutcome.BUSY);
            assertThat(p.store().state()).isEqualTo(s);
        }
        assertThat(p.github.asked).hasSize(asked);
    }

    /** The servers take their time, and meanwhile the download ends, or the user says Pause or Cancel: the answer does not bring back what was before. */
    @Test
    public void theAnswerMeetsWhatHasHappenedSince() {
        publish("1.1.0-beta3");
        look();
        for (boolean online : new boolean[] {true, false}) {
            for (UpdateState since : new UpdateState[] {UpdateState.DOWNLOADED, UpdateState.PAUSED, UpdateState.AVAILABLE}) {
                p.github.offline = false;
                p.store().setState(UpdateState.DOWNLOADING);
                p.github.onRead = () -> {
                    p.store().setState(since);
                    p.github.offline = !online;
                };
                look();
                assertWithMessage("online " + online).that(p.store().state()).isEqualTo(since);
            }
        }
        p.github.offline = false;
        // an install has begun: a newer version does not take its files away
        publish("1.1.0-beta4");
        p.store().setState(UpdateState.DOWNLOADED);
        p.github.onRead = () -> p.store().setState(UpdateState.INSTALLING);
        assertThat(look().outcome).isEqualTo(CheckOutcome.BUSY);
        assertThat(offered()).isEqualTo("1.1.0-beta3");
        assertThat(p.store().state()).isEqualTo(UpdateState.INSTALLING);
        p.store().setState(UpdateState.AVAILABLE);
    }

    // ------------------------------------------------------------------ the rules alone
    @Test
    public void whenADownloadLooksAgain() {
        Newest.Recheck t = new Newest.Recheck(0);
        assertWithMessage("without a network").that(t.due(0, false)).isFalse();
        assertWithMessage("as it starts").that(t.due(1, true)).isTrue();
        assertWithMessage("right after").that(t.due(2, true)).isFalse();
        t.offline();
        assertWithMessage("during the break").that(t.due(3, false)).isFalse();
        assertWithMessage("after the break").that(t.due(4, true)).isTrue();
        assertWithMessage("once").that(t.due(5, true)).isFalse();
        long next = 4 + 20 * 60 * 1000L;
        assertWithMessage("before 20 minutes").that(t.due(next - 1, true)).isFalse();
        assertWithMessage("every 20 minutes").that(t.due(next, true)).isTrue();
        assertWithMessage("not twice").that(t.due(next + 1, true)).isFalse();
    }

    @Test
    public void oneYesForOnePackage() {
        String a = "ab".repeat(32), b = "cd".repeat(32);
        assertThat(Newest.confirmed(a, a)).isTrue();
        assertThat(Newest.confirmed(a.toUpperCase(java.util.Locale.ROOT), a)).isTrue();
        assertThat(Newest.confirmed(a, b)).isFalse();
        for (String none : new String[] {"", null}) {
            assertThat(Newest.confirmed(none, a)).isFalse();
            assertThat(Newest.confirmed(none, "")).isFalse();
        }
        assertThat(Newest.confirmed(a, null)).isFalse();
    }

    @Test
    public void anAddressThatNoCacheKnows() {
        assertThat(Http.fresh("https://example.org/x.json")).matches("https://example\\.org/x\\.json\\?lumen_nc=[0-9a-f]+");
        assertThat(Http.fresh("https://example.org/x.json?a=1#f")).matches("https://example\\.org/x\\.json\\?a=1&lumen_nc=[0-9a-f]+");
        assertThat(Http.fresh("https://example.org/x")).isNotEqualTo(Http.fresh("https://example.org/x"));
    }
}
