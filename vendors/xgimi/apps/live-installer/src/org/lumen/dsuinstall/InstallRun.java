// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.lumen.areas.Bin;
import org.lumen.areas.Blk;
import org.lumen.privacy.Choice;

/** What every run of a confirmed plan has in common, whichever way the projector takes ({@link Install}, {@link SpareInstall}). In a dry run every write is a WOULD line. */
abstract class InstallRun {
    protected final Device d;
    protected final Engine.Listener l;
    protected final Plan p;
    protected final Writer w;
    protected final String sup, misc;
    private final List<String> steps;
    /** of the running image, as it was read before the first write */
    protected String imageSha;

    InstallRun(Device d, Engine.Listener l, Plan p, boolean real, String[] steps) {
        this.d = d;
        this.l = l;
        this.p = p;
        this.steps = Arrays.asList(steps);
        w = new Writer(d, l, real, new WriteGuard(d, p));
        sup = d.byName("super");
        misc = d.byName("misc");
    }

    abstract void run() throws Engine.Failure;

    protected final void say(String s) { l.line(s); }

    protected final void step(String id) { l.step(id, steps.indexOf(id) + 1, steps.size()); }

    protected final byte[] read(String path, int n) throws IOException {
        try (Blk b = d.open(path, false)) {
            return b.read(0, n);
        }
    }

    /** the image as it will be written: its own hash tree, and its sha256 */
    protected final void verifyImage() throws IOException, Engine.Failure {
        step("verify");
        try (Blk image = d.open(p.sourcePath, false)) {
            if (p.hashtree != null) {
                if (!Avb.verifyHashtree(image, p.hashtree, l::progress))
                    throw new Engine.Failure("verify", "the running image does not match its AVB hash tree: the DSU copy in /data is damaged", true);
                say("image matches its hash tree (" + Bin.mib(p.hashtree.imageSize) + " MiB)");
            }
            imageSha = Bin.sha256Of(image, p.sourceBytes);
            say("image sha256 " + imageSha);
        }
    }

    /** what is overwritten goes to the DSU's own /data, for a retry after a failure; the wipe deletes it */
    protected final File backupFolder() throws Engine.Failure {
        step("backup");
        File to = new File(d.workDir(), "backup");
        if (!to.isDirectory() && !to.mkdirs()) throw new Engine.Failure("backup", "cannot create " + to, true);
        return to;
    }

    /**
     * The choice of the install screen for the installed system's first start (lumen-privacy Choice, misc + 48 KiB): lumen_carry.sh
     * reads it there before anything could be sent and zeroes it.
     */
    protected final void keepStatisticsChoice() {
        String choice = d.prop(Engine.STATS_CHOICE);
        if (!"0".equals(choice) && !"1".equals(choice)) return;
        try {
            w.put(misc, Choice.MISC_OFFSET, Choice.miscBlock("1".equals(choice)), "misc: the statistics choice " + choice);
        } catch (Exception e) {
            say("the statistics choice was not kept: " + e.getMessage());
        }
    }

    /** the DSU goes (the data wipe removes it anyway) */
    protected final void removeTrial() {
        step("dsu");
        if (!w.real) say("WOULD: gsi_tool wipe");
        else {
            Device.Result wipe = d.gsiTool("wipe");
            if (wipe.rc == 0) say("DSU scheduled for removal (gsi_tool wipe)");
            else say("gsi_tool wipe failed (" + wipe.rc + "), disable: " + d.gsiTool("disable").rc + " (the data wipe removes the DSU anyway)");
        }
        d.sync();
    }
}
