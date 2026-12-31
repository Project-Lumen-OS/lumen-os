// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.aipq.FormatIris;
import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.HdmiGmpf;
import org.lumen.projector.hal.StereoGmpf;
import org.lumen.projector.model.StockLight;
import org.lumen.projector.panel.MenuTokens;
import org.lumen.projector.source.HdmiSequences;

/** The iris of an MT9681 projector for the option Separate iris for SDR and HDR ({@link FormatIris}), over the calls of its row. HAL thread. */
public class UnitIris implements FormatIris.Iris {
    private final PictureHal picture;
    private final StereoGmpf threeD;
    private final HdmiGmpf hdmi;
    private final String bootModel;

    public UnitIris(PictureHal picture, StereoGmpf threeD, HdmiGmpf hdmi, String bootModel) {
        this.picture = picture;
        this.threeD = threeD;
        this.hdmi = hdmi;
        this.bootModel = bootModel;
    }

    @Override public int hdrType() throws Exception { return picture.hdrType(); }

    @Override public int stop() throws Exception { return picture.irisLevel(); }

    @Override public int send(int stop) throws Exception { return PictureChecks.irisSend(picture, stop, bootModel); }

    @Override public boolean known(int stop) {
        StockLight light = StockLight.of(bootModel);
        String word = MenuTokens.IRIS.word(stop);
        return light != null && word != null && light.irisTokens().contains(word);
    }

    /**
     * The game picture of the vendor, a picture mode in which it takes only f/2.0, a game mode that runs, and 3D. The vendor has an event for every
     * new picture mode. For the end of 3D it has none, so whoever reads the 3D calls {@link IrisLooks#free}.
     */
    @Override public boolean held(int stop) throws Exception {
        int mode = picture.pictureMode();
        StockLight light = StockLight.of(bootModel);
        return mode == HdmiSequences.GAME_PICTURE_MODE || light != null && light.irisOnlyF2(mode) && stop != PicturePageSequences.IRIS_F2
                || HdmiSequences.gameHere(hdmi) || PictureHoldTable.has3d() && threeD.format3d() != StereoGmpf.FORMAT_OFF;
    }

    @Override public boolean closed() throws Exception { return PicturePageSequences.irisLock(picture.pictureMode(), StockLight.of(bootModel)) != null; }
}
