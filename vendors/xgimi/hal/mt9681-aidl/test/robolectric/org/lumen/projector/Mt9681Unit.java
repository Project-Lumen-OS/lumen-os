// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Handler;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfModel;
import org.lumen.hal.HashRule;
import org.lumen.menu.Model;
import org.lumen.projector.game.Mt9681Game;
import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.Gmpf;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.hal.VendorEvents;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.panel.LampOffHost;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.picture.PictureHoldStore;
import org.lumen.projector.picture.PictureHolds;
import org.lumen.projector.power.Mt9681LampOff;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** A unit of a model of the MT9681 family, for tests outside of this package: what the app reads at its start, and its threads for the vendor. */
public final class Mt9681Unit {
    private Mt9681Unit() {}

    /** The app starts on {@code model} with a stock {@code firmware}. Its answer: how the vendor names its interfaces there. */
    public static String start(Application app, Model model, String firmware) throws Exception {
        String code = model.menu.model();
        ShadowSystemProperties.override("ro.lumen.device", model.code);
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", code);
        ShadowSystemProperties.override(HashRule.FIRMWARE_PROP, firmware);
        ModelMenu.load(name -> Files.newInputStream(model.asset(name)));
        Parts.ALL = parts(model);
        newProcess();
        ReflectionHelpers.setStaticField(Mt9681Game.class, "sWrites", null);
        PictureHolds.use(new PictureHoldStore(app));
        return GmpfModel.ruleOf(code).hashOn(firmware);
    }

    /** The app has asked no vendor yet, and nobody in it waits for one. */
    public static void newProcess() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        ReflectionHelpers.<List<?>>getStaticField(Gmpf.class, "AGAIN").clear();
        ReflectionHelpers.<List<?>>getStaticField(VendorEvents.class, "CONNECTED").clear();
        ReflectionHelpers.setStaticField(LampOffHost.class, "sLampOff", null);                              // its mark lies in the files of the last one
        ReflectionHelpers.setStaticField(Mt9681LampOff.class, "sSleepMark", null);
        ReflectionHelpers.setStaticField(Mt9681LampOff.class, "sOffAtSleep", false);
        ReflectionHelpers.setStaticField(HalThread.class, "sVendor", new Clients());                       // what its clients know of the projector is that of the last one
    }

    /** The optional parts of the app of this model, as its recipe takes them: the class *Part in the folder of each. */
    private static Mt9681Part[] parts(Model model) throws Exception {
        List<Mt9681Part> out = new ArrayList<>();
        List<String> taken = model.recipe("feature");
        Pattern folder = Pattern.compile("^(\\S+)\\s.*\\ssrc/(org/lumen/projector/parts/\\w+)/\\*\\.java");
        for (String line : Model.file("vendors/xgimi/hal/mt9681-aidl.features").split("\n")) {
            if (line.startsWith("#") || !taken.contains(line.split("\\s+")[0])) continue;
            Matcher m = folder.matcher(line);
            assertWithMessage(line).that(m.find()).isTrue();
            String[] own = Path.of(System.getProperty("lumen.root"), "vendors/xgimi/hal/mt9681-aidl/src", m.group(2)).toFile().list((d, n) -> n.endsWith("Part.java"));
            assertWithMessage(line).that(own).hasLength(1);
            out.add((Mt9681Part) Class.forName(m.group(2).replace('/', '.') + "." + own[0].replace(".java", "")).getDeclaredConstructor().newInstance());
        }
        return out.toArray(new Mt9681Part[0]);
    }

    /** The app of a model that takes none of the optional parts. */
    public static void withoutParts() { Parts.ALL = new Mt9681Part[0]; }

    /** The next test has a unit of its own. */
    public static void stop() {
        ModelMenu.use(Collections.emptyMap());
        Parts.ALL = Parts.X50;
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
    }

    /** What waits on the thread of the vendor is of a process that is gone. */
    public static void nothingWaits() { ReflectionHelpers.<Handler>callStaticMethod(HalThread.class, "h").removeCallbacksAndMessages(null); }

    /** What is due is done on the thread of the marks, and on the two of the app for the vendor: the menu's, and that of the HDMI and the game mode. */
    public static void settle() {
        Handler marks = ReflectionHelpers.getStaticField(Marks.class, "sDisk");
        if (marks != null && marks.getLooper().getThread().isAlive()) shadowOf(marks.getLooper()).idle();
        shadowOf(((Handler) ReflectionHelpers.callStaticMethod(HalThread.class, "h")).getLooper()).idle();
        CountDownLatch done = new CountDownLatch(1);
        MenuHost.halThread().execute(done::countDown);
        try {
            if (!done.await(60, TimeUnit.SECONDS)) throw new AssertionError("the menu's thread hangs");
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
