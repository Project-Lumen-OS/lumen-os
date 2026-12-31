// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.RemoteException;

/** The callbacks of the vendor, each registered once for a vendor process. */
public final class EventsGmpf extends Gmpf {
    /** The vendor callback interface of the GmTvManager events (stock com.xgimi.middle.jar IGmTvCallback). */
    static final String TV_CALLBACK = "xgimi.hardware.gmpf.IGmTvCallback";

    /**
     * GmTvManager 1 setGmTvCallback(cb), the stock GmTvManagerWrapper registration: the events go to sink. Once per
     * vendor binder (true when sent now), so calling it again after a vendor restart registers again.
     */
    boolean tvCallbackSet(EventSink sink) throws RemoteException {
        return registerCallback(GmpfCall.SET_GM_TV_CALLBACK, TV_CALLBACK, sink);
    }

    /** The vendor callback interface of the audio events (stock com.xgimi.middle.jar IAudioCallback). */
    static final String AUDIO_CALLBACK = "xgimi.hardware.gmpf.IAudioCallback";

    /**
     * GmAudioManager 1 setAudioCallback(cb), the stock XgimiServices registerAudioEvent (GmAudioManagerWrapper ->
     * GmAudioManagerService.setAudioCallback): the events go to sink (xgimi-audio VendorAudioRelay). Once per vendor
     * binder.
     */
    boolean audioCallbackSet(EventSink sink) throws RemoteException {
        return registerCallback(GmpfCall.SET_AUDIO_CALLBACK, AUDIO_CALLBACK, sink);
    }

    /** The vendor callback interface of the events of its guard over the heat (stock com.xgimi.middle.jar ITemperatureCallback). */
    static final String TEMPERATURE_CALLBACK = "xgimi.hardware.gmpf.ITemperatureCallback";

    /**
     * TemperatureManager 1 setTemperatureCallback(cb), the stock TemperatureManagerWrapper.initCallback: the events go to sink. Once per vendor binder, for the
     * vendor adds each one to its list and has no call that takes one out. It only listens: the guard and its limits stay the vendor's.
     */
    boolean temperatureCallbackSet(EventSink sink) throws RemoteException {
        return registerCallback(GmpfCall.SET_TEMPERATURE_CALLBACK, TEMPERATURE_CALLBACK, sink);
    }

    /** The vendor callback interface of the focus events (stock com.xgimi.middle.jar IProjectorFocusCallback). */
    static final String FOCUS_CALLBACK = "xgimi.hardware.gmpf.IProjectorFocusCallback";

    /**
     * ProjectorFocusManager 1 setFocusCallback(cb), the stock ProjectorFocusManagerWrapper.initCallback: the events go
     * to sink (the wall colour messages 11001). Once per vendor binder, sent right before the first start.
     */
    public boolean focusCallbackSet(EventSink sink) throws RemoteException {
        return registerCallback(GmpfCall.SET_FOCUS_CALLBACK, FOCUS_CALLBACK, sink);
    }
}
