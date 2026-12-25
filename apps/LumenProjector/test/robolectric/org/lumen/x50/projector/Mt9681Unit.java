// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Handler;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfModel;
import org.lumen.hal.HashRule;
import org.lumen.menu.Model;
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
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        ReflectionHelpers.<List<?>>getStaticField(Gmpf.class, "AGAIN").clear();
        ReflectionHelpers.setStaticField(Mt9681Game.class, "sWrites", null);
        PictureHolds.use(new PictureHoldStore(app));
        Gmpf shared = ReflectionHelpers.getStaticField(HalThread.class, "G");      // what this client knows of its projector is that of the last one
        ReflectionHelpers.setField(AidlTransport.class, shared, "rule", GmpfModel.ruleOf(code));
        ReflectionHelpers.setField(Gmpf.class, shared, "timingStep", null);
        return GmpfModel.ruleOf(code).hashOn(firmware);
    }

    /** The optional parts of the app of this model, as its recipe takes them. */
    private static ModelPart[] parts(Model model) throws Exception {
        List<ModelPart> out = new ArrayList<>();
        List<String> taken = model.recipe("feature");
        // the first file of a part is its class: src/.../PanTilt*.java, src/.../ZoomPart.java
        Pattern part = Pattern.compile("^(\\S+)\\s+\\S+\\s+\\S*/(\\w+?)(?:Part)?\\*?\\.java");
        for (String line : Model.file("vendors/xgimi/hal/mt9681-aidl.features").split("\n")) {
            Matcher m = part.matcher(line);
            if (!m.find() || !taken.contains(m.group(1))) continue;
            out.add((ModelPart) Class.forName("org.lumen.x50.projector." + m.group(2) + "Part").getDeclaredConstructor().newInstance());
        }
        assertThat(out).hasSize((int) taken.stream().filter(Model.file("vendors/xgimi/hal/mt9681-aidl.features").lines().map(l -> l.split("\\s+")[0]).collect(Collectors.toSet())::contains).count());
        return out.toArray(new ModelPart[0]);
    }

    /** The next test has a unit of its own. */
    public static void stop() {
        ModelMenu.use(Collections.emptyMap());
        Parts.ALL = Parts.X50;
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
    }

    /** What is due on the two threads of the app for the vendor is done: the menu's, and that of the HDMI and the game mode. */
    public static void settle() {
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
