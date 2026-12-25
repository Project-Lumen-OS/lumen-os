// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import static com.google.common.truth.Truth.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.menu.ProjectorFeatures.LensSteps;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;

/** The steps of the network API on a zoom lens: what is sent, how long is waited, what is answered, and that it always closes. */
public final class ZoomStepsTest {
    private final List<String> sent = new ArrayList<>();
    private final List<Long> slept = new ArrayList<>();
    private int at = 2, rule;
    private boolean opens = true, up = true;
    private String lost = "";

    private final ZoomIo io = new ZoomIo() {
        private final ZoomScale dial = new ZoomScale(new ZoomScale.Bounds(10, 0, 0), 4, 0, 0, 0);

        private void call(String what) throws IOException {
            sent.add(what);
            if (lost.equals(what)) throw new IOException("lost");
        }

        private Size size() { return new Size(dial, at, at, 0, 0); }

        @Override public int refusal() { return rule; }

        @Override public boolean open(String who) throws Exception {
            call("open");
            return opens;
        }

        @Override public Size size(Size last) { return size(); }

        @Override public Press press(Size last, int dir) throws Exception {
            call(dir > 0 ? "smaller" : "bigger");
            if (dial.move(at, dir) == null) return new Press(Answer.END, last);
            at += dir;
            return new Press(Answer.MOVED, size());
        }

        @Override public int lens() { return at; }

        @Override public boolean close(String who, boolean moved) {
            sent.add(moved ? "close, the lens moved" : "close");
            return true;
        }

        @Override public boolean badReply(Throwable t) { return false; }
    };

    private final CardVendor<ZoomIo> vendor = new CardVendor<ZoomIo>() {
        @Override public boolean ready() { return up; }

        @Override public boolean run(Job<ZoomIo> job) {
            if (!up) return false;
            try {
                job.run(io);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return true;
        }
    };

    private Result zoom(String dir, int steps) { return new ZoomSteps(vendor, slept::add, line -> { }).run(LensSteps.ZOOM, dir, steps); }

    @Test public void stepsAreThePressesOfTheScreen() {
        assertThat(zoom(LensSteps.SMALLER, 2).kind).isEqualTo(ResultKind.DONE);
        assertThat(sent).containsExactly("open", "smaller", "smaller", "close, the lens moved").inOrder();
        assertThat(slept).containsExactly(ZoomSession.GAP_MS);
    }

    @Test public void theEndIsAnAnswerOfItsOwn() {
        at = 0;
        Result r = zoom(LensSteps.BIGGER, 3);
        assertThat(r.kind).isEqualTo(ResultKind.REFUSED);
        assertThat(r.reason).isEqualTo(LensSteps.AT_END);
        assertThat(sent).containsExactly("open", "bigger", "close").inOrder();
        at = 1;
        assertThat(zoom(LensSteps.BIGGER, 3).kind).isEqualTo(ResultKind.DONE);       // it went as far as it could
    }

    @Test public void aLostStepFailsAndStillCloses() {
        lost = "smaller";
        assertThat(zoom(LensSteps.SMALLER, 3).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "smaller", "close").inOrder();
    }

    @Test public void anOpeningThatFailsHalfWayIsClosed() {
        lost = "open";
        assertThat(zoom(LensSteps.SMALLER, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).containsExactly("open", "close").inOrder();
    }

    @Test public void nothingIsSentForARuleOrAWordThatNobodyKnows() {
        rule = 7;
        assertThat(zoom(LensSteps.SMALLER, 1).kind).isEqualTo(ResultKind.FAILED);
        rule = 0;
        assertThat(zoom("in", 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(zoom(null, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(new ZoomSteps(vendor, slept::add, line -> { }).run(LensSteps.FOCUS, LensSteps.NEAR, 1).kind).isEqualTo(ResultKind.FAILED);
        assertThat(sent).isEmpty();
    }

    @Test public void withoutAVendorItFails() {
        up = false;
        assertThat(zoom(LensSteps.SMALLER, 1).kind).isEqualTo(ResultKind.FAILED);
    }

    @Test public void aCallerThatIsStoppedStillCloses() {
        Result r = new ZoomSteps(vendor, ms -> { throw new InterruptedException(); }, line -> { }).run(LensSteps.ZOOM, LensSteps.SMALLER, 2);
        assertThat(Thread.interrupted()).isTrue();
        assertThat(r.kind).isEqualTo(ResultKind.DONE);
        assertThat(sent).containsExactly("open", "smaller", "close, the lens moved").inOrder();
    }
}
