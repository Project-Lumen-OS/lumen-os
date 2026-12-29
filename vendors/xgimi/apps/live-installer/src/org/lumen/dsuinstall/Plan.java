// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.lumen.areas.Bin;
import org.lumen.areas.Sectors;
import org.lumen.fwcopy.FwPlan;
import org.lumen.fwcopy.FwSet;

/**
 * What a check found out about one projector and what an install would write there. {@link Planner} fills it, the user confirms its
 * {@link #id}, {@link WriteGuard} holds every write to it. Nothing changes it after the check.
 */
public final class Plan {
    public final List<Check> checks = new ArrayList<>();
    public Profile profile;
    public String model, serial, s, t, id;
    public int si, ti;
    public Misc.Bcab bcab;
    /** the boot HAL's Virtual A/B message in misc (merge status) */
    public Misc.Vab vab;
    public byte[] head;
    public LpPlan lp;
    /** a projector with one half: everything about slot t is null then */
    Spare spare;
    public String sourcePath;
    public long sourceBytes;
    public Avb.Footer footer;
    public Avb.Hashtree hashtree;
    public final List<String> copy = new ArrayList<>(), same = new ArrayList<>();
    /** XGIMI set partitions that differ but stay slot t's own (slot t keeps another stock build's boot chain) */
    public final List<String> kept = new ArrayList<>();
    /** the stock build slot t holds when it is not the running one ({@link SlotSet}), else null */
    public String otherStock;
    public final Map<String, String> slotSha = new LinkedHashMap<>();
    /** the XGIMI set of this projector and the copy plan of it (vendors/xgimi/modules/lumen-fwcopy) */
    public FwSet fwSet;
    public FwPlan fw;
    /** every static partition the check compared, both slots ({@link SlotPart#reportLine}, PART lines of the report) */
    public final Map<String, SlotPart> parts = new LinkedHashMap<>();
    /** the kernels the slot-set rule compared, by boot partition ({@link Kernel#reportLine}, KERNEL lines of the report) */
    public final Map<String, Kernel> kernels = new LinkedHashMap<>();
    public byte[] vbmetaNew;
    public long vbmetaFlagsStock, vbmetaFlagsTarget;
    /**
     * vbmeta_s after the switch = the stock vbmeta with flags 3 too, so the first
     * OTA (it goes to slot s and never writes vbmeta, ota.conf) boots; stock starts with it. null = vbmeta_s already has flags 3.
     */
    public byte[] vbmetaStockNew;
    /** The record of the stock system kept in slot s (MANIFEST of lumen_blobs_t, read by lumen_ota.sh stock_fallback). */
    public String stockRecord;
    public Blobs.Collected blobs;
    public byte[] blobsImage;
    /** Google services: what this trial offers, the choice the plan holds, the add-on image (null when off) */
    public Google.Offer googleOffer;
    public Google.Decision google;
    public Erofs.Layout gappsLayout;
    public File gappsFile;
    public String gappsSha;
    public String halKind;
    /** the stock firmware version (Revisions.stockVersion, "" unknown) and what is decided about it */
    public String stock = "";
    public Revisions.Row rev;
    /** what the stock update left in /metadata/ota */
    public Snapshots.Update update;
    /** the files whose end cancels an update of the stock that was only begun, in this order ({@link Snapshots#ending}) */
    public final List<String> ending = new ArrayList<>();

    public boolean ok() {
        for (Check c : checks) if (c.level == Check.FAIL) return false;
        return true;
    }

    /** the letter of the slot that Lumen OS goes to, and of the stock's */
    String newSlot() { return t.substring(1); }

    String stockSlot() { return s.substring(1); }

    public String shortId() { return id == null ? "" : id.substring(0, 12); }

    /** the id of everything the install goes by: another table, slot, image, file or choice is another plan */
    String planId() {
        if (spare != null) return spare.id(this);
        StringBuilder b = new StringBuilder();
        b.append("v1\nmodel=").append(model).append("\nserial=").append(serial).append("\ns=").append(s).append("\nt=").append(t);
        b.append("\nbcab=").append(Bin.hex(bcab.raw));
        b.append("\nsrc_table=").append(lp.sourceTableSha256).append("\ntgt_table=").append(lp.currentTargetTableSha256);
        b.append("\nnew_table=").append(lp.newTableSha256);
        if (!lp.cleared.isEmpty()) b.append("\ncleared=").append(String.join(",", lp.cleared));
        if (!lp.cleared.isEmpty() || !lp.ignoredOld.isEmpty()) b.append("\nold_cow=").append(String.join(",", lp.ignoredOld));
        if (!ending.isEmpty()) b.append("\nending=").append(String.join(",", ending));
        for (Map.Entry<String, Sectors> at : lp.placed.entrySet()) b.append("\nplace=").append(at.getKey()).append(':').append(at.getValue().start()).append(':').append(at.getValue().count());
        b.append("\nsource=").append(sourcePath).append(':').append(sourceBytes).append(':')
                .append(hashtree == null ? "-" : Bin.hex(hashtree.rootDigest));
        for (Map.Entry<String, String> e : slotSha.entrySet()) b.append("\nslot=").append(e.getKey()).append(':').append(e.getValue());
        b.append("\ncopy=").append(String.join(",", copy));
        b.append("\nfw=").append(fw == null ? "-" : fw.id());
        if (otherStock != null) b.append("\nslot_set=").append(otherStock).append("\nkept=").append(String.join(",", kept));
        b.append("\nvbmeta=").append(Bin.hex(Bin.sha256(vbmetaNew)));
        b.append("\nvbmeta_s=").append(vbmetaStockNew == null ? "-" : Bin.hex(Bin.sha256(vbmetaStockNew)));
        b.append("\nstock=").append(stockRecord == null ? "-" : stockRecord.replace('\n', ';'));
        b.append("\nblobs=").append(Bin.hex(Bin.sha256(blobsImage)));
        b.append("\ngoogle=").append(google == null ? "-" : google.word()).append(':')
                .append(gappsSha == null ? "-" : gappsSha + ":" + gappsLayout.bytes() + ":" + googleOffer.zip.sha256);
        b.append("\nhal=").append(halKind).append('\n');
        return Bin.hex(Bin.sha256(b.toString().getBytes(StandardCharsets.UTF_8)));
    }
}
