// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;

import org.lumen.areas.Board;
import org.lumen.areas.RootBoard;

/**
 * The root side of {@link GoogleActivity} on an installed system (app_process, release/ota/image/lumen_gapps_folder.rc starts it on a request):
 *
 *   GoogleMain on    Google services from the next start on. Ends as "missing" when the package has to be downloaded first
 *   GoogleMain off   none from the next start on
 *
 * What the app follows: sys.lumen.gapps.state = working | done | missing | space; needs N MiB, M MiB free | failed, sys.lumen.gapps.pct = 0 to 100 while it unpacks, and sys.lumen.gapps.next = on | off, what
 * the next start will have. What runs now is sys.lumen.gapps, which the reader has set at the start.
 */
public final class GoogleMain {
    static final String REQUEST = "sys.lumen.gapps.request", STATE = "sys.lumen.gapps.state", PCT = "sys.lumen.gapps.pct", NEXT = "sys.lumen.gapps.next", NOW = "sys.lumen.gapps";
    static final String WORKING = "working", DONE = "done", MISSING = "missing", FAILED = "failed";
    private static final String WORK = "/data/lumen/gapps_work";

    public static void main(String[] args) {
        Board d = new RootBoard(WORK);
        System.exit(run(d, args.length > 0 ? args[0] : "", path -> {
            // the image starts permissive on the projectors that have a folder, so without its labels the folder works all the same
            Board.Result r = RootBoard.exec(60, "/system/bin/chcon", "-hR", GoogleFolder.LABEL, path);
            if (r.rc != 0) d.log("chcon: " + r.out.trim());
        }));
    }

    static int run(Board d, String word, GoogleFolder.Labels labels) {
        d.setProp(REQUEST, "");
        d.setProp(PCT, "0");
        d.setProp(STATE, WORKING);
        letTheStartEnd(d);
        String end;
        try {
            end = switch (word) {
                case "on" -> on(d, labels);
                case "off" -> off(d, labels);
                default -> throw new IOException("on or off, not " + word);
            };
        } catch (IOException | RuntimeException e) {
            d.log(word + ": " + e.getClass().getSimpleName() + ": " + e.getMessage());
            end = FAILED;
        }
        if (end.equals(DONE)) d.setProp(NEXT, word);
        d.log(word + ": " + end);
        d.setProp(STATE, end);
        return end.equals(DONE) ? 0 : 1;
    }

    /** Behind a start lumen_gapps_rights.sh takes away a folder that nobody wants, and what an earlier try has left. It is done in a minute. */
    private static void letTheStartEnd(Board d) {
        for (int i = 0; i < 90 && "running".equals(d.prop("init.svc.lumen_gapps_rights")); i++) {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** the package of the list of this image. Not in a trial, whose data are gone after the installation */
    private static Google.Zip zip(Board d) throws IOException {
        if ("1".equals(d.prop("ro.gsid.image_running"))) throw new IOException("this is a trial");
        Google.Offer offer = Google.offer(d);
        if (offer.kind != GoogleKind.LATER) throw new IOException("this image keeps no Google services in a folder" + (offer.why.isEmpty() ? "" : ": " + offer.why));
        return offer.zip;
    }

    private static String on(Board d, GoogleFolder.Labels labels) throws IOException {
        Google.Zip zip = zip(d);
        GoogleFolder folder = new GoogleFolder(d, zip, labels);
        File download = d.file(Google.zipPath(zip));
        // the folder that this system runs with is in use, and it was read at the start
        if (!d.prop(NOW).startsWith("mounted:") && !folder.isWhole()) {
            if (Google.checkZip(download, zip) != null) return MISSING;
            String why = folder.put(download, (done, total) -> d.setProp(PCT, Long.toString(done * 100 / Math.max(total, 1))));
            if (why != null) {
                d.log(why);
                return why.startsWith(Fetch.SPACE) ? why : FAILED;
            }
        }
        folder.want(true);
        // the package is not needed any more, and it is large
        if (download.delete()) new File(download.getPath() + ".sha256").delete();
        return DONE;
    }

    private static String off(Board d, GoogleFolder.Labels labels) throws IOException {
        new GoogleFolder(d, zip(d), labels).want(false);
        return DONE;
    }
}
