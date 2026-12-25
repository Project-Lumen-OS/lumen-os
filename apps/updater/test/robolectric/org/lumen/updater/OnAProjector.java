// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.io.IOException;

import org.junit.After;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.lumen.testkit.AppProcess;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** A test of the updater on a {@link Projector}: an HB that runs 1.0.10, until the test wants another one. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)      // the server is one of the JDK, which cannot work with it
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class, Projector.Init.class,
        Projector.Update.class, Projector.Image.class, Projector.Certificates.class})
public abstract class OnAProjector {
    Projector p;

    @Before
    public void aProjector() throws IOException {
        AppProcess.threadsRun();                        // of the service, its downloads and the server
        NamedResources.use(R.class);
        p = new Projector(Projector.HB);
    }

    final void another(String model) throws IOException {
        p.close();
        p = new Projector(model);
    }

    @After
    public void ends() { p.close(); }
}
