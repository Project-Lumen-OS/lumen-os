// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.app.Application;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Model;
import org.lumen.menu.ProjectionSetup;
import org.lumen.projector.R;
import org.lumen.testkit.AppTexts;
import org.lumen.testkit.NamedResources;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * A text for everything that the profile of a model names. An option without one stands in the list as "Other", a header as its bare id, and
 * two options with one text cannot be told apart.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = NamedResources.class)
public final class MenuLabelsTest {
    /** The menu's own texts, and those of others that it says as well. */
    private static final File[] RES = Stream.of("lumen-menu", "lumen-common-strings", "lumen-parental")
            .map(module -> new File(System.getProperty("lumen.root"), "apps/core/" + module + "/res")).toArray(File[]::new);

    private Application app;

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
    }

    @Test
    public void everyRowHasATitle() {
        for (Model x : Model.all()) {
            for (FeatureId f : x.menu.features()) {
                if (f == FeatureId.PICTURE_PQ) for (String item : x.menu.items(f)) assertWithMessage(x + " " + item).that(MenuLabels.pq(item)).isNotEqualTo(0);
                else if (f.kind != FeatureKind.TILE && f != FeatureId.LAMP) assertWithMessage(x + " " + f).that(MenuLabels.title(f)).isNotEqualTo(0);
            }
        }
    }

    @Test
    public void everyOptionHasATextOfItsOwnInEveryLanguage() throws Exception {
        List<String> same = new ArrayList<>();
        for (String language : AppTexts.languages(RES[0], "lumen_strings_menu.xml")) {
            NamedResources.texts(AppTexts.shown(language, RES));
            String other = app.getString(R.string.lumen_other);
            for (Model x : Model.all()) {
                ValueText words = new ValueText(app, x.menu);
                for (FeatureId f : x.menu.features()) {
                    Map<String, String> said = new HashMap<>();
                    for (String option : x.menu.options(f)) {
                        String text = words.option(f, option, null).toString(), twin = said.put(text, option);
                        if (text.equals(other)) same.add(language + " " + f + ": " + option + " has no text");
                        if (twin != null) same.add(language + " " + f + ": " + twin + " and " + option + " both say " + text);
                    }
                }
            }
        }
        assertThat(new TreeSet<>(same)).isEmpty();
    }

    @Test
    public void everyPageAndGroupHasItsTitle() {
        for (Model x : Model.all()) {
            for (String section : x.spec.sections.keySet()) assertWithMessage(x + " " + section).that(MenuLabels.section(section)).isNotEqualTo(0);
            for (String category : x.spec.allSettings) {
                assertWithMessage(x + " " + category).that(MenuLabels.category(category)).isNotEqualTo(0);
                assertWithMessage(x + ": the icon of " + category).that(MenuLabels.icon(category)).isNotEqualTo(0);
            }
            List<List<MenuSpec.Group>> pages = new ArrayList<>(x.spec.sections.values());
            pages.addAll(x.spec.pages.values());
            for (List<MenuSpec.Group> page : pages) {
                for (MenuSpec.Group g : page) {
                    if (g.header != null && !MenuSpec.LINE.equals(g.header) && !"hdmi".equals(g.header)) assertWithMessage(x + ": the header " + g.header).that(MenuLabels.header(g.header)).isNotEqualTo(0);
                }
            }
        }
    }

    @Test
    public void everyHintPictureHasItsWords() {
        for (Model x : Model.all()) {
            x.menu.hints().forEach((f, picture) -> {
                HintPicture kind = HintPicture.of(picture);
                if (kind != null && kind != HintPicture.PROJECTION && kind != HintPicture.PICTURE_MODE) assertWithMessage(x + " " + f).that(MenuLabels.tipText(picture)).isNotEqualTo(0);
            });
        }
        List<String> captions = new ArrayList<>();
        for (ProjectionSetup s : ProjectionSetup.values()) {
            assertWithMessage(s + " mount").that(MenuLabels.tipMount(s.mount)).isNotEqualTo(0);
            assertWithMessage(s + " side").that(MenuLabels.tipSide(s.side())).isNotEqualTo(0);
            captions.add(MenuLabels.tipMount(s.mount) + " " + MenuLabels.tipSide(s.side()));
        }
        assertWithMessage("each setup in its own words").that(captions).containsNoDuplicates();
    }
}
