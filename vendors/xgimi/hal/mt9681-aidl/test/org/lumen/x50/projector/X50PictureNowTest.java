// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.testkit.Check;

import java.util.HashSet;

/** The one name of the picture mode on the MT9681 models (X50PictureNow, X50CustomRows). */
public final class X50PictureNowTest {
    private static final Check CHECK = new Check("X50PictureNowTest");

    private static void ok(String what, boolean cond) { CHECK.ok(what, cond); }

    /** A vendor with user picture modes over the rig's fake: a new one gets the id 61, a base reads as colour accuracy. */
    static Hal withUserModes(Hal h) {
        ProjectorTest.Fake f = (ProjectorTest.Fake) h;
        return (Hal) java.lang.reflect.Proxy.newProxyInstance(Hal.class.getClassLoader(), new Class<?>[] {Hal.class, CustomPictureHal.class},
                (px, m, args) -> {
                    if (m.getDeclaringClass() != CustomPictureHal.class) {
                        try {
                            return m.invoke(h, args);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    }
                    f.log.add(m.getName());
                    switch (m.getName()) {
                        case "customCreate": return 61;
                        case "customSelect": f.picMode = (Integer) args[0]; return m.getReturnType() == boolean.class ? (Object) true : null;
                        case "customBase": return 29;
                        case "customDelete": return 1;
                        default: return m.getReturnType() == boolean.class ? (Object) true : m.getReturnType() == int.class ? (Object) 0 : null;
                    }
                });
    }

    /**
     * What the picture mode row and the signal card name: the modes of the model, a mode of the user only when the stock
     * list has it, HDR Vivid (in no list of this family), the game picture on HDMI, and Other for everything else.
     */
    public static void main(String[] a) throws Exception {
        FamilyModels.tables();
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig("G0111", new Rs30RowsTest.FakePicture(), new ProPictureTest.FakePro(),
                new ColorTest.FakeColor(), "", X50PictureNowTest::withUserModes);
        ok("the unit offers user modes", r.f.implemented().contains(FeatureId.PICTURE_CUSTOM_NEW));
        Object[][] names = {{10, "ai"}, {16, "ai"}, {29, "color_accuracy"}, {26, "hdr_vivid"}, {31, "other"}, {61, "other"}};
        for (Object[] n : names) {
            r.hal.picMode = (Integer) n[0];
            MenuState s = r.read();
            ok("vendor mode " + n[0] + " reads " + n[1] + " (" + s.get(FeatureId.PICTURE_MODE) + ")", n[1].equals(s.get(FeatureId.PICTURE_MODE)));
            ok("vendor mode " + n[0] + ": no base outside a user mode", !s.has(FeatureId.PICTURE_CUSTOM_BASE));
        }
        r.clear();
        ok("a user mode that the list does not have is not sent", r.set(FeatureId.PICTURE_MODE, "custom_61").kind == ResultKind.FAILED
                && !r.hal.log.contains("customSelect"));
        r.hal.picMode = 29;
        Result made = r.run(FeatureId.PICTURE_CUSTOM_NEW);
        ok("a new user mode is named before the list has it", made.kind == ResultKind.DONE && r.host.log.contains("made 61")
                && "custom_61".equals(made.after.get(FeatureId.PICTURE_MODE))
                && "color_accuracy".equals(made.after.get(FeatureId.PICTURE_CUSTOM_BASE)));
        // the reading without a read pass (signal card, menu over the eye cover) says the same
        ColorTest.FakeColor c = new ColorTest.FakeColor();
        ModelMenu mm = ModelMenu.of("G0111");
        r.hdmi.source = 2;
        r.hdmi.prop = new int[] {0, 0, 1};
        PictureNow now = X50PictureNow.read(r.hal, r.hdmi, c, mm, r.host.users);
        ok("card: the game on HDMI is Game, the user's mode kept beside it", now.kind == PictureNow.Kind.GAME && now.raw == 61);
        r.hdmi.source = 0;
        ok("card: Home after the game names the user's mode", "custom_61".equals(X50PictureNow.read(r.hal, r.hdmi, c, mm, r.host.users).token));
        c.hdrType = 2;
        c.dvMode = 1;
        ok("card: Dolby Vision names its own mode", "dv_dark".equals(X50PictureNow.read(r.hal, r.hdmi, c, mm, r.host.users).token));
        ok("card: a model without Dolby Vision modes does not ask", "other".equals(X50PictureNow.read(r.hal, r.hdmi, c, ModelMenu.of("G0109"), new HashSet<>()).token));
        CHECK.done();
    }
}
