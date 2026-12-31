// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import org.lumen.projector.eye.EyeHal;

/** The clients of the vendor for one thread, one for each subject. What the vendor is asked first and which interfaces are open they share with all others. */
public final class Clients {
    public final EyeHal eye;
    public final GeometryGmpf geometry = new GeometryGmpf();
    public final PictureGmpf picture = new PictureGmpf();
    public final ColorGmpf color = new ColorGmpf();
    public final StereoGmpf stereo = new StereoGmpf();
    public final HdmiGmpf hdmi = new HdmiGmpf();
    public final GameGmpf game = new GameGmpf(geometry, hdmi, color, stereo);
    public final SoundGmpf sound = new SoundGmpf();
    public final PowerGmpf power = new PowerGmpf();
    public final EventsGmpf events = new EventsGmpf();
    public final WallColorGmpf wall = new WallColorGmpf();
    public final UnitGmpf unit = new UnitGmpf();

    public Clients() { this(new EyeGmpf()); }

    /** A test plays the eye protection. */
    public Clients(EyeHal eye) { this.eye = eye; }
}
