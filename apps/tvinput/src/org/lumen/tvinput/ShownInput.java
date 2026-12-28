// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.Context;
import android.media.tv.TvInputInfo;

import org.lumen.ui.Newest;

import java.util.function.Consumer;

/**
 * The input that the viewer shows, the HDMI port it plays through, and what was read of that port last. A CEC device has an input of its own
 * (a child) with the picture of its port. The port is read on another thread ({@link PortState#read}): an answer that a newer question or
 * another input has overtaken is not heard. Main thread.
 */
final class ShownInput {
    /** What the banner of the viewer gets: the port, and whether somebody asked for it or only a name has changed. */
    interface Banner {
        void show(PortState.Snapshot port, boolean asked);
    }

    private final Context c;
    private String id;
    /** The input of the port behind {@link #id}, and its number, kept once the framework has named it. */
    private String portFor, portInput;
    private int port = -1;
    private PortState.Snapshot last;
    /** The questions for the state card, for the banner, and at the end of the countdown to the home screen. */
    private final Newest state = new Newest(), banner = new Newest(), gone = new Newest();
    /** Somebody asked for the banner since the last one, so its answer shows it even if a change of the names asked after that. */
    private boolean bannerAsked;

    ShownInput(Context c) { this.c = c; }

    /** Null while there is none. */
    String id() { return id; }

    void set(String input) {
        id = input;
        forget();
    }

    boolean is(String input) { return input != null && input.equals(id); }

    /** Another input, or none: what was asked about the port before is not heard any more. */
    void forget() {
        picture();
        banner.drop();
        bannerAsked = false;
        gone.drop();
    }

    /** The picture is there: how the port looked without one means nothing any more. */
    void picture() {
        last = null;
        state.drop();
    }

    /** The input whose state tells whether a source is there: the port's, also for a CEC device behind it. Null without an input. */
    String portInput() {
        if (id == null) return null;
        if (!id.equals(portFor) || port <= 0) {
            portFor = id;
            portInput = HdmiInputs.stateInputId(c, id);
            port = HdmiInputs.portOf(HdmiInputs.info(c, portInput));
        }
        return portInput;
    }

    /** The input of a CEC device that has left the bus is no more. Its port, where the picture will come, takes its place, and that is true. */
    boolean toPort() {
        String of = portInput();
        if (of == null || of.equals(id) || HdmiInputs.there(c, id) || !HdmiInputs.isOurPortInput(c, of)) return false;
        set(of);
        return true;
    }

    /** The number of the port, -1 while the framework does not name it. */
    int port() { return portInput() == null ? -1 : port; }

    /** {@code info} is this input, or a CEC device on its port. */
    boolean concerns(TvInputInfo info) {
        return info != null && id != null && (info.getId().equals(id) || info.getParentId() != null && info.getParentId().equals(portInput()));
    }

    /** The port as it was shown last, null while there is a picture or nothing was read yet. */
    PortState.Snapshot last() { return last; }

    void readState(Consumer<PortState.Snapshot> to) {
        PortState.read(c, id, state.only(s -> {
            last = s;
            to.accept(s);
        }));
    }

    /** {@code asked}: false when only a name or a device has changed. */
    void readBanner(boolean asked, Banner to) {
        bannerAsked |= asked;
        PortState.read(c, id, banner.only(s -> {
            boolean wanted = bannerAsked;
            bannerAsked = false;
            to.show(s, wanted);
        }));
    }

    /** One more look before the viewer goes, until {@link #stays}. */
    void readGone(Consumer<PortState.Snapshot> to) { PortState.read(c, id, gone.only(to)); }

    void stays() { gone.drop(); }

    String name(PortState.Snapshot s) { return s.portLabel != null ? s.portLabel : HdmiInputs.labelOf(c, id); }
}
