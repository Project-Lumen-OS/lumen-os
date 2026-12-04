// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import org.lumen.testkit.Check;

import java.io.File;

/**
 * Host checks of where a Lumen notice is drawn ({@link ToastRule}): the system uid keeps the toast, an app that may draw
 * overlays (the gmpf projector app) gets the overlay card, an app without that right keeps the toast; the card's time
 * is the toast's, its window keeps full colour; and the wiring: TvFocus.toast decides with the app's own uid and
 * overlay right, the card is the same view at the same place, one notice replaces the last, a failed card window
 * still shows the toast.
 */
public final class ToastRuleTest {
    private static Check c;

    public static void main(String[] a) throws Exception {
        c = new Check("lumen-ui ToastRuleTest");
        way();
        times();
        colour();
        wiring(new File(a[0]));
        c.done();
    }

    static void way() {
        // the system uid (X50 family's app, sharedUserId android.uid.system): the system shows its toast from anywhere
        c.eq("system uid keeps the toast", ToastRule.Way.TOAST, ToastRule.way(1000, true));
        c.eq("system uid without overlay right keeps the toast", ToastRule.Way.TOAST, ToastRule.way(1000, false));
        c.eq("system uid of another user keeps the toast", ToastRule.Way.TOAST, ToastRule.way(10 * 100_000 + 1000, true));
        c.eq("phone uid keeps the toast", ToastRule.Way.TOAST, ToastRule.way(1001, true));
        c.eq("root keeps the toast", ToastRule.Way.TOAST, ToastRule.way(0, true));
        // org.lumen.projector on a test Z9X: uid 10054, platform signed, SYSTEM_ALERT_WINDOW
        c.eq("gmpf projector app gets the card", ToastRule.Way.CARD, ToastRule.way(10054, true));
        c.eq("app of another user gets the card", ToastRule.Way.CARD, ToastRule.way(10 * 100_000 + 10054, true));
        c.eq("first app uid gets the card", ToastRule.Way.CARD, ToastRule.way(10_000, true));
        c.eq("bluetooth uid is no system toast", ToastRule.Way.CARD, ToastRule.way(1002, true));
        c.eq("uid 1000 of user 1 is the system", true, ToastRule.systemToast(100_000 + 1000));
        c.eq("root of user 1 is no system caller", false, ToastRule.systemToast(100_000));
        // a normal app on its own screen (Lumen Files): no overlay right, the toast as before
        c.eq("app without overlay right keeps the toast", ToastRule.Way.TOAST, ToastRule.way(10077, false));
    }

    static void times() {
        c.eq("short = Toast.LENGTH_SHORT as the system holds it", 2_000L, ToastRule.ms(false));
        c.eq("long = Toast.LENGTH_LONG as the system holds it", 3_500L, ToastRule.ms(true));
    }

    static void colour() {
        c.eq("trusted overlay lets touches through", false, org.lumen.ui.theme.OverlayRule.touchable(true));
        c.eq("untrusted card takes its own touches (else drawn at 0.8)", true,
                org.lumen.ui.theme.OverlayRule.touchable(false));
    }

    static void wiring(File g) throws Exception {
        String ui = "apps/core/lumen-ui/src/org/lumen/ui/";
        String tv = Check.read(new File(g, ui + "TvFocus.java"));
        String card = Check.read(new File(g, ui + "ToastCard.java"));
        String toast = body(tv, "public static void toast(android.content.Context c, CharSequence text, boolean longer)");
        c.ok("TvFocus.toast decides by the app's own uid and overlay right",
                toast.contains("ToastRule.way(android.os.Process.myUid(), android.provider.Settings.canDrawOverlays(app))"));
        c.ok("TvFocus.toast hops to the main thread",
                toast.contains("if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {")
                        && toast.contains(".post(() -> toast(app, text, longer));\n            return;"));
        int cancel = toast.indexOf("if (shown != null) shown.cancel();"), hide = toast.indexOf("ToastCard.hide();"),
                decide = toast.indexOf("ToastRule.way(");
        c.ok("a new notice takes the last toast and the last card away first",
                cancel >= 0 && hide >= 0 && cancel < decide && hide < decide);
        c.ok("the card shows the toast's view at the toast's place for the toast's time",
                toast.contains("ToastCard.show(app, t, px(t, Theme.Space.EDGE), ToastRule.ms(longer))")
                        && toast.contains("android.widget.TextView t = notice(app, text);")
                        && toast.contains("n.setGravity(android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL, 0, px(t, Theme.Space.EDGE));"));
        int card1 = toast.indexOf("if (way == ToastRule.Way.CARD) {"), show = toast.indexOf("if (ToastCard.show(");
        c.ok("only a card that was added returns, else the toast shows",
                card1 >= 0 && card1 < show && toast.contains("                return;\n            }\n        }\n"
                        + "        android.widget.TextView t = notice(app, text);\n        android.widget.Toast n = new android.widget.Toast(app);"));
        c.ok("the toast keeps its two lengths", toast.contains(
                "n.setDuration(longer ? android.widget.Toast.LENGTH_LONG : android.widget.Toast.LENGTH_SHORT);"));
        c.ok("no claim that the app runs as the system uid", !tv.contains("because it runs as"));
        String cs = body(card, "static boolean show(Context app, View card, int bottom, long ms)");
        c.ok("the card replaces the one on screen", cs.startsWith("\n        hide();"));
        c.ok("the card is the theme's passive overlay (never a key, full colour)",
                cs.contains("WindowManager.LayoutParams lp = Overlays.passive(app, ViewGroup.LayoutParams.WRAP_CONTENT,\n"
                        + "                ViewGroup.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);"));
        String ov = Check.read(new File(g, "apps/core/lumen-ui/src/org/lumen/ui/theme/Overlays.java"));
        String flags = body(ov, "public static int passiveFlags(boolean trusted, int extra)");
        c.ok("a passive overlay never takes a key", flags.contains("extra | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE"));
        c.ok("touch flags follow OverlayRule.touchable",
                flags.contains("| (OverlayRule.touchable(trusted) ? WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL\n"
                        + "                        : WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);"));
        String pass = body(ov, "public static WindowManager.LayoutParams passive(boolean trusted, int w, int h, int extraFlags)");
        c.ok("an overlay window of the app, translucent",
                pass.contains("WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, passiveFlags(trusted, extraFlags),\n"
                        + "                PixelFormat.TRANSLUCENT);"));
        c.ok("trusted only with INTERNAL_SYSTEM_WINDOW (WindowManager refuses the flag without it)",
                pass.contains("if (trusted) lp.setTrustedOverlay();")
                        && body(ov, "public static boolean trusted(Context c)").contains(
                                "return c.checkSelfPermission(INTERNAL_SYSTEM_WINDOW) == PackageManager.PERMISSION_GRANTED;")
                        && ov.contains("\"android.permission.INTERNAL_SYSTEM_WINDOW\""));
        String sys = body(ov, "public static WindowManager.LayoutParams system(int w, int h, int extraFlags)");
        c.ok("a system window covers the status bar and the volume UI and never takes a key or a touch",
                sys.contains("new WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,\n"
                        + "                extraFlags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE\n"
                        + "                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);")
                        && !sys.contains("setTrustedOverlay"));
        String curtain = Check.read(new File(g, "apps/LumenProjector/core/src/org/lumen/projector/power/WakeCurtain.java"));
        c.ok("the power curtain is the theme's system window",
                curtain.contains("WindowManager.LayoutParams lp = Overlays.system(ViewGroup.LayoutParams.MATCH_PARENT,")
                        && !curtain.contains("TYPE_SYSTEM_OVERLAY,") && !curtain.contains("new WindowManager.LayoutParams("));
        c.ok("bottom centre, the toast's fade", cs.contains("lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;")
                && cs.contains("lp.y = bottom;") && cs.contains("lp.windowAnimations = android.R.style.Animation_Toast;"));
        c.ok("the card goes after its time", cs.contains("MAIN.postDelayed(HIDE, ms);")
                && card.contains("private static final Runnable HIDE = ToastCard::hide;"));
        c.ok("a card window that fails reports false", cs.contains("return false;"));
        String hideBody = body(card, "static void hide()");
        c.ok("hide stops the timer and removes the card once",
                hideBody.contains("MAIN.removeCallbacks(HIDE);") && hideBody.contains("shown = null;")
                        && hideBody.contains(".removeView(v);"));
    }

    /** The body of the method whose declaration is {@code decl} (between its braces). */
    static String body(String src, String decl) {
        int i = src.indexOf(decl);
        if (i < 0) return "";
        int open = src.indexOf('{', i + decl.length() - 1), depth = 0;
        for (int k = open; k < src.length(); k++) {
            char ch = src.charAt(k);
            if (ch == '{') depth++;
            else if (ch == '}' && --depth == 0) return src.substring(open + 1, k);
        }
        return "";
    }
}
