// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Section;
import org.lumen.projector.R;
import org.lumen.projector.ui.Page;

/**
 * The pages with rows of their own that every projector has the same: the input picker, the HDMI options, Bluetooth, the sound
 * outputs, the parental controls, screen mirroring, the sleep timer, the way back to the system of the maker. Each is made when it is
 * asked for first and reads its values itself.
 */
final class OwnPages {
    private final MenuController menu;
    private final Context app;
    private SourcePage sources;
    private HdmiPage hdmi;
    private BtPage bluetooth;
    private ParentalPage parental;
    private Page stockSystem;
    private OutputPages outputs;
    private Page sleepTimer;
    private final MirroringPage mirror;

    OwnPages(MenuController menu) {
        this.menu = menu;
        this.app = menu.app;
        mirror = !menu.has(FeatureId.MIRRORING) || !MirroringPage.installed(app) ? null
                : new MirroringPage(app, menu.s(R.string.lumen_qpd_mirroring), new MirroringPage.Host() {
                    @Override public void closeThen(Runnable r) { menu.closeThen(r); }
                    @Override public boolean setupDone(String what) { return menu.setupDone(what); }
                });
    }

    /** The popup of the mirroring tile, null while its receiver is not installed. */
    Page mirroring() { return mirror == null ? null : mirror.page; }

    /** The tile whose page {@code p} is, else null. */
    String keyOf(Page p) {
        if (mirror != null && p == mirror.page) return FeatureId.MIRRORING.id;
        return sources != null && p == sources.page ? FeatureId.INPUT.id : null;
    }

    /** The input picker: its reads place the focus on the input shown until the first key. */
    SourcePage sources() {
        if (sources == null) {
            sources = new SourcePage(app, new SourcePage.Host() {
                @Override public void refreshPage(Page page, int focus) { menu.refreshPage(page, focus); }
                @Override public boolean untouched() { return menu.window.untouched(); }
                @Override public void closeThen(Runnable r) { menu.closeThen(r); }
            });
        }
        return sources;
    }

    /** All settings, Input source, Sources: the picker that the Input tile opens too, on the input shown now. */
    void openSources() {
        if (!menu.setupDone(FeatureId.INPUT.id)) return;
        SourcePage p = sources();
        p.page.setInitialFocus(p.focusIndex());
        menu.window.pushUntouched(p.page);
    }

    /**
     * The HDMI page on the shown menu, or the menu opened on All settings, Input source with the page on top (a request from
     * outside: the HDMI app's old settings address, a remote key).
     */
    void openHdmi() {
        if (!menu.setupDone(FeatureId.SETTINGS_HDMI.id)) return;
        if (hdmi == null) hdmi = new HdmiPage(app, menu::refreshPage);
        if (!menu.window.showing()) menu.window.openAll(MenuSpec.SOURCE, null);
        hdmi.page.setInitialFocus(-1);
        menu.push(hdmi.page);
    }

    BtPage bluetooth() {
        if (bluetooth == null) {
            bluetooth = new BtPage(app, new BtPage.Host() {
                @Override public void push(Page p) { menu.push(p); }
                @Override public void refreshPage() { menu.window.redraw(-1); }
                @Override public void back() { menu.window.pop(); }
                @Override public void back(Page from) { menu.window.back(from); }
            });
        }
        return bluetooth;
    }

    /** The sound output page and its format page: the menu's way of a change, its pages and labels. */
    OutputPages outputs() {
        if (outputs == null) {
            outputs = new OutputPages(app, menu.profile, menu.s(Section.SOUND.title), new OutputPages.Host() {
                @Override public void choose(FeatureId f, String token) { MenuController.safe("output " + token, () -> menu.changes.change(f, token)); }
                @Override public void refresh() { menu.refresh(); }
                @Override public void push(Page p) { menu.push(p); }
                @Override public void back(Page from) { menu.window.back(from); }
                @Override public boolean onTop(Page p) { return menu.window.onTop(p); }
                @Override public boolean formatShown(MenuState st) {
                    return menu.has(FeatureId.SOUND_FORMAT) && st != null && st.get(FeatureId.SOUND_FORMAT) != null
                            && !st.hidden(FeatureId.SOUND_FORMAT);
                }
                @Override public CharSequence label(FeatureId f, String token) { return menu.text.option(f, token, menu.now()); }
                @Override public void failed() { menu.host.toast(R.string.lumen_m_toast_failed); }
            });
        }
        return outputs;
    }

    /** New values: the outputs on screen follow them. */
    void show(MenuState st) { if (outputs != null) outputs.apply(st); }

    /** The sleep timer of every projector, null in an app without a timer. */
    Page sleepTimer() {
        if (sleepTimer == null && SleepTimerPage.timer() != null) sleepTimer = new SleepTimerPage(app, SleepTimerPage.timer(), null);
        return sleepTimer;
    }

    /** Lumen Home's parental controls as a page of the menu, the password first. */
    void openParental() {
        if (parental == null) {
            parental = new ParentalPage(app, new ParentalPage.Host() {
                @Override public void push(Page p) { menu.push(p); }
                @Override public void pop() { menu.window.pop(); }
                @Override public void refresh(Page p, int focus) { menu.refreshPage(p, focus); }
                @Override public void confirm(CharSequence t, CharSequence m, CharSequence ok, Runnable yes) { menu.confirm(t, m, ok, yes); }
                @Override public void failed() { menu.host.toast(R.string.lumen_m_toast_failed); }
            });
        }
        parental.open();
    }

    /**
     * The way back to the system of the maker, asked by Settings > About: the menu opens on All settings, General, asks first
     * whether what it erases may go (focus on Cancel) and then shows the page. False in an app without that page.
     */
    boolean openStockSystem() {
        StockSystemPage.Owner o = StockSystemPage.owner();
        if (o == null) return false;
        menu.window.openAll(MenuSpec.GENERAL, null);
        menu.confirm(menu.s(o.title()), menu.s(o.warning()), menu.s(R.string.lumen_continue), () -> {
            if (stockSystem == null) stockSystem = o.make(app, menu::refreshPage);
            stockSystem.setInitialFocus(-1);
            menu.push(stockSystem);
        });
        return true;
    }
}
