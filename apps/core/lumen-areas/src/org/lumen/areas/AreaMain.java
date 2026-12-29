// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.io.IOException;

/**
 * Root entry point (app_process, started by release/ota/image/lumen_areas.rc): {@code AreaMain update ORDER} with the file in which the updater app
 * has left its {@link AreaOrder}, or {@code AreaMain undo}. How far it is stands in properties: {@link #STATE} working, done, undone or failed, {@link #PERCENT},
 * {@link #WHY} a word of {@link AreaFailure.Why}, {@link #MESSAGE} for the log, and {@link #BEAT}, a new value every two seconds as long as it lives.
 * {@link #STOP} 1 ends an update before its first table.
 */
public final class AreaMain {
    public static final String REQUEST = "sys.lumen.area.request", STATE = "sys.lumen.area.state", PERCENT = "sys.lumen.area.pct",
            WHY = "sys.lumen.area.why", MESSAGE = "sys.lumen.area.msg", BEAT = "sys.lumen.area.beat", STOP = "sys.lumen.area.stop";
    public static final String WORKING = "working", DONE = "done", UNDONE = "undone", FAILED = "failed";
    private static final String WORK = "/data/lumen_area";
    private static final long BEAT_MS = 2000;

    private AreaMain() {}

    public static void main(String[] args) {
        AreaBoard d = new AreaBoard(WORK);
        Thread beat = new Thread(() -> {
            for (long n = 1; ; n++) {
                d.setProp(BEAT, Long.toString(n));
                RootBoard.sleep(BEAT_MS);
            }
        }, "beat");
        beat.setDaemon(true);
        beat.start();
        System.exit(run(d, args));
    }

    static int run(AreaHost d, String... args) {
        String word = args.length == (args.length > 0 && args[0].equals("update") ? 2 : 1) ? args[0] : "";
        d.setProp(REQUEST, "");
        d.setProp(WHY, "");
        d.setProp(PERCENT, "0");
        d.setProp(STATE, WORKING);
        AreaUpdate update = new AreaUpdate(d, new AreaUpdate.Listener() {
            private int last;

            @Override public void progress(int percent) {
                if (percent == last) return;
                last = percent;
                d.setProp(PERCENT, Integer.toString(percent));
            }

            @Override public void line(String said) { say(d, said); }

            @Override public boolean stopped() { return "1".equals(d.prop(STOP)); }
        });
        try {
            switch (word) {
                case "update" -> update.run(AreaOrder.read(d.readFile(args[1])));
                case "undo" -> update.undo();
                default -> throw new AreaFailure(AreaFailure.Why.STATE, "usage: AreaMain update ORDER | undo");
            }
            d.setProp(STATE, word.equals("undo") ? UNDONE : DONE);
            return 0;
        } catch (AreaFailure f) {
            return failed(d, f.why, f.getMessage());
        } catch (IOException | RuntimeException e) {
            return failed(d, AreaFailure.Why.STATE, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private static int failed(AreaHost d, AreaFailure.Why why, String message) {
        say(d, "FAILED " + why.word() + ": " + message);
        d.setProp(WHY, why.word());
        d.setProp(STATE, FAILED);   // the last word: whoever waits reads the others behind it
        return 1;
    }

    private static void say(AreaHost d, String said) {
        d.log(said);
        d.setProp(MESSAGE, said.length() > 80 ? said.substring(0, 80) : said);
    }
}
