// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.dble.DbleLease;
import org.lumen.projector.dble.DbleStrength;
import org.lumen.projector.dble.DbleSwitch;
import org.lumen.projector.frames.FrameHub;
import org.lumen.projector.game.GameHdr;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * TITAN testers 2026-11-19 on the X50 family adapter: the colour temperature kept through the anti rainbow switch, the
 * stored sharpness sent again after a picture mode or style filter change, the HDR tone mapping kept through the game
 * mode switch, the picture settings rows open in game mode except the ones that add delay. Every write read back.
 */
public final class TitanUxTest {
    private static final Check CHECK = new Check("TitanUxTest");

    static void ok(String what, boolean v) { CHECK.ok(what, v); }

    public static void main(String[] a) throws Exception {
        keep();
        moduleCaps();
        moduleFeed();
        for (String m : new String[]{"H0062", "H0063", "G0111", "G0100", "G0155"}) {
            antiRbe(m);
            sharpness(m);
            toneMapping(m);
        }
        for (String m : new String[]{"H0061", "H0062", "H0063", "G0111", "G0100", "G0155", "G0170", "G0114", "G0109", "G0104"}) {
            keepContrast(m, "");
        }
        for (String m : new String[]{"H0063", "G0111"}) keepContrast(m, DynamicBlackTest.V1338);   // with the black level
        // the TITAN overseas v1.3.44: the v1.3.38 rows, but its picture database dropped the vendor link tone mapping ->
        // AI contrast (devices/_menu/stock_pq_hold.tsv dtm_ai no)
        for (String m : new String[]{"H0061", "H0062", "H0063"}) keepContrast(m, DynamicBlackTest.V1344);
        aiContrastInHdr();
        keepTriggers();
        for (String m : new String[]{"H0061", "H0062", "H0063", "G0111", "G0100", "G0155", "G0170", "G0114", "G0109", "G0104"}) {
            dbleOff3d(m, "");
        }
        for (String m : new String[]{"H0063", "G0111"}) dbleOff3d(m, DynamicBlackTest.V1338);      // the switch page, the level
        for (String m : new String[]{"H0061", "H0062", "H0063", "G0111", "G0100", "G0155", "G0170", "G0171", "G0114", "G0109",
                "G0104"}) {
            rbeOff3d(m);
        }
        rbeOff3dNoPicture("G0111");
        for (String m : new String[]{"G0111", "G0100", "G0155", "H0061", "H0062", "H0063", "G0170", "G0114", "G0109", "G0104"}) {
            frameOff3d(m);
        }
        realCinema();
        frameRowNeeds3d();
        for (String m : new String[]{"H0061", "H0062", "H0063"}) titanOriginalFrame(m);
        for (String m : new String[]{"G0170", "G0114", "G0109"}) noOriginalFrame(m);
        for (String m : new String[]{"G0111", "G0100", "G0155", "G0170", "G0114", "G0109", "G0104"}) frameGame(m, "");
        for (String m : new String[]{"H0061", "H0062", "H0063"}) {
            frameGame(m, "v1.3.38");
            frameGame(m, "v1.2.99");
        }
        frameGameRows();
        ok("PictureHolds.SDR / HDR10 are the 78 values of ProPictureSequences", PictureHolds.SDR == ProPictureSequences.HDR_SDR
                && PictureHolds.HDR10 == ProPictureSequences.HDR_HDR10);
        ok("the one-time move: on when either older option was on and the new one was never set",
                PictureHolds.moved(true, false, false) && PictureHolds.moved(false, true, false) && PictureHolds.moved(true, true, false)
                && !PictureHolds.moved(false, false, false) && !PictureHolds.moved(true, true, true));
        for (String m : new String[]{"H0061", "H0062", "H0063", "G0111", "G0100", "G0155", "G0170"}) antiRbeMode(m);
        gameOpen();
        // last: its rigs leave no picture client behind for the scenarios above (their wire stays as recorded)
        for (String m : new String[]{"H0061", "H0062", "H0063", "G0111", "G0100", "G0155", "G0170", "G0171", "G0114", "G0115",
                "G0124", "G0125", "G0109", "G0110", "G0104"}) {
        }
        // after Full frame to black: its reads stay where the golden has them, these come after
        for (String m : new String[]{"H0061", "H0062", "H0063", "G0111", "G0100", "G0155", "G0170", "G0171", "G0114", "G0115",
                "G0124", "G0125", "G0109", "G0110", "G0104"}) {
        }
        // after Dynamic laser: the Full frame to black module's reads come last in the golden
        for (String m : new String[]{"H0061", "H0062", "H0063", "G0111", "G0100", "G0155", "G0170", "G0171", "G0114", "G0115",
                "G0124", "G0125", "G0109", "G0110", "G0104"}) {
        }
        vssBuffer();
        CHECK.done();
    }

    /**
     * The heap rule of the stock gralloc on every MT9681 line (android.hardware.graphics.allocator-V1-arm.so in vendor lib
     * and lib64 hw,
     * disassembled: 64-bit X50 / TITAN 1.2.99 sha ed738945 and 1.3.38 sha 64152bc2 at 0x37f84, 32-bit RS30 old / 3.5,
     * G0170, G0171, MIRA sha 44f736a4 at 0x2a6e0, the same branches): protected = system-uncached; vendor bit 58 =
     * mtk_nullmem_1; the composer (0x800), framebuffer (0x1000) or cube-map / video-decoder bit = MediaTek's IOMMU heap
     * mtk_mali_gop (CPU read often) or mtk_mali_gop_uncached; else system or system-uncached.
     */
    static String stockGrallocHeap(long usage) {
        long u = usage | ((usage << 3) & 0x2000000L);
        boolean often = (usage & 0xfL) == 3;
        if ((usage & 0x4000L) != 0) return "system-uncached";
        if ((usage & (1L << 58)) != 0) return "mtk_nullmem_1";
        if ((u & (0x1000L | 0x2000000L | 0x800L)) != 0) return often ? "mtk_mali_gop" : "mtk_mali_gop_uncached";
        return often ? "system" : "system-uncached";
    }

    /**
     * B3 (TITAN Noir beta22: Full frame to black never dims, every capture "MDIOMMU_IOC_GETIOVA failed"): the frame
     * buffer must land in a heap of MediaTek's IOMMU (mtk_*), as the stock client's mtk_dip_capture_uncached, and the
     * capture refuses a buffer the stock gralloc put into an AOSP heap instead of failing every frame.
     */
    static void vssBuffer() {
        long beta22 = 0x2L | 0x100L;                       // HardwareBuffer CPU_READ_RARELY | GPU_SAMPLED_IMAGE
        ok("vss buffer: the beta22 usage went to system-uncached (the IOMMU refuses it)",
                "system-uncached".equals(stockGrallocHeap(beta22)));
        ok("vss buffer: the capture usage lands in MediaTek's uncached IOMMU heap",
                "mtk_mali_gop_uncached".equals(stockGrallocHeap(VssBuffer.USAGE)));
        ok("vss buffer: the heap is read from fdinfo (name first, else the exporter)",
                "system-uncached".equals(VssBuffer.heapOf("pos:\t0\nflags:\t02\nsize:\t921600\ncount:\t1\nexp_name:\tsystem-uncached\n"))
                && "mtk_mali_gop_uncached".equals(VssBuffer.heapOf("size:\t921600\nexp_name:\tmtk_iommu\nname:\tmtk_mali_gop_uncached\n"))
                && VssBuffer.heapOf("size:\t1\n") == null && VssBuffer.heapOf(null) == null);
        ok("vss buffer: an AOSP heap is refused, an MTK or unknown heap is tried",
                VssBuffer.plainHeap("system-uncached") && VssBuffer.plainHeap("system")
                && !VssBuffer.plainHeap("mtk_mali_gop_uncached") && !VssBuffer.plainHeap(null));
    }

    /** Keep.across and Keep.resend on their own. */
    static void keep() throws Exception {
        List<String> log = HalTrace.list();
        int[] v = {7};
        boolean same = Keep.across(() -> { log.add("r"); return v[0]; }, x -> { log.add("w" + x); v[0] = x; },
                () -> log.add("act"));
        ok("keep: the value not moved = read, act, read, no write", same && log.equals(java.util.Arrays.asList("r", "act", "r")));
        log.clear();
        boolean back = Keep.across(() -> { log.add("r"); return v[0]; }, x -> { log.add("w" + x); v[0] = x; },
                () -> { log.add("act"); v[0] = 0; });
        ok("keep: moved by the action = the old value written back and read", back && v[0] == 7
                && log.equals(java.util.Arrays.asList("r", "act", "r", "w7", "r")));
        log.clear();
        boolean[] ran = {false};
        boolean none = Keep.across(() -> { throw new IllegalStateException("no read"); }, x -> log.add("w" + x),
                () -> ran[0] = true);
        ok("keep: an unreadable value = the action alone, nothing written, false", !none && ran[0] && log.isEmpty());
        log.clear();
        int[] stuck = {7};
        boolean refused = Keep.across(() -> stuck[0], x -> log.add("w" + x), () -> stuck[0] = 0);
        ok("keep: a vendor that does not take the old value = false", !refused && log.equals(java.util.Arrays.asList("w7")));
        log.clear();
        int[] s = {0};
        ok("resend 0 = 1 then 0, read back", Keep.resend(() -> s[0], x -> { log.add("w" + x); s[0] = x; }, 0, 100)
                && log.equals(java.util.Arrays.asList("w1", "w0")));
        log.clear();
        s[0] = 100;
        ok("resend 100 = 99 then 100", Keep.resend(() -> s[0], x -> { log.add("w" + x); s[0] = x; }, 0, 100)
                && log.equals(java.util.Arrays.asList("w99", "w100")));
        log.clear();
        s[0] = -1;
        ok("resend: a value outside the range is left alone", !Keep.resend(() -> s[0], x -> log.add("w" + x), 0, 100)
                && log.isEmpty());
    }

    /** A picture mode of the model whose picture settings page is open with HDR10: not AI 10, not IMAX 2. */
    static int pageMode(Mt9681FeaturesTest.Rig r) {
        for (int mode : r.hal.menu.pictureModes()) if (mode != 10 && mode != ProPictureSequences.MODE_IMAX) return mode;
        return r.hal.menu.pictureModes()[0];
    }

    /** The store of PictureHolds in a map (the app's preferences on a unit). */
    static java.util.Map<String, Integer> keepStore() {
        java.util.Map<String, Integer> m = new java.util.HashMap<>();
        PictureHolds.use(new org.lumen.aipq.PictureHold.Store() {
            @Override public int get(String key, int none) { return m.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) { m.put(key, value); return true; }
        });
        return m;
    }

    /** Does the stock menu of {@code m} on {@code firmware} keep the AI contrast switch in HDR: a TITAN from v1.3.38 on. */
    static boolean stockKeepsAi(String m, String firmware) {
        return m.startsWith("H") && (DynamicBlackTest.V1338.equals(firmware) || DynamicBlackTest.V1344.equals(firmware));
    }

    /**
     * AI contrast while HDR plays, the user's option Same contrast and DBLE everywhere off (stock): the TITANs show the
     * row and take a change from v1.3.38 on, in HDR10 and in every other HDR kind; their v1.2.99, the X50s, the RS30 and
     * the MIRA line hide it and send nothing.
     */
    static void aiContrastInHdr() throws Exception {
        keepStore();
        String[][] units = {{"H0061", DynamicBlackTest.V1344}, {"H0062", DynamicBlackTest.V1344}, {"H0063", DynamicBlackTest.V1344},
                {"H0061", DynamicBlackTest.V1338}, {"H0062", DynamicBlackTest.V1338}, {"H0063", DynamicBlackTest.V1338},
                {"H0063", "v1.2.99"}, {"H0063", ""}, {"G0111", DynamicBlackTest.V1338}, {"G0100", DynamicBlackTest.V1338},
                {"G0155", "v1.1.78"}, {"G0171", "v1.2.11"}, {"G0104", "v1.4.3"}};
        for (String[] u : units) {
            Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
            ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
            Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(u[0], pic, pro, null, u[1]);
            boolean stock = stockKeepsAi(u[0], u[1]);
            String at = u[0] + " " + u[1] + ": ";
            r.hal.picMode = pageMode(r);
            ok(at + "SDR: the AI contrast row is there", !r.read().hidden(FeatureId.PICTURE_AI_CONTRAST));
            for (int t : u == units[0] ? new int[]{1, 2, 4, 5, 6} : new int[]{1}) {
                pro.hdrType = t;
                pic.ai = 1;
                pic.log.clear();
                MenuState s = r.read();
                ok(at + "HDR type " + t + ": the AI contrast row " + (stock ? "stays with its value" : "is hidden") + ", as stock",
                        s.hidden(FeatureId.PICTURE_AI_CONTRAST) != stock && "on".equals(s.get(FeatureId.PICTURE_AI_CONTRAST)));
                ResultKind k = r.set(FeatureId.PICTURE_AI_CONTRAST, "off").kind;
                ok(at + "HDR type " + t + ": off is " + (stock ? "sent and read back" : "refused, nothing sent"), stock
                        ? k == ResultKind.DONE && pic.ai == 0 && has(pic.log, "toggleAIContrast(0,0)")
                        : k == ResultKind.REFUSED && pic.ai == 1 && !has(pic.log, "toggleAIContrast"));
            }
            pro.hdrType = 1;
            ok(at + "HDR10: the local contrast row stays hidden, as every stock", r.read().hidden(FeatureId.PICTURE_LOCAL_CONTRAST));
        }
        PictureHolds.use(null);
    }

    /** One check of every held setting of the rig's model, as X50AiPq runs it on the HAL thread after a trigger. */
    static int checkAll(Mt9681FeaturesTest.Rig r, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro) {
        return PictureHolds.hold().checkAll(PictureHoldTable.table(r.hal, pic, pro, r.td));
    }

    /**
     * The user's option Same contrast and DBLE everywhere (PictureHolds): one value per setting with its level for every picture
     * mode, SDR and HDR10 and every input, the last change on the setting's own row wins. Off (the default) = stock: the
     * vendor links and reloads move the settings, Lumen writes nothing. On: the values on screen held, each one put back
     * after the vendor moved it (rainbow reduction, tone mapping, a reload check), never with Dolby Vision / HLG, never
     * in a picture mode the vendor refuses the dynamic black in, never for a value the stock row does not write.
     */
    static void keepContrast(String m, String firmware) throws Exception {
        java.util.Map<String, Integer> store = keepStore();
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m, pic, pro, null, firmware);
        String at = m + (firmware.isEmpty() ? "" : " " + firmware) + ": ";
        FeatureId row = FeatureId.PICTURE_KEEP_CONTRAST;
        Set<FeatureId> impl = r.f.implemented();
        boolean ai = impl.contains(FeatureId.PICTURE_AI_CONTRAST), local = impl.contains(FeatureId.PICTURE_LOCAL_CONTRAST),
                dyn = impl.contains(FeatureId.PICTURE_DYNAMIC_CONTRAST), level = impl.contains(FeatureId.PICTURE_DB_LEVEL),
                black = impl.contains(FeatureId.PICTURE_DYNAMIC_BLACK) || impl.contains(FeatureId.PICTURE_DB_SWITCH);
        boolean has = ai || local || dyn || black;
        ok(at + "the option row " + (has ? "is" : "is not") + " the model's (a held setting's row)", impl.contains(row) == has);
        if (!has) return;
        ok(at + "the dynamic black level is held exactly where the dynamic black page has it", level == (!firmware.isEmpty()
                && impl.contains(FeatureId.PICTURE_DB_SWITCH)));
        r.hal.picMode = pageMode(r);
        ok(at + "the option reads off by default (stock)", "off".equals(r.read().get(row)));
        // option off: the vendor's links move the settings, Lumen sends nothing for them
        r.hal.black = 0;
        pic.ai = 0;
        pic.onRbe = () -> r.hal.black = pic.rbe;                  // rainbow_reduction_status -> dynamic_black_sw
        boolean link = !DynamicBlackTest.V1344.equals(firmware);  // v1.3.44: settings_t_chain rows 29 / 30 gone
        pro.onHdrMapping = link ? () -> pic.ai = pro.hdrMapping : null;   // hdr_dy_tone -> ai_contrast_sw
        r.hal.log.clear();
        pic.log.clear();
        if (impl.contains(FeatureId.PICTURE_ANTI_RBE) && black) {
            r.set(FeatureId.PICTURE_ANTI_RBE, "on");
            ok(at + "option off: rainbow reduction on leaves the vendor's dynamic black on, no 172 from Lumen",
                    r.hal.black == 1 && !has(r.hal.log, "setDynamicBlackType"));
            r.set(FeatureId.PICTURE_ANTI_RBE, "off");
        }
        if (!link && impl.contains(FeatureId.PICTURE_HDR_MAPPING) && ai) {
            pro.hdrType = 1;
            pro.hdrMapping = 0;
            pic.log.clear();
            r.set(FeatureId.PICTURE_HDR_MAPPING, "on");
            ok(at + "option off: tone mapping on leaves the AI contrast as it is (no vendor link), no 156 from Lumen",
                    pro.hdrMapping == 1 && pic.ai == 0 && !has(pic.log, "toggleAIContrast"));
            r.set(FeatureId.PICTURE_HDR_MAPPING, "off");
            pro.hdrType = 0;
        }
        r.hal.log.clear();
        pic.log.clear();
        pro.log.clear();
        ok(at + "option off: a reload check reads and writes nothing", checkAll(r, pic, pro) == org.lumen.aipq.PictureHold.SKIPPED
                && !has(pic.log, "getAIContrastStatus") && !has(r.hal.log, "getDynamicBlackType") && !has(pro.log, "getUcdLevel"));
        // the user's values, then the option on: they are held as they are on screen
        r.hal.black = black ? 1 : 0;
        r.hal.dbLevel = Hal.DYNAMIC_BLACK_HIGH;
        pic.ai = 0;
        pro.ucd = 2;
        r.hal.dynContrast = true;
        pro.hdrType = 0;
        ok(at + "option on: stored and read back", r.set(row, "on").kind == ResultKind.DONE
                && Integer.valueOf(1).equals(store.get(org.lumen.aipq.PictureHold.OPTION)) && "on".equals(r.read().get(row)));
        ok(at + "option on: every offered setting held as on screen, the level too", (!ai || Integer.valueOf(0).equals(store.get("ai_contrast#0")))
                && (!local || Integer.valueOf(2).equals(store.get("local_contrast#0")))
                && (!dyn || Integer.valueOf(1).equals(store.get("dynamic_contrast#0")))
                && (!black || Integer.valueOf(1).equals(store.get("dynamic_black#0")))
                && (!level || Integer.valueOf(Hal.DYNAMIC_BLACK_HIGH).equals(store.get("dynamic_black#1")))
                && (ai || !store.containsKey("ai_contrast#0")) && (local || !store.containsKey("local_contrast#0")));
        // the vendor loads another key (picture mode, signal, input): one check puts every held value back
        pic.ai = 1;
        pro.ucd = 0;
        r.hal.dynContrast = false;
        r.hal.black = 0;
        r.hal.dbLevel = 0;                                       // the database default: shown low
        pic.log.clear();
        pro.log.clear();
        r.hal.log.clear();
        int res = checkAll(r, pic, pro);
        ok(at + "a reload check: every moved setting written back with its stock call and read back", res == org.lumen.aipq.PictureHold.WRITTEN
                && (!ai || pic.ai == 0 && has(pic.log, "toggleAIContrast(0,0)"))
                && (!local || pro.ucd == 2 && has(pro.log, "45 setUcdLevel(0,2)"))
                && (!dyn || r.hal.dynContrast && has(r.hal.log, "setTvDynamicContrastEnable(0,true)"))
                && (!black || r.hal.black == 1 && has(r.hal.log, "setDynamicBlackType(1)"))
                && (!level || r.hal.dbLevel == Hal.DYNAMIC_BLACK_HIGH && has(r.hal.log, "setDynamicBlackLevel(3)")));
        pic.log.clear();
        pro.log.clear();
        r.hal.log.clear();
        ok(at + "a reload check with everything as held: nothing written", checkAll(r, pic, pro) == org.lumen.aipq.PictureHold.SAME
                && !has(pic.log, "toggleAIContrast") && !has(pro.log, "setUcdLevel") && !has(r.hal.log, "setDynamicBlack")
                && !has(r.hal.log, "setTvDynamicContrastEnable"));
        // IMAX Enhanced (picture mode 2 on HDR10): the vendor turned the contrast processing off for the IMAX cube; a
        // reload check leaves it so (stock hides these rows there), the held values come back once IMAX is off
        int before = r.hal.picMode;
        r.hal.picMode = ProPictureSequences.MODE_IMAX;
        pro.hdrType = 1;
        pic.ai = 1;
        pro.ucd = 0;
        r.hal.dynContrast = false;
        r.hal.black = 0;
        pic.log.clear();
        pro.log.clear();
        r.hal.log.clear();
        ok(at + "IMAX Enhanced: a reload check writes none of the held settings over the IMAX picture",
                checkAll(r, pic, pro) == org.lumen.aipq.PictureHold.SKIPPED && !has(pic.log, "toggleAIContrast")
                && !has(pro.log, "setUcdLevel") && !has(r.hal.log, "setDynamicBlack") && !has(r.hal.log, "setTvDynamicContrastEnable"));
        r.hal.picMode = before;
        pic.log.clear();
        pro.log.clear();
        r.hal.log.clear();
        res = checkAll(r, pic, pro);
        ok(at + "IMAX off: the next check puts the held values back", res == org.lumen.aipq.PictureHold.WRITTEN
                && (!local || pro.ucd == 2) && (!dyn || r.hal.dynContrast) && (!black || r.hal.black == 1));
        pro.hdrType = 0;
        checkAll(r, pic, pro);
        // the last change on a setting's own row is the value held everywhere
        if (local) {
            ok(at + "the user's local contrast change is held", r.set(FeatureId.PICTURE_LOCAL_CONTRAST, "high").kind == ResultKind.DONE
                    && Integer.valueOf(3).equals(store.get("local_contrast#0")));
            pro.ucd = 0;
            checkAll(r, pic, pro);
            ok(at + "  and put back after a reload", pro.ucd == 3);
        }
        if (dyn) {
            ok(at + "the user's dynamic contrast change is held", r.set(FeatureId.PICTURE_DYNAMIC_CONTRAST, "off").kind == ResultKind.DONE
                    && Integer.valueOf(0).equals(store.get("dynamic_contrast#0")));
            r.hal.dynContrast = true;
            checkAll(r, pic, pro);
            ok(at + "  and put back after a reload", !r.hal.dynContrast);
        }
        if (ai) {
            ok(at + "the user's AI contrast change is held", r.set(FeatureId.PICTURE_AI_CONTRAST, "on").kind == ResultKind.DONE
                    && Integer.valueOf(1).equals(store.get("ai_contrast#0")));
            pic.ai = 0;
            checkAll(r, pic, pro);
            ok(at + "  and put back after a reload", pic.ai == 1);
            r.set(FeatureId.PICTURE_AI_CONTRAST, "off");
        }
        if (level) {
            ok(at + "the user's dynamic black level change is held", r.set(FeatureId.PICTURE_DB_LEVEL, "low").kind == ResultKind.DONE
                    && Integer.valueOf(Hal.DYNAMIC_BLACK_LOW).equals(store.get("dynamic_black#1")));
            r.hal.dbLevel = Hal.DYNAMIC_BLACK_HIGH;
            checkAll(r, pic, pro);
            ok(at + "  and put back after a reload", r.hal.dbLevel == Hal.DYNAMIC_BLACK_LOW);
        }
        // HDR10: the same values hold, the AI contrast and local contrast rows stay; HLG / Dolby Vision: stock
        pro.hdrType = 1;
        MenuState st = r.read();
        ok(at + "option on, HDR10: the AI contrast and local contrast rows stay", (!ai || !st.hidden(FeatureId.PICTURE_AI_CONTRAST))
                && (!local || !st.hidden(FeatureId.PICTURE_LOCAL_CONTRAST)));
        pic.ai = 1;
        pro.ucd = 0;
        checkAll(r, pic, pro);
        ok(at + "option on, HDR10: the SDR values put back (one value for SDR and HDR)", (!ai || pic.ai == 0) && (!local || pro.ucd == 3));
        if (local) ok(at + "option on, HDR10: the local contrast row takes a value", r.set(FeatureId.PICTURE_LOCAL_CONTRAST, "low").kind
                == ResultKind.DONE && Integer.valueOf(1).equals(store.get("local_contrast#0")));
        for (int t : new int[]{2, 4, 6}) {
            pro.hdrType = t;
            pic.ai = 1;
            pro.ucd = 0;
            r.hal.dynContrast = true;
            pic.log.clear();
            pro.log.clear();
            r.hal.log.clear();
            ok(at + "option on, HDR type " + t + ": nothing written, the rows as stock", checkAll(r, pic, pro) == org.lumen.aipq.PictureHold.SKIPPED
                    && !has(pic.log, "toggleAIContrast") && !has(pro.log, "setUcdLevel") && !has(r.hal.log, "setTvDynamicContrastEnable")
                    && (!ai || r.read().hidden(FeatureId.PICTURE_AI_CONTRAST) != stockKeepsAi(m, firmware)));
        }
        pro.hdrType = 0;
        r.hal.dynContrast = false;
        pic.ai = 0;
        pro.ucd = 1;
        // the vendor links with the option on: the held value back right after the user's switch
        if (impl.contains(FeatureId.PICTURE_ANTI_RBE) && black) {
            r.hal.black = 1;
            pic.onRbe = () -> r.hal.black = pic.rbe == 1 ? 1 : 0;
            r.set(impl.contains(FeatureId.PICTURE_DB_SWITCH) ? FeatureId.PICTURE_DB_SWITCH : FeatureId.PICTURE_DYNAMIC_BLACK, "off");   // held: off
            r.hal.log.clear();
            boolean done = r.set(FeatureId.PICTURE_ANTI_RBE, "on").kind == ResultKind.DONE;
            ok(at + "option on: rainbow reduction on keeps the dynamic black off (172(0) after the switch, 174 read back)",
                    done && pic.rbe == 1 && r.hal.black == 0 && has(r.hal.log, "setDynamicBlackType(0)"));
            r.set(FeatureId.PICTURE_ANTI_RBE, "off");
            for (int refused : Sequences.NO_DYNAMIC_BLACK_MODES) {
                r.hal.picMode = refused;
                r.hal.log.clear();
                r.set(FeatureId.PICTURE_ANTI_RBE, "on");
                ok(at + "option on, mode " + refused + " (dynamic black refused): no 172 from the option",
                        !has(r.hal.log, "setDynamicBlackType"));
                r.set(FeatureId.PICTURE_ANTI_RBE, "off");
            }
            r.hal.picMode = pageMode(r);
            r.hal.black = 2;                                       // a value the stock switch never writes
            pic.onRbe = null;
            r.hal.log.clear();
            checkAll(r, pic, pro);
            ok(at + "option on: a 174 value other than 0 / 1 is left to the vendor", r.hal.black == 2
                    && !has(r.hal.log, "setDynamicBlackType"));
            r.hal.black = 0;
        }
        pic.onRbe = null;
        if (impl.contains(FeatureId.PICTURE_HDR_MAPPING) && ai) {
            pro.hdrType = 1;
            pro.hdrMapping = 0;
            pic.ai = 0;
            pic.log.clear();
            boolean done = r.set(FeatureId.PICTURE_HDR_MAPPING, "on").kind == ResultKind.DONE;
            ok(at + (link ? "option on: tone mapping on keeps the AI contrast off (156(0,0) after 174, 157 read back)"
                    : "option on: tone mapping on, the AI contrast stays off by itself (no vendor link): 157 read back, no 156"),
                    done && pro.hdrMapping == 1 && pic.ai == 0 && has(pic.log, "toggleAIContrast(0,0)") == link);
            pro.hdrMapping = 1;
            pic.ai = 0;
            r.hdmi.onGameState = () -> pro.hdrMapping = 0;            // the vendor drops the tone mapping on the switch
            r.set(FeatureId.GAME_MODE, "on");
            ok(at + "option on: the game mode switch re-sends the tone mapping and keeps the AI contrast off",
                    pro.hdrMapping == 1 && pic.ai == 0);
            r.hdmi.onGameState = null;
            r.set(FeatureId.GAME_MODE, "off");
            pro.hdrType = 0;
        }
        pro.onHdrMapping = null;
        if (ai) {
            pic.takes = false;
            pic.ai = 1;
            ok(at + "a write the vendor does not take reads back as failed", checkAll(r, pic, pro) == org.lumen.aipq.PictureHold.FAILED);
            pic.takes = true;
        }
        // option off: the held values forgotten, nothing read or written any more
        ok(at + "option off: stored, the held values forgotten", r.set(row, "off").kind == ResultKind.DONE
                && Integer.valueOf(0).equals(store.get(org.lumen.aipq.PictureHold.OPTION))
                && store.entrySet().stream().filter(e -> e.getKey().contains("#")).allMatch(e -> e.getValue() == Integer.MIN_VALUE));
        pic.ai = 1;
        pic.log.clear();
        ok(at + "option off: a reload check does nothing", checkAll(r, pic, pro) == org.lumen.aipq.PictureHold.SKIPPED && pic.ai == 1
                && !has(pic.log, "getAIContrastStatus"));
        pro.hdrType = 1;
        ok(at + "option off, HDR10: the AI contrast and local contrast rows as stock again",
                (!ai || r.read().hidden(FeatureId.PICTURE_AI_CONTRAST) != stockKeepsAi(m, firmware))
                && (!local || r.read().hidden(FeatureId.PICTURE_LOCAL_CONTRAST)));
        pro.hdrType = 0;
        // the one-time move from the older options: on, nothing held yet: the first check holds the screen, writes nothing
        store.put(org.lumen.aipq.PictureHold.OPTION, 1);
        pic.ai = 1;
        pic.log.clear();
        ok(at + "moved option, nothing held: the first check holds what is on screen and writes nothing",
                checkAll(r, pic, pro) == org.lumen.aipq.PictureHold.SAME && !has(pic.log, "toggleAIContrast")
                && (!ai || Integer.valueOf(1).equals(store.get("ai_contrast#0"))));
        PictureHolds.use(null);
        ok(at + "no store: the option reads off and does not take a value", "off".equals(r.read().get(row))
                && r.set(row, "on").kind != ResultKind.DONE);
        PictureHolds.use(new org.lumen.aipq.PictureHold.Store() {        // a store that does not take the value
            @Override public int get(String key, int none) { return none; }

            @Override public boolean put(String key, int value) { return false; }
        });
        ok(at + "a store that does not take the value: the row write fails", r.set(row, "on").kind != ResultKind.DONE);
        PictureHolds.use(null);
    }

    /** The triggers: event 5 picturemode, event 0 status:3, the screen on (boot too), each two checks; option off none. */
    static void keepTriggers() {
        java.util.Map<String, Integer> store = keepStore();
        org.lumen.aipq.PictureHold h = PictureHolds.hold();
        List<Long> later = new ArrayList<>();
        h.onTvEvent(5, "picturemode:35", later::add);
        h.screenOn(later::add);
        ok("hold: option off (stock): no checks scheduled", later.isEmpty());
        store.put(org.lumen.aipq.PictureHold.OPTION, 1);
        h.onTvEvent(5, "picturemode:35", later::add);
        ok("hold: a picture mode event schedules the checks at 300 and 1500 ms", later.equals(List.of(300L, 1500L)));
        later.clear();
        h.onTvEvent(0, "status:3", later::add);
        h.screenOn(later::add);
        ok("hold: a stable signal and the screen on schedule them too", later.size() == 4);
        later.clear();
        h.onTvEvent(0, "status:1", later::add);
        h.onTvEvent(1, "picturemode:35", later::add);
        h.onTvEvent(5, null, later::add);
        ok("hold: other events are not triggers", later.isEmpty());
        PictureHolds.use(null);
    }

    /** A picture mode of the model the dynamic black row writes in (not AI 10, not IMAX, not a refused one). */
    static int blackMode(Mt9681FeaturesTest.Rig r) {
        for (int mode : r.hal.menu.pictureModes()) {
            if (mode != 10 && mode != ProPictureSequences.MODE_IMAX && Sequences.dynamicBlackAllowed(mode)) return mode;
        }
        return r.hal.menu.pictureModes()[0];
    }

    /** Runs the rig's timers (the 3D read-back, the watch, its read after Off) until none is left, at most n rounds. */
    static void drain(Mt9681FeaturesTest.Rig r, int n) {
        for (int i = 0; i < n && !r.host.timers.isEmpty(); i++) r.host.tick();
    }

    /**
     * Turn off DBLE in 3D (org.lumen.aipq.ThreeDBlack over PictureHoldTable): the row where the model has the 3D row and
     * the dynamic black switch, off by default = stock (3D on and off, DBLE as the vendor has it, no 172 from Lumen).
     * On: 3D for glasses switches DBLE off with the row's own 172(0), read back; its end (Off on the 3D row, the video
     * ended, the vendor closed it) gives back the switch and the level on the same input, picture mode and video type
     * only; "as 2D" is no glasses 3D; the user's own DBLE in 3D stays; with Same contrast and DBLE everywhere on, no DBLE
     * write in 3D and the 3D off never held.
     */
    static void dbleOff3d(String m, String firmware) throws Exception {
        java.util.Map<String, Integer> store = keepStore();
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m, pic, pro, null, firmware);
        String at = m + (firmware.isEmpty() ? "" : " " + firmware) + ", DBLE in 3D: ";
        FeatureId row = FeatureId.PICTURE_DBLE_OFF_3D;
        Set<FeatureId> impl = r.f.implemented();
        boolean page = impl.contains(FeatureId.PICTURE_DB_SWITCH), level = impl.contains(FeatureId.PICTURE_DB_LEVEL);
        boolean has = impl.contains(FeatureId.PICTURE_3D) && (page || impl.contains(FeatureId.PICTURE_DYNAMIC_BLACK));
        ok(at + "the row " + (has ? "is" : "is not") + " the model's (3D and the dynamic black switch)", impl.contains(row) == has);
        if (!has) {
            ok(at + "no row: the option is refused", r.set(row, "on").kind != ResultKind.DONE);
            PictureHolds.use(null);
            return;
        }
        FeatureId dbRow = page ? FeatureId.PICTURE_DB_SWITCH : FeatureId.PICTURE_DYNAMIC_BLACK;
        String sbs = "sbs";
        r.hal.picMode = blackMode(r);
        r.td.picture = r.hal.picMode;
        r.hal.black = 1;
        r.hal.dbLevel = Hal.DYNAMIC_BLACK_HIGH;
        ok(at + "off by default (stock)", "off".equals(r.read().get(row)));
        r.clear();
        r.set3d(sbs);
        ok(at + "off: 3D on, DBLE stays on, no 172 from Lumen", r.td.format == ThreeDHal.FORMAT_SBS && r.hal.black == 1
                && !has(r.hal.log, "setDynamicBlackType"));
        r.clear();
        r.set3d("off");
        drain(r, 3);
        ok(at + "off: 3D off, nothing written", r.hal.black == 1 && !has(r.hal.log, "setDynamicBlackType"));
        // on: off with the row's own call at the start of glasses 3D, back with its level at the end
        ok(at + "on: stored and read back", r.set(row, "on").kind == ResultKind.DONE
                && Integer.valueOf(1).equals(store.get(org.lumen.aipq.ThreeDBlack.OPTION)) && "on".equals(r.read().get(row)));
        r.clear();
        r.set3d(sbs);
        int key = r.td.log.indexOf("getCurrentInputSource()"), off = r.hal.log.indexOf("setDynamicBlackType(0)");
        ok(at + "3D side by side: DBLE off with the row's 172(0), 174 read back", r.td.format == ThreeDHal.FORMAT_SBS
                && r.hal.black == 0 && off >= 0 && r.hal.log.lastIndexOf("getDynamicBlackType()") > off);
        ok(at + "  the key read: input (4), picture mode (34), video type (78)", key >= 0 && has(r.hal.log, "getPictureMode(0)")
                && has(pro.log, "getHdrType"));
        ok(at + "  the level left as it is, an open menu reads again", r.hal.dbLevel == Hal.DYNAMIC_BLACK_HIGH
                && !has(r.hal.log, "setDynamicBlackLevel") && r.host.log.contains("menu changed"));
        r.clear();
        r.read();
        ok(at + "a menu read in the same 3D: no DBLE write", !has(r.hal.log, "setDynamicBlack"));
        if (level) r.hal.dbLevel = Hal.DYNAMIC_BLACK_LOW;                 // a vendor that drops the level with the switch
        r.clear();
        r.set3d("off");
        ok(at + "3D off: DBLE back on with 172(1)" + (level ? " and the high level with 173(3)" : "") + ", read back",
                r.hal.black == 1 && r.hal.log.contains("setDynamicBlackType(1)") && (!level || r.hal.dbLevel == Hal.DYNAMIC_BLACK_HIGH
                && r.hal.log.contains("setDynamicBlackLevel(3)")));
        drain(r, 3);
        r.clear();
        r.set3d("sbs_2d");
        ok(at + "3D as 2D (no glasses): DBLE stays on", r.td.to2d && r.hal.black == 1 && !has(r.hal.log, "setDynamicBlackType"));
        r.set3d("off");
        drain(r, 3);
        // the watch: the video ends, Lumen sends Off, DBLE back after the vendor's black frame
        r.set3d("tb");
        ok(at + "3D top and bottom: DBLE off", r.hal.black == 0);
        r.td.video = false;
        r.clear();
        drain(r, 4);
        ok(at + "the video ends: the watch sends Off, DBLE back on", r.td.format == ThreeDHal.FORMAT_OFF && r.hal.black == 1
                && r.td.log.contains("enable3D(1)") && r.hal.log.contains("setDynamicBlackType(1)"));
        r.td.video = true;
        // the vendor ends 3D itself (signal loss, HDR): the watch sees it, DBLE back
        r.set3d(sbs);
        r.td.format = ThreeDHal.FORMAT_OFF;
        r.clear();
        drain(r, 3);
        ok(at + "the vendor ends 3D itself: DBLE back on", r.hal.black == 1 && r.hal.log.contains("setDynamicBlackType(1)"));
        // per key: 3D ended by an input change; given back only on its own input, at the next trigger there
        r.set3d(sbs);
        r.td.format = ThreeDHal.FORMAT_OFF;
        r.td.source = 23;                                                // another input: its own DBLE (off there)
        r.clear();
        drain(r, 3);
        ok(at + "3D ended on another input: nothing written there", r.hal.black == 0 && !has(r.hal.log, "setDynamicBlackType"));
        r.td.source = 0;
        r.clear();
        // X50AiPq's trigger: this option alone has work (DBLE owed back), so a stable signal schedules the checks
        List<Long> checks = new ArrayList<>();
        PictureChecks.onTvEvent(0, "status:3", checks::add);
        ok(at + "  the option alone (Same contrast off, no iris light) schedules the checks of a trigger",
                !PictureHolds.on() && !IrisLight.holding() && checks.size() == org.lumen.aipq.PictureHold.CHECKS_MS.length);
        int back = PictureHoldTable.look(X50ThreeD.read(r.td), r.hal, pro, r.td);  // the trigger's look (X50AiPq.holdCheck)
        ok(at + "  back on the first input, the next trigger: DBLE given back there", back == org.lumen.aipq.PictureHold.WRITTEN
                && r.hal.black == 1);
        // the user's own DBLE in 3D wins
        r.set3d(sbs);
        ok(at + "the user switches DBLE on in 3D: done", r.set(dbRow, "on").kind == ResultKind.DONE && r.hal.black == 1);
        r.read();
        r.clear();
        r.set3d("off");
        drain(r, 3);
        ok(at + "  3D off: his DBLE stays, nothing written", r.hal.black == 1 && !has(r.hal.log, "setDynamicBlackType"));
        // the option switched on while 3D is on: DBLE off at once; off again in 3D: still given back at the end
        ok(at + "option off", r.set(row, "off").kind == ResultKind.DONE);
        r.set3d(sbs);
        ok(at + "option off: 3D on, DBLE on", r.hal.black == 1);
        ok(at + "option on in 3D: DBLE off at once", r.set(row, "on").kind == ResultKind.DONE && r.hal.black == 0);
        ok(at + "option off in 3D: DBLE stays off for this 3D", r.set(row, "off").kind == ResultKind.DONE && r.hal.black == 0);
        r.set3d("off");
        drain(r, 3);
        ok(at + "  3D off: given back all the same", r.hal.black == 1);
        r.set(row, "on");
        // a picture mode the vendor refuses the dynamic black in: left alone
        r.hal.picMode = Sequences.NO_DYNAMIC_BLACK_MODES[0];
        r.clear();
        r.set3d(sbs);
        ok(at + "a picture mode the vendor refuses DBLE in: no 172", r.hal.black == 1 && !has(r.hal.log, "setDynamicBlackType"));
        r.set3d("off");
        drain(r, 3);
        r.hal.picMode = blackMode(r);
        // Same contrast and DBLE everywhere next to it: no DBLE write in 3D, the 3D off never held
        if (impl.contains(FeatureId.PICTURE_KEEP_CONTRAST)) {
            pro.hdrType = 0;
            ok(at + "hold on: DBLE held on", r.set(FeatureId.PICTURE_KEEP_CONTRAST, "on").kind == ResultKind.DONE
                    && Integer.valueOf(1).equals(store.get("dynamic_black#0")));
            r.set3d(sbs);
            r.clear();
            checkAll(r, pic, pro);
            ok(at + "  a hold check in 3D: DBLE not written back on", r.hal.black == 0 && !has(r.hal.log, "setDynamicBlackType")
                    && r.td.log.contains("getCurrent3DFormat()"));
            r.set(dbRow, "on");
            r.set(dbRow, "off");
            ok(at + "  the user's DBLE change in 3D is not the value everywhere", Integer.valueOf(1).equals(store.get("dynamic_black#0")));
            r.set3d("off");
            drain(r, 3);
            ok(at + "  3D off: DBLE back on, still held on", r.hal.black == 1 && Integer.valueOf(1).equals(store.get("dynamic_black#0")));
            r.set(FeatureId.PICTURE_KEEP_CONTRAST, "off");
            r.set3d(sbs);
            r.set(FeatureId.PICTURE_KEEP_CONTRAST, "on");
            ok(at + "hold switched on in 3D: DBLE not held yet", store.getOrDefault("dynamic_black#0", Integer.MIN_VALUE)
                    == Integer.MIN_VALUE && r.hal.black == 0);
            checkAll(r, pic, pro);
            ok(at + "  a check in 3D holds nothing", store.getOrDefault("dynamic_black#0", Integer.MIN_VALUE) == Integer.MIN_VALUE);
            r.set3d("off");
            drain(r, 3);
            ok(at + "  3D off: given back first, then held as on (never the 3D off)", r.hal.black == 1
                    && Integer.valueOf(1).equals(store.get("dynamic_black#0")));
            // this option off, the hold on: the user's own DBLE off for the glasses stays for the 3D, the held value after
            r.set(row, "off");
            r.set3d(sbs);
            r.set(dbRow, "off");
            r.clear();
            checkAll(r, pic, pro);
            ok(at + "this option off, hold on: the user's DBLE off in 3D is left alone", r.hal.black == 0
                    && !has(r.hal.log, "setDynamicBlackType") && Integer.valueOf(1).equals(store.get("dynamic_black#0")));
            r.set3d("off");
            drain(r, 3);
            ok(at + "  3D off: the held DBLE back on at once", r.hal.black == 1 && r.hal.log.contains("setDynamicBlackType(1)"));
            r.set(row, "on");
            r.set(FeatureId.PICTURE_KEEP_CONTRAST, "off");
        }
        ok(at + "option off: stored", r.set(row, "off").kind == ResultKind.DONE && "off".equals(r.read().get(row)));
        PictureHolds.use(null);
        ok(at + "no store: reads off, takes nothing", "off".equals(r.read().get(row)) && r.set(row, "on").kind != ResultKind.DONE);
    }

    /**
     * Turn off rainbow reduction in 3D (org.lumen.aipq.ThreeDBlack.antiRbe over PictureHoldTable.rbe3d, the engine of Turn
     * off DBLE in 3D): the row where the model has the 3D row and the rainbow reduction row, off by default = stock (3D on
     * and off, the rainbow reduction as the vendor has it, no 205 from Lumen). On: 3D for glasses switches it off with
     * the row's own 205(0), 203 read back, the colour temperature and the dynamic black kept through the vendor's links;
     * its end (Off, the video watch, the vendor, another input: one value for every input) gives it back with 205(1) and,
     * on TITAN, the mode as it was; "as 2D" is no glasses 3D; the user's own switch in 3D stays; a trigger and the boot
     * after a restart in 3D give it back; with Turn off DBLE in 3D on too, each gives back its own.
     */
    static void rbeOff3d(String m) throws Exception {
        java.util.Map<String, Integer> store = keepStore();
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m, pic, pro);
        String at = m + ", rainbow reduction in 3D: ";
        FeatureId row = FeatureId.PICTURE_ANTI_RBE_OFF_3D;
        Set<FeatureId> impl = r.f.implemented();
        boolean has = impl.contains(FeatureId.PICTURE_3D) && impl.contains(FeatureId.PICTURE_ANTI_RBE);
        ok(at + "the row " + (has ? "is" : "is not") + " the model's (3D and rainbow reduction)", impl.contains(row) == has);
        if (!has) {
            ok(at + "no row: the option is refused", r.set(row, "on").kind != ResultKind.DONE);
            PictureHolds.use(null);
            return;
        }
        boolean mode = impl.contains(FeatureId.PICTURE_ANTI_RBE_MODE);
        boolean black = impl.contains(FeatureId.PICTURE_DYNAMIC_BLACK) || impl.contains(FeatureId.PICTURE_DB_SWITCH);
        String sbs = "sbs";
        r.hal.picMode = blackMode(r);
        r.td.picture = r.hal.picMode;
        boolean temp = impl.contains(FeatureId.PICTURE_COLOR_TEMP) && ProPictureSequences.colorTempAllowed(r.hal.picMode);
        pic.rbe = 1;
        pic.rbeMode = PictureHal.RBE_ENHANCED;
        r.hal.black = 1;
        pro.lightMode = 24;                                               // D65
        // the vendor's links of the switch (xgimipq.db settings_t_chain): the dynamic black follows it, the colour
        // temperature goes back to standard
        pic.onRbe = () -> {
            r.hal.black = pic.rbe;
            pro.lightMode = 0;
        };
        ok(at + "off by default (stock)", "off".equals(r.read().get(row)));
        pic.log.clear();
        r.set3d(sbs);
        ok(at + "off: 3D on, rainbow reduction stays on, no 205 from Lumen", r.td.format == ThreeDHal.FORMAT_SBS
                && pic.rbe == 1 && !has(pic.log, "setRainbowReduction"));
        r.set3d("off");
        drain(r, 3);
        ok(at + "off: 3D off, nothing written", pic.rbe == 1 && !has(pic.log, "setRainbowReduction"));
        // on: off with the row's own call at the start of glasses 3D, back exactly at the end
        ok(at + "on: stored under its own key and read back", r.set(row, "on").kind == ResultKind.DONE
                && Integer.valueOf(1).equals(store.get(org.lumen.aipq.ThreeDBlack.RBE_OPTION))
                && !store.containsKey(org.lumen.aipq.ThreeDBlack.OPTION) && "on".equals(r.read().get(row)));
        r.clear();
        pic.log.clear();
        pro.log.clear();
        r.set3d(sbs);
        int off = pic.log.indexOf("setRainbowReductionStatus(0)");
        ok(at + "3D side by side: rainbow reduction off with the row's 205(0), 203 read back", r.td.format == ThreeDHal.FORMAT_SBS
                && pic.rbe == 0 && off >= 0 && pic.log.lastIndexOf("getRainbowReductionStatus()") > off);
        ok(at + "  the mode left as it is" + (mode ? " (204 read, no 206)" : " (no mode row: 204 not read)"),
                pic.rbeMode == PictureHal.RBE_ENHANCED && !has(pic.log, "setRainbowReductionLevel")
                && has(pic.log, "getRainbowReductionLevel()") == mode);
        ok(at + "  the colour temperature " + (temp ? "kept (4(24) after the switch)" : "not written (no row here)"),
                temp ? pro.lightMode == 24 && has(pro.log, "4 setDlpLumensMode(24)") : !has(pro.log, "setDlpLumensMode"));
        ok(at + "  the dynamic black " + (black ? "kept through the vendor link (172(1) after the switch)" : "not written (no row)"),
                black ? r.hal.black == 1 && r.hal.log.contains("setDynamicBlackType(1)") : !has(r.hal.log, "setDynamicBlackType"));
        ok(at + "  an open menu reads again", r.host.log.contains("menu changed"));
        pic.log.clear();
        r.read();
        ok(at + "a menu read in the same 3D: no rainbow reduction write", !has(pic.log, "setRainbowReduction")
                && "off".equals(r.read().get(FeatureId.PICTURE_ANTI_RBE)));
        if (mode) pic.rbeMode = PictureHal.RBE_STANDARD;                  // a vendor that drops the mode with the switch
        pic.log.clear();
        r.clear();
        r.set3d("off");
        ok(at + "3D off: rainbow reduction back on with 205(1)" + (mode ? " and the enhanced mode with 206(1)" : "") + ", read back",
                pic.rbe == 1 && pic.log.contains("setRainbowReductionStatus(1)") && pic.rbeMode == PictureHal.RBE_ENHANCED
                && (!mode || pic.log.indexOf("setRainbowReductionStatus(1)") < pic.log.indexOf("setRainbowReductionLevel(1)")));
        ok(at + "  the colour temperature and the dynamic black as before 3D", pro.lightMode == (temp ? 24 : 0)
                && r.hal.black == 1);
        drain(r, 3);
        pic.log.clear();
        r.set3d("sbs_2d");
        ok(at + "3D as 2D (no glasses): rainbow reduction stays on", r.td.to2d && pic.rbe == 1 && !has(pic.log, "setRainbowReduction"));
        r.set3d("off");
        drain(r, 3);
        // the watch: the video ends, Lumen sends Off, rainbow reduction back after the vendor's black frame
        r.set3d("tb");
        ok(at + "3D top and bottom: rainbow reduction off", pic.rbe == 0);
        r.td.video = false;
        pic.log.clear();
        r.clear();
        drain(r, 4);
        ok(at + "the video ends: the watch sends Off, rainbow reduction back on", r.td.format == ThreeDHal.FORMAT_OFF
                && pic.rbe == 1 && r.td.log.contains("enable3D(1)") && pic.log.contains("setRainbowReductionStatus(1)"));
        r.td.video = true;
        // the vendor ends 3D itself on an input change: one value for every input, given back there at once
        r.set3d(sbs);
        r.td.format = ThreeDHal.FORMAT_OFF;
        r.td.source = 23;
        pic.log.clear();
        drain(r, 3);
        ok(at + "the vendor ends 3D on another input: rainbow reduction back on there", pic.rbe == 1
                && pic.log.contains("setRainbowReductionStatus(1)"));
        r.td.source = 0;
        // a trigger with only this option at work (rainbow reduction owed): the checks, the look gives it back
        r.set3d(sbs);
        r.td.format = ThreeDHal.FORMAT_OFF;                               // 3D gone, no watch read yet
        List<Long> checks = new ArrayList<>();
        PictureChecks.onTvEvent(0, "status:3", checks::add);
        ok(at + "  owed, the option alone (no other option on): a stable signal schedules the checks",
                !PictureHolds.on() && !PictureHolds.threeD().active() && !IrisLight.holding()
                && checks.size() == org.lumen.aipq.PictureHold.CHECKS_MS.length);
        int back = PictureHoldTable.lookRbe(X50ThreeD.read(r.td), r.hal, pic, pro, r.td);   // X50AiPq.holdCheck's look
        ok(at + "  the trigger's look gives it back", back == org.lumen.aipq.PictureHold.WRITTEN && pic.rbe == 1);
        drain(r, 3);
        // the app restarted (or the projector went off) in 3D: a new engine over the same store gives it back at the boot
        r.set3d(sbs);
        ok(at + "3D on again: off", pic.rbe == 0);
        java.util.Map<String, Integer> kept = new java.util.HashMap<>(store);
        PictureHolds.use(new org.lumen.aipq.PictureHold.Store() {
            @Override public int get(String key, int none) { return kept.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) { kept.put(key, value); return true; }
        });
        r.td.format = ThreeDHal.FORMAT_OFF;                               // the boot shows 2D
        checks.clear();
        PictureChecks.screenOn(checks::add);
        ok(at + "the boot after 3D: the checks run (owed in the store)", checks.size() == org.lumen.aipq.PictureHold.CHECKS_MS.length);
        back = PictureHoldTable.lookRbe(X50ThreeD.read(r.td), r.hal, pic, pro, r.td);
        ok(at + "  the first look gives it back", back == org.lumen.aipq.PictureHold.WRITTEN && pic.rbe == 1);
        ok(at + "  a second look writes nothing", PictureHoldTable.lookRbe(X50ThreeD.read(r.td), r.hal, pic, pro, r.td)
                == org.lumen.aipq.PictureHold.SKIPPED);
        r.set3d("off");
        drain(r, 3);
        // a picture mode where stock refuses the dynamic black row (PC, office, HDR Vivid): the switch alone, the vendor's
        // own link moves the dynamic black, Lumen sends no 172 there
        int refused = -1;
        for (int pm : r.hal.menu.pictureModes()) if (!Sequences.dynamicBlackAllowed(pm)) { refused = pm; break; }
        if (black && refused >= 0) {
            r.hal.picMode = refused;
            r.td.picture = refused;
            r.hal.log.clear();
            r.set3d(sbs);
            ok(at + "picture mode " + refused + " (no dynamic black row there): off in 3D, no 172 from Lumen", pic.rbe == 0
                    && !has(r.hal.log, "setDynamicBlackType"));
            r.set3d("off");
            drain(r, 3);
            ok(at + "  back on at the end, still no 172", pic.rbe == 1 && !has(r.hal.log, "setDynamicBlackType"));
            r.hal.picMode = blackMode(r);
            r.td.picture = r.hal.picMode;
            r.hal.black = 1;
            pro.lightMode = 24;                                           // the vendor link's standard there: D65 again
        }
        // the user's own rainbow reduction in 3D wins
        r.set3d(sbs);
        ok(at + "the user switches rainbow reduction on in 3D: done", r.set(FeatureId.PICTURE_ANTI_RBE, "on").kind == ResultKind.DONE
                && pic.rbe == 1);
        r.read();
        pic.log.clear();
        r.set3d("off");
        drain(r, 3);
        ok(at + "  3D off: his rainbow reduction stays, nothing written", pic.rbe == 1 && !has(pic.log, "setRainbowReduction"));
        // the option switched on while 3D is on: off at once; off again in 3D: still given back at the end
        ok(at + "option off", r.set(row, "off").kind == ResultKind.DONE);
        r.set3d(sbs);
        ok(at + "option off: 3D on, rainbow reduction on", pic.rbe == 1);
        ok(at + "option on in 3D: off at once", r.set(row, "on").kind == ResultKind.DONE && pic.rbe == 0);
        ok(at + "option off in 3D: stays off for this 3D", r.set(row, "off").kind == ResultKind.DONE && pic.rbe == 0);
        r.set3d("off");
        drain(r, 3);
        ok(at + "  3D off: given back all the same", pic.rbe == 1);
        // Turn off DBLE in 3D next to it: each gives back its own
        if (impl.contains(FeatureId.PICTURE_DBLE_OFF_3D)) {
            r.set(row, "on");
            r.set(FeatureId.PICTURE_DBLE_OFF_3D, "on");
            r.hal.dbLevel = Hal.DYNAMIC_BLACK_HIGH;
            r.set3d(sbs);
            ok(at + "both options: 3D on, DBLE and rainbow reduction off", r.hal.black == 0 && pic.rbe == 0);
            r.set3d("off");
            drain(r, 3);
            ok(at + "  3D off: both back on, the DBLE level as before", r.hal.black == 1 && pic.rbe == 1
                    && r.hal.dbLevel == Hal.DYNAMIC_BLACK_HIGH);
            r.set(FeatureId.PICTURE_DBLE_OFF_3D, "off");
        }
        ok(at + "option off: stored", r.set(row, "off").kind == ResultKind.DONE && "off".equals(r.read().get(row)));
        pic.onRbe = null;
        PictureHolds.use(null);
        ok(at + "no store: reads off, takes nothing", "off".equals(r.read().get(row)) && r.set(row, "on").kind != ResultKind.DONE);
    }

    /**
     * Turn off rainbow reduction in 3D where the model offers the row but the adapter has no picture client (Mt9681Features
     * takes null where there is none): the row reads nothing and the option is refused, nothing stored
     * (X50PictureRows.rbeOff3dRow guards the write as it guards the read).
     */
    /**
     * The module capabilities of the family (Lumen Core's "frames" and "dble" for the Store modules): ONE capture thread
     * (FrameHub, driven here step by step) reduces each frame in one pass to what the modules asked (stats with the peak
     * and white count, lit pixels); every module counts each frame once (a frame newer than its last); the capture
     * closes with its last client; DBLE is held per module (DbleLease): back only when the last holder lets go, an
     * (Dynamic laser) makes the others busy; the DBLE strength comes from the firmware's level row or the vendor's ini
     * (DbleStrength); the vendor's DBLE switched with its mark (DbleSwitch), a DBLE the user turned on against a hold
     * pauses Dynamic laser (no fight), one the vendor re-applied under a hold goes off again, one nobody holds is free.
     */
    /**
     * The analysis feed of Core API level 9 on the same capture (frames.feed: the picture HUD, the overlay modules): a
     * feed client alone runs the capture at the feed's pace (250 ms) and gets the numbers of a real reduction
     * (FrameFeed over the captured pixels), the thumbnails only when it asks; a stats client next to it makes the pace
     * the film's again and the feed rides on its frames at most every 250 ms; a capture with no frame answers why
     * (protected video), with the last number; the transfer comes from Core's signal read.
     */
    static void moduleFeed() throws Exception {
        long[] now = {0};
        java.util.List<String> log = new java.util.ArrayList<>();
        boolean[] secure = {false};
        java.nio.ByteBuffer px = java.nio.ByteBuffer.allocate(320 * 180 * 4);
        for (int i = 0; i < 320 * 180; i++) {                    // a grey 128 frame with one white quarter
            int v = i % 320 < 160 && i / 320 < 90 ? 255 : 128;
            px.put(i * 4, (byte) v).put(i * 4 + 1, (byte) v).put(i * 4 + 2, (byte) v).put(i * 4 + 3, (byte) 255);
        }
        FrameHub.Capture capture = new FrameHub.Capture() {
            @Override public boolean open() { return true; }

            @Override public FrameHub.Shot next(int bar, int sub, int black, int noise, int allow) {
                return next(bar, sub, black, noise, allow, FrameHub.FEED_NONE);
            }

            @Override public FrameHub.Shot next(int bar, int sub, int black, int noise, int allow, int feed) {
                log.add("capture " + bar + " feed " + feed);
                if (secure[0]) return null;
                return new FrameHub.Shot(bar >= 0 ? org.lumen.aipq.FrameStats.flat(250, 10) : null, 0, feed == FrameHub.FEED_NONE
                        ? null : org.lumen.core.FrameFeed.reduce(0, px, 320, 180, 320 * 4, feed == FrameHub.FEED_PLANES));
            }

            @Override public String refused() { return secure[0] ? "secure" : "no_video"; }

            @Override public int feedPoint() { return 8; }

            @Override public void close() {}

            @Override public int width() { return 320; }

            @Override public int height() { return 180; }
        };
        FrameHub hub = new FrameHub(capture, () -> now[0], new FrameHub.Runner() {
            @Override public void start(Runnable loop) {}

            @Override public void sleep(long ms) {}
        }, 0L);
        DbleLease lease = new DbleLease(new DbleLease.Dble() {
            @Override public void off() {}

            @Override public void back() {}
        }, Runnable::run, () -> now[0]);
        var c = new X50ModuleCaps(hub, lease, () -> now[0], o -> { }, () -> false, () -> "low", () -> "pq");
        ok("feed: a verb of frames with its pace and thumbnail size in the limits",
                java.util.Arrays.asList(c.frameVerbs()).contains("feed") && "250".equals(c.frameLimits().get("feed_ms"))
                        && "160".equals(c.frameLimits().get("feed_w")) && "90".equals(c.frameLimits().get("feed_h")));
        java.util.Map<String, Object> none = c.frames("feed", java.util.Map.of("wait_ms", 0), "hud");
        ok("feed: no frame yet: no stats, the last number 0, why, the pace and the transfer",
                !none.containsKey("hist") && Long.valueOf(0).equals(none.get("seq")) && "no_video".equals(none.get("refused"))
                        && Integer.valueOf(250).equals(none.get("feed_ms")) && "pq".equals(none.get("transfer"))
                        && Integer.valueOf(8).equals(none.get("point")) && Boolean.FALSE.equals(none.get("osd"))
                        && "8".equals(c.frameLimits().get("feed_point")));
        ok("feed: a feed client alone runs the capture at the feed's pace", hub.pace() == FrameHub.FEED_MS);
        hub.step();
        java.util.Map<String, Object> f = c.frames("feed", java.util.Map.of("wait_ms", 0), "hud");
        int[] hist = (int[]) f.get("hist");
        ok("feed: the numbers of the one capture (no FrameStats pass, no thumbnails unasked)",
                log.equals(java.util.List.of("capture -1 feed 1")) && Long.valueOf(1).equals(f.get("seq"))
                        && hist != null && hist.length == 256 && hist[255] == 160 * 90 && hist[128] == 320 * 180 - 160 * 90
                        && Integer.valueOf(255).equals(f.get("max")) && Integer.valueOf(255).equals(f.get("p995"))
                        && Integer.valueOf(255).equals(f.get("peak")) && Integer.valueOf(626).equals(f.get("apl"))
                        && Integer.valueOf(320 * 180).equals(f.get("pixels")) && "low".equals(f.get("dble_level"))
                        && !f.containsKey("luma") && !f.containsKey("cb"));
        ok("feed: the same feed frame is not answered twice", !c.frames("feed", java.util.Map.of("wait_ms", 0), "hud").containsKey("hist"));
        log.clear();
        now[0] = 250;
        c.frames("feed", java.util.Map.of("want", new String[] {"luma", "chroma"}, "after", 1L, "wait_ms", 0), "scope");
        java.util.Map<String, Object> bare = c.frames("feed", java.util.Map.of("want", new String[] {"luma"}, "wait_ms", 0), "scope");
        ok("feed: a frame without the thumbnails is no frame for whoever asked for them, and not counted as one",
                !bare.containsKey("hist") && Long.valueOf(0).equals(bare.get("seq")));
        hub.step();
        java.util.Map<String, Object> p = c.frames("feed", java.util.Map.of("want", new String[] {"luma", "chroma"}, "after", 1L, "wait_ms", 0), "scope");
        byte[] luma = (byte[]) p.get("luma");
        ok("feed: the thumbnails when asked (160 x 90 luma, 80 x 45 Cb/Cr, grey = neutral)",
                log.equals(java.util.List.of("capture -1 feed 2")) && luma != null && luma.length == 160 * 90
                        && (luma[0] & 0xff) == 255 && (luma[160 * 90 - 1] & 0xff) == 128 && ((byte[]) p.get("cb")).length == 80 * 45
                        && (((byte[]) p.get("cr"))[80 * 45 - 1] & 0xff) == 128 && Integer.valueOf(160).equals(p.get("fw")));
        log.clear();
        c.frames("stats", null, "dl");
        ok("feed: a stats client makes the pace the film's again", hub.pace() == FrameHub.PACE_MS);
        now[0] = 300;
        hub.step();
        now[0] = 340;
        hub.step();
        now[0] = 500;
        hub.step();
        ok("feed: on the stats client's frames the feed comes at most every 250 ms",
                log.equals(java.util.List.of("capture 24 feed 0", "capture 24 feed 0", "capture 24 feed 2")));
        feedBesideALightModule();
        c.frames("close", null, "dl");
        c.frames("close", null, "scope");
        ok("feed: the stats client gone, the feed's pace again", hub.pace() == FrameHub.FEED_MS);
        ok("feed: the client that waited gets the newest feed frame (the thumbnails of another client's ask too)",
                Long.valueOf(5).equals(c.frames("feed", java.util.Map.of("wait_ms", 0), "hud").get("seq")));
        secure[0] = true;
        now[0] = 800;
        hub.step();
        java.util.Map<String, Object> s = c.frames("feed", java.util.Map.of("wait_ms", 0), "hud");
        ok("feed: protected video: no frame, why, the last number stays",
                "secure".equals(s.get("refused")) && Long.valueOf(5).equals(s.get("seq")) && !s.containsKey("hist"));
        secure[0] = false;
        now[0] = 1050;
        hub.step();
        ok("feed: the picture is back: its next frame", Long.valueOf(6).equals(c.frames("feed", java.util.Map.of("wait_ms", 0), "hud").get("seq")));
        java.util.Map<String, Object> early = c.frames("feed", java.util.Map.of("wait_ms", 0), "hud");
        ok("feed: the next frame is only not due yet: the last number and no refusal (a card must not say no video)",
                Long.valueOf(6).equals(early.get("seq")) && !early.containsKey("hist") && !early.containsKey("refused"));
        c.frames("stats", null, "hud");
        now[0] = 1300;
        hub.step();
        ok("feed: a module that takes the stats and the feed gets the same frame from both",
                c.frames("stats", null, "hud").containsKey("mean")
                        && c.frames("feed", java.util.Map.of("wait_ms", 0), "hud").containsKey("hist"));
        now[0] = 1340;
        hub.step();
        ok("feed: a frame without the feed is none of its numbers",
                hub.latest().seq == 8 && Long.valueOf(7).equals(c.frames("feed", java.util.Map.of("wait_ms", 0), "hud").get("seq")));
        c.frames("close", null, "hud");
        ok("feed: the last client gone, the capture ends", !hub.step() && hub.clients() == 0);
        java.util.Map<String, Object> later = c.frames("feed", java.util.Map.of("wait_ms", 0), "new");
        ok("feed: whoever comes later does not get the picture of long ago", !later.containsKey("hist") && later.containsKey("refused"));
    }

    /**
     * A user's report (Picture HUD, beta26): the average picture level shows for two or three seconds and then goes. A light
     * module (Dynamic laser, Turn off light on black frames, ClipGuard) takes a frame every 40 ms, only one in six
     * carries the feed, and a client that looks every 250 ms found that one only while the two clocks happened to
     * agree. Two minutes of both: whoever looks at least four times a second never misses the feed for a second.
     */
    static void feedBesideALightModule() throws Exception {
        for (int captureMs : new int[] {8, 15, 38, 50}) {
            long[] now = {0};
            java.nio.ByteBuffer px = java.nio.ByteBuffer.allocate(16 * 9 * 4);
            FrameHub hub = new FrameHub(new FrameHub.Capture() {
                @Override public boolean open() { return true; }

                @Override public FrameHub.Shot next(int bar, int sub, int black, int noise, int allow) {
                    return next(bar, sub, black, noise, allow, FrameHub.FEED_NONE);
                }

                @Override public FrameHub.Shot next(int bar, int sub, int black, int noise, int allow, int feed) {
                    now[0] += captureMs + (feed == FrameHub.FEED_NONE ? 0 : captureMs);
                    return new FrameHub.Shot(org.lumen.aipq.FrameStats.flat(100, 10), 0, feed == FrameHub.FEED_NONE ? null
                            : org.lumen.core.FrameFeed.reduce(0, px, 16, 9, 16 * 4, false));
                }

                @Override public void close() {}

                @Override public int width() { return 16; }

                @Override public int height() { return 9; }
            }, () -> now[0], new FrameHub.Runner() {
                @Override public void start(Runnable loop) {}

                @Override public void sleep(long ms) {}
            }, 0L);
            long look = 0, seq = -1, got = 0, longest = 0;
            hub.stats("dynamic laser", 24, 120, -1);
            while (now[0] < 120_000) {
                long t0 = now[0];
                hub.stats("dynamic laser", 24, 120, -1);
                hub.step();
                long end = Math.max(now[0], t0 + hub.pace());        // the loop sleeps the rest of its pace
                while (look <= end) {
                    if (look >= now[0]) now[0] = look;
                    FrameHub.Frame f = hub.feed("hud", false, seq, 0);
                    if (f != null) {
                        seq = f.seq;
                        longest = Math.max(longest, look - got);
                        got = look;
                    }
                    look += 252;                                     // a 250 ms timer and its own work
                }
                now[0] = end;
            }
            longest = Math.max(longest, look - got);
            ok("feed beside a light module (capture " + captureMs + " ms): the numbers keep coming, longest gap " + longest + " ms",
                    longest < 1000);
        }
    }

    static void moduleCaps() throws Exception {
        long[] now = {0};
        java.util.List<String> log = new java.util.ArrayList<>();
        java.util.List<Object> renewed = new java.util.ArrayList<>();
        boolean[] fail = {false};
        int[] took = {0};
        FrameHub.Capture capture = new FrameHub.Capture() {
            @Override public boolean open() { log.add("open"); return true; }

            @Override public FrameHub.Shot next(int bar, int sub, int black, int noise, int allow) {
                log.add("capture " + bar + " " + black);
                now[0] += took[0];
                if (fail[0]) return null;
                return new FrameHub.Shot(bar >= 0 ? org.lumen.aipq.FrameStats.flat(250, 10) : null, black >= 0 ? 7 : 0);
            }

            @Override public void close() { log.add("close"); }

            @Override public int width() { return 640; }

            @Override public int height() { return 360; }
        };
        java.util.List<Runnable> started = new java.util.ArrayList<>();
        FrameHub hub = new FrameHub(capture, () -> now[0], new FrameHub.Runner() {
            @Override public void start(Runnable loop) { started.add(loop); }

            @Override public void sleep(long ms) {}
        }, 0L);
        java.util.List<Runnable> halQ = new java.util.ArrayList<>();
        DbleLease lease = new DbleLease(new DbleLease.Dble() {
            @Override public void off() { log.add("dble off"); now[0] += 7; }

            @Override public void back() { log.add("dble back"); }
        }, halQ::add, () -> now[0]);
        String[] level = {"high"};
        var c = new X50ModuleCaps(hub, lease, () -> now[0], renewed::add, () -> false, () -> level[0], () -> "");
        java.util.Map<String, Object> none = c.frames("level", null, "clipguard");
        ok("module caps: the first call starts the one capture thread and waits for its frame (none yet: -1)",
                started.size() == 1 && Integer.valueOf(-1).equals(none.get("level")) && !none.containsKey("seq"));
        hub.step();
        ok("module caps: the thread's frame: stats asked (bar 24), no lit", log.equals(java.util.List.of("open", "capture 24 -1")));
        java.util.Map<String, Object> lv = c.frames("level", null, "clipguard");
        ok("module caps: frames.level = the peak of the frame (a flat 250 by its brightest channel)",
                Integer.valueOf(250).equals(lv.get("level")) && Long.valueOf(1).equals(lv.get("seq")));
        ok("module caps: the same frame again is not answered twice (the module waits for a newer one)",
                Integer.valueOf(-1).equals(c.frames("level", null, "clipguard").get("level")));
        ok("module caps: after = a number below the frame (a restarted loop): that frame again",
                Long.valueOf(1).equals(c.frames("level", java.util.Map.of("after", 0L), "clipguard").get("seq")));
        ok("module caps: after = the frame's own number: not answered (int or long)",
                Integer.valueOf(-1).equals(c.frames("level", java.util.Map.of("after", 1), "clipguard").get("level")));
        java.util.Map<String, Object> other = c.frames("stats", null, "dl");
        ok("module caps: another module reads the same frame once (its own last frame)",
                Long.valueOf(1).equals(other.get("seq")) && Integer.valueOf(250).equals(other.get("peak"))
                        && Integer.valueOf(1000).equals(other.get("white")) && Integer.valueOf(1000).equals(other.get("area"))
                        && other.get("hist") instanceof int[] && renewed.contains("dl"));
        log.clear();
        now[0] = 100;
        c.frames("lit", java.util.Map.of("black", 8, "noise_max", 32, "allowance", 100), "fftb");
        took[0] = 12;
        hub.step();
        took[0] = 0;
        ok("module caps: one pass per frame: the stats and the lit pixels together", log.equals(java.util.List.of("capture 24 8")));
        java.util.Map<String, Object> lit = c.frames("lit", java.util.Map.of("black", 8, "noise_max", 32, "allowance", 100), "fftb");
        ok("module caps: lit answers the frame's lit pixels with its number, age and capture time, renews the light lease",
                Integer.valueOf(7).equals(lit.get("lit")) && Long.valueOf(2).equals(lit.get("seq"))
                        && Integer.valueOf(12).equals(lit.get("capture_ms")) && Integer.valueOf(0).equals(lit.get("age_ms"))
                        && Boolean.FALSE.equals(lit.get("user_off")) && renewed.contains("fftb"));
        log.clear();
        c.frames("lit", java.util.Map.of("black", 3, "noise_max", 3, "allowance", 0), "fftb");
        ok("module caps: a frame counted at another black level is no answer for this one",
                Integer.valueOf(-1).equals(c.frames("lit", java.util.Map.of("black", 3, "noise_max", 3, "allowance", 0), "fftb2").get("lit")));
        c.frames("close", null, "fftb2");
        hub.step();
        ok("module caps: a lit at another level waits for a frame counted at that level",
                log.equals(java.util.List.of("capture 24 3")) && Integer.valueOf(7).equals(c.frames("lit",
                        java.util.Map.of("black", 3, "noise_max", 3, "allowance", 0), "fftb").get("lit")));
        fail[0] = true;
        hub.step();
        fail[0] = false;
        ok("module caps: a failed capture publishes nothing (the waiting call times out: -1)",
                Integer.valueOf(-1).equals(c.frames("lit", java.util.Map.of("black", 3, "noise_max", 3, "allowance", 0), "fftb").get("lit")));
        ok("module caps: info names the size, the pace and the DBLE strength", Integer.valueOf(640).equals(c.frames("info", null, "x").get("width"))
                && Integer.valueOf((int) FrameHub.PACE_MS).equals(c.frames("info", null, "x").get("pace_ms"))
                && "high".equals(c.frames("info", null, "x").get("dble_level")));
        ok("module caps: an unknown verb is no verb", c.frames("other", null, "x") == null);
        log.clear();
        c.frames("close", null, "fftb");
        c.frames("close", null, "clipguard");
        c.frames("close", null, "x");
        hub.step();
        ok("module caps: the capture stays while a client is left", !log.contains("close") && hub.capturing());
        c.frames("close", null, "dl");
        ok("module caps: the last client closes it, the thread ends", !hub.step() && log.contains("close") && !hub.capturing());
        c.frames("level", null, "clipguard");
        ok("module caps: a new client starts the thread again", started.size() == 2);
        c.frames("close", null, "clipguard");
        log.clear();
        c.frames("lit", null, "fftb");
        hub.step();
        ok("module caps: with no stats client left the pass counts the lit pixels alone", log.equals(java.util.List.of("open", "capture -1 16")));
        now[0] = 5000;
        c.tick();
        ok("module caps: a client silent over 3 s is dropped, the capture ends", !hub.step() && hub.clients() == 0);

        // DBLE: one hold per module, back with the last, the maintainer's priority
        log.clear();
        now[0] = 10_000;
        java.util.Map<String, Object> d = c.dble("off", null, "clipguard");
        ok("dble: off takes DBLE off once, on the HAL thread", Boolean.FALSE.equals(d.get("busy")) && halQ.size() == 1);
        halQ.remove(0).run();
        ok("dble: the answers carry the vendor call's time (7 ms) and the strength",
                Integer.valueOf(7).equals(c.dble("off", null, "clipguard").get("dble_ms"))
                        && "high".equals(c.dble("off", null, "clipguard").get("dble_level")) && halQ.isEmpty());
        c.dble("off", null, "other");
        c.dble("back", null, "other");
        ok("dble: two modules hold it; one lets go: DBLE stays off (two-client test)", halQ.isEmpty() && c.held());
        c.dble("back", null, "nobody");
        ok("dble: a back of a module that holds nothing changes nothing", halQ.isEmpty() && c.held());
        c.dble("off", null, "other");
        c.dble("back", null, "clipguard");
        ok("dble: the first holder lets go while the second holds: still off", halQ.isEmpty() && c.held());
        c.dble("back", null, "other");
        ok("dble: the last holder lets go: DBLE back", halQ.size() == 1 && !c.held());
        halQ.remove(0).run();
        ok("dble: the back reached the vendor", log.get(log.size() - 1).equals("dble back"));
        java.util.Map<String, Object> own = c.dble("off", java.util.Map.of("owner", 1), "dynamic laser");
        java.util.Map<String, Object> cg = c.dble("off", null, "clipguard");
        ok("dble: Dynamic laser holds DBLE as its owner: ClipGuard's off is busy and holds nothing",
                Boolean.FALSE.equals(own.get("busy")) && Boolean.TRUE.equals(cg.get("busy")) && !lease.holds("clipguard"));
        c.dble("back", null, "clipguard");
        ok("dble: ClipGuard's back cannot end the maintainer's hold", c.held() && halQ.size() == 1);
        halQ.clear();
        c.dble("back", null, "dynamic laser");
        ok("dble: the owner pauses (HDR): DBLE back at once", !c.held() && halQ.size() == 1);
        halQ.clear();
        c.dble("off", null, "clipguard");
        c.dble("off", java.util.Map.of("owner", 1), "dynamic laser");
        ok("dble: an owner comes while ClipGuard holds: it takes the lease over, ClipGuard learns busy at its next call",
                lease.holds("dynamic laser") && !lease.holds("clipguard")
                        && Boolean.TRUE.equals(c.dble("off", null, "clipguard").get("busy")) && halQ.size() == 1);
        c.dbleGone("clipguard");
        ok("dble: a module that dies ends only its own hold", c.held());
        c.dbleGone("dynamic laser");
        ok("dble: the owner dies: DBLE back", !c.held() && halQ.size() == 2);
        halQ.clear();
        now[0] = 20_000;
        c.dble("off", null, "clipguard");
        now[0] = 22_500;
        c.dble("off", null, "other");
        now[0] = 23_100;
        c.tick();
        ok("dble: a holder silent over 3 s is dropped, the other's hold stays", !lease.holds("clipguard") && c.held());
        now[0] = 25_600;
        c.tick();
        ok("dble: no renewal of the last holder for over 3 s: DBLE back", !c.held() && halQ.size() == 2);
        ok("dble: an unknown verb is no verb", c.dble("on", null, "x") == null);

        // the DBLE strength: the firmware's level row, else the vendor's ini
        long[] t = {0};
        int[] row = {3};
        boolean[] noRow = {false};
        String[] ini = {"[COMMON]\ntype = 2;\nforce_level = 3;\n"};
        int[] reads = {0};
        DbleStrength st = new DbleStrength(() -> {
            reads[0]++;
            if (noRow[0]) throw new IllegalStateException("not on this firmware");
            return row[0];
        }, () -> ini[0], () -> t[0]);
        ok("strength: the level row 3 = high (stock PictureViewModel)", "high".equals(st.get()));
        row[0] = 1;
        t[0] = 500;
        ok("strength: read at most once a second", "high".equals(st.get()) && reads[0] == 1);
        t[0] = 1000;
        ok("strength: a second later the row again: 1 = low", "low".equals(st.get()));
        row[0] = 2;
        t[0] = 2000;
        ok("strength: anything but 3 is low (stock)", "low".equals(st.get()));
        noRow[0] = true;
        t[0] = 3000;
        ok("strength: no row (an older firmware): the ini's force_level 3 = high (RS30 Flagship)", "high".equals(st.get()));
        ok("strength: force_level 1 = low (X50 v1.2.64, G0155, MIRA)",
                "low".equals(DbleStrength.forced("[COMMON]\ntype = 2;\noff_mode = 0;\nforce_level = 1;\n")));
        ok("strength: type 2 without force_level and without the row: unknown",
                "".equals(DbleStrength.forced("[COMMON]\ntype = 2;\nresponse_time = 7;\n")));
        ok("strength: type 3 (RS30 old line, G0170, AURA 3 Max): unknown",
                "".equals(DbleStrength.forced("[COMMON]\ntype = 3;\nforce_level = 3;\n")));
        ok("strength: a comment or another key never counts",
                "".equals(DbleStrength.forced("# force_level = 3;\ntype = 2;\nforce_level_x = 3;\n"))
                        && DbleStrength.value("a = 2;  # b = 3", "b") == -1 && DbleStrength.value("", "type") == -1
                        && DbleStrength.value("type = 2; # was 3", "type") == 2);
        String[] asked = {null};
        ok("strength: the ini of the unit's model is the dynamicBlack.ini of its stock config folder",
                "ini".equals(DbleStrength.vendorIni("M0000", p -> { asked[0] = p; return "ini"; }))
                        && asked[0].endsWith("/M0000/dlp/dynamicBlack.ini"));
        ok("strength: no model, no ini read", DbleStrength.vendorIni("", p -> "ini") == null
                && DbleStrength.vendorIni(null, p -> "ini") == null);

        // the vendor's DBLE switch under the lease: the mark first, back as it was; Dynamic laser's pause on DBLE only
        // when the USER turned it on against a hold (no fight), never for a DBLE nobody holds, and a DBLE the vendor
        // re-applied by itself under a hold (a signal or picture mode change) is taken off again, no pause
        int[] black = {1};
        String[] mk = {""};
        int[] sets = {0};
        DbleSwitch.Vendor vendor = new DbleSwitch.Vendor() {
            @Override public boolean on() { return black[0] == 1; }

            @Override public void set(boolean on) { black[0] = on ? 1 : 0; sets[0]++; }
        };
        DbleSwitch.Mark mark = new DbleSwitch.Mark() {
            @Override public String get() { return mk[0]; }

            @Override public void set(String v) { mk[0] = v; }
        };
        DbleSwitch sw = new DbleSwitch();
        sw.off();
        ok("switch: nothing installed (no DBLE row): off and back do nothing", black[0] == 1 && mk[0].isEmpty());
        sw.install(vendor, mark);
        ok("pause: DBLE on because nobody holds it (the rule paused for HDR gave it back): no pause",
                sw.check(vendor) == DbleSwitch.Check.FREE);
        sw.off();
        ok("switch: off marks the user's DBLE first (on), then takes it off", black[0] == 0 && "1".equals(mk[0]));
        ok("pause: held off by the lease, still off: no pause", sw.check(vendor) == DbleSwitch.Check.FREE);
        sw.off();
        ok("switch: a second off keeps the first mark (the user's)", black[0] == 0 && "1".equals(mk[0]));
        sw.back();
        ok("switch: back puts the user's DBLE back as it was and clears the mark", black[0] == 1 && mk[0].isEmpty());

        // the latch of beta34 (Dynamic laser 'does nothing'): the vendor re-applies the stored DBLE at a signal change
        mk[0] = "0";
        sw.off();
        black[0] = 1;                                                 // the vendor's own re-apply, not the user
        ok("pause: DBLE re-applied by the vendor under the hold: no pause, it is to be taken off again",
                sw.check(vendor) == DbleSwitch.Check.RESTORED);
        sw.retake();
        ok("switch: the re-applied DBLE goes off again and the mark now says on (the vendor's state of this picture)",
                black[0] == 0 && "1".equals(mk[0]));
        ok("pause: after the re-take the rule goes on", sw.check(vendor) == DbleSwitch.Check.FREE);
        for (int i = 0; i < 3; i++) {                                 // every later signal change: the same, never a pause
            black[0] = 1;
            ok("pause: signal change " + (i + 2) + ": re-applied DBLE is no pause", sw.check(vendor) == DbleSwitch.Check.RESTORED);
            sw.retake();
        }
        ok("switch: every re-apply taken off again", black[0] == 0);
        sw.back();
        ok("switch: the end gives back the vendor's DBLE of the picture", black[0] == 1 && mk[0].isEmpty());

        // the user's own write of the DBLE row against the hold: a pause (no fight) for as long as he keeps it on
        sw.off();
        black[0] = 1;
        sw.user(true);
        ok("pause: the user turned DBLE on against the hold: pause, and his on is what is given back",
                sw.check(vendor) == DbleSwitch.Check.PAUSE && "1".equals(mk[0]));
        int before = sets[0];
        sw.retake();
        ok("switch: his DBLE is never taken off again", black[0] == 1 && sets[0] == before);
        sw.back();
        ok("pause: the hold ended, DBLE still on: the pause stays (no fight)", sw.check(vendor) == DbleSwitch.Check.PAUSE
                && mk[0].isEmpty());
        ok("pause: his DBLE re-applied by the vendor at a signal change: still his pause", sw.check(true) == DbleSwitch.Check.PAUSE);
        black[0] = 0;
        ok("pause: DBLE off again with nobody holding it: the rule may act", sw.check(vendor) == DbleSwitch.Check.FREE
                && sw.check(true) == DbleSwitch.Check.FREE);
        black[0] = 1;                                            // DBLE on in the picture: the hold takes it off
        sw.off();
        sw.user(false);
        ok("switch: the user turned DBLE off under the hold: off is what is given back, no pause",
                "0".equals(mk[0]) && black[0] == 0 && sw.check(vendor) == DbleSwitch.Check.FREE);
        sw.back();
        ok("switch: back of his off leaves it off", black[0] == 0 && mk[0].isEmpty());
        sw.user(true);
        ok("pause: an on with nobody holding DBLE is no pause (the rule takes it off when it acts)",
                sw.check(true) == DbleSwitch.Check.FREE && mk[0].isEmpty());
        sw.back();
        ok("switch: a back with no mark changes nothing", mk[0].isEmpty());
        black[0] = 0;
        sw.off();
        ok("switch: the user's DBLE was off: marked off, nothing switched", black[0] == 0 && "0".equals(mk[0]));
        sw.back();
        ok("switch: back of a DBLE that was off leaves it off", black[0] == 0 && mk[0].isEmpty());
        sw.retake();
        ok("switch: no hold, nothing re-taken", black[0] == 0 && mk[0].isEmpty());
        mk[0] = "1";
        sw.user(true);
        sw.install(vendor, new DbleSwitch.Mark() {
            @Override public String get() { return ""; }

            @Override public void set(String v) {}
        });
        ok("pause: an app start forgets it", sw.check(true) == DbleSwitch.Check.FREE);
        ok("module caps: the frames limits name the pace and no raw frame", "640".equals(c.frameLimits().get("width"))
                && "never".equals(c.frameLimits().get("raw")) && "pace".equals(c.frameLimits().get("rate"))
                && "40".equals(c.frameLimits().get("pace_ms")));
    }

    /** The rows of this adapter the menu shows now: implemented and available. */
    static java.util.Set<FeatureId> shown(org.lumen.menu.ProjectorFeatures f) {
        java.util.Set<FeatureId> s = new java.util.TreeSet<>();
        for (FeatureId id : f.implemented()) if (f.available(id)) s.add(id);
        return s;
    }

    static void rbeOff3dNoPicture(String m) throws Exception {
        java.util.Map<String, Integer> store = keepStore();
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m, null, new ProPictureTest.FakePro());
        FeatureId row = FeatureId.PICTURE_ANTI_RBE_OFF_3D;
        String at = m + ", rainbow reduction in 3D without the picture client: ";
        ok(at + "the model offers the row", r.f.implemented().contains(row));
        ok(at + "the row reads nothing", r.read().get(row) == null);
        ok(at + "the option is refused, nothing stored", r.set(row, "on").kind == ResultKind.REFUSED
                && !store.containsKey(org.lumen.aipq.ThreeDBlack.RBE_OPTION));
        PictureHolds.use(null);
    }

    /**
     * Turn off Original frame rate in 3D (org.lumen.aipq.ThreeDOriginalFrame over PictureSequences.frame3d): the row where
     * the model has 3D and its motion compensation offers the original frame (ModelMenu.ORIGINAL_FRAME), off by default =
     * stock: the vendor starts no 3D on the original frame's timing and Lumen writes nothing. On: a 3D pick sets motion
     * compensation Off with the row's own 160(0, 0) and 31(0, 0) before the 3D call and 3D starts; its end (Off, the video
     * watch, the vendor, another input, a restart) gives the original frame back with 160(0, 1). The user's own motion
     * setting in 3D and Ultra 120 Hz on win, another stock refusal leaves it alone, a 3D the vendor does not take gives it
     * back at once, "as 2D" is a 3D mode too.
     */
    static void frameOff3d(String m) throws Exception {
        frameOff3d(m, "");
    }

    /** The option row needs the 3D row and the motion row of the model (Mt9681Features.withFrameOff3d). */
    static void frameRowNeeds3d() {
        java.util.Set<FeatureId> rows = new java.util.LinkedHashSet<>(Mt9681Features.featuresOf("G0111"));
        ok("G0111: the option row with the 3D and motion rows", Mt9681Features.withFrameOff3d(rows, "G0111")
                .contains(FeatureId.PICTURE_NATIVE_FPS_OFF_3D));
        for (FeatureId gone : new FeatureId[]{FeatureId.PICTURE_3D, FeatureId.PICTURE_MEMC}) {
            java.util.Set<FeatureId> less = new java.util.LinkedHashSet<>(rows);
            less.remove(FeatureId.PICTURE_NATIVE_FPS_OFF_3D);
            less.remove(gone);
            ok("G0111 without " + gone + ": no option row", !Mt9681Features.withFrameOff3d(less, "G0111")
                    .contains(FeatureId.PICTURE_NATIVE_FPS_OFF_3D));
        }
    }

    /**
     * The stock feature real_cinema_mode as stock FeatureUtils.supportRealCinemaMode reads it (RealCinema.value): on only
     * for the value 1 of a line naming the key; 0, a comment, no key or no file is off; a model code reads its file.
     */
    static void realCinema() {
        String on = "<features>\n    <feature key=\"real_cinema_mode\" value=\"1\"/>\n</features>\n";
        ok("real_cinema_mode: value 1 is on", RealCinema.value(on));
        ok("real_cinema_mode: value 0 is off", !RealCinema.value(on.replace("value=\"1\"", "value=\"0\"")));
        ok("real_cinema_mode: a commented line is off", !RealCinema.value("    <!-- <feature key=\"real_cinema_mode\" value=\"1\"/> -->\n"));
        ok("real_cinema_mode: another key is off", !RealCinema.value(on.replace("real_cinema_mode", "real_cinema")));
        ok("real_cinema_mode: no file is off", !RealCinema.value(null) && !RealCinema.value(""));
        ok("real_cinema_mode: the first line naming the key wins",
                !RealCinema.value("<feature key=\"real_cinema_mode\" value=\"0\"/>\n" + on));
        java.util.List<String> asked = new ArrayList<>();
        RealCinema.reader(model -> { asked.add(model); return on; });
        ok("real_cinema_mode: read for the boot model, no model is off", RealCinema.on("H0063") && !RealCinema.on(null)
                && asked.equals(java.util.Collections.singletonList("H0063")));
    }

    /**
     * TITAN: the original frame on both stock firmwares, its sequence by the unit's stock feature real_cinema_mode
     * (RealCinema.timingStep). On v1.3.38 (its feature.xml has the key; the stock TITAN newsettings sends toggleFDBoost(0,
     * 1) behind the originalFrameMode mutex, as the X50) 160(0, 1) alone and the whole option as on the X50 (frameOff3d).
     * On v1.2.99 (no such key; stock PictureViewModel postArrowAbout, the stock study of v1.2.99, P3): the
     * mutex (Ultra 120 Hz, 3D) first, then 160(0, 1), then DisplayManager 49 setOutputTiming(6); the row is the original
     * frame whatever the timing step answers, a refused one shows the stock toast (getImaxType 0: the IMAX note, else the
     * video note), the other levels send no timing (stock gives none back), and the option rows are there too.
     */
    static void titanOriginalFrame(String m) throws Exception {
        FeatureId row = FeatureId.PICTURE_NATIVE_FPS_OFF_3D, memc = FeatureId.PICTURE_MEMC;
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m, pic, new ProPictureTest.FakePro(), null, "v1.3.38");
        openMode(r);
        String at = m + " v1.3.38, original frame: ";
        org.lumen.menu.MenuState st = r.read();
        ok(at + "the motion row keeps the profile's options (the original frame)", st.options(memc) == null);
        ok(at + "the option row is there", r.f.implemented().contains(row) && "off".equals(st.get(row)));
        ok(at + "no timing step on this unit", !pic.originalTimingStep() && !RealCinema.timingStep(m));
        pic.log.clear();
        ok(at + "the original frame: toggleFDBoost(0, 1) alone, read back", r.set(memc, "original").kind == ResultKind.DONE
                && pic.fd == 1 && has(pic.log, "toggleFDBoost(0,1)") && !has(pic.log, "setOutputTiming")
                && !has(pic.log, "getImaxType") && "original".equals(r.read().get(memc)));
        frameOff3d(m, "v1.3.38");

        pic = new Rs30RowsTest.FakePicture();
        r = new Mt9681FeaturesTest.Rig(m, pic, new ProPictureTest.FakePro(), null, "v1.2.99");
        openMode(r);
        at = m + " v1.2.99, original frame: ";
        st = r.read();
        ok(at + "the motion row keeps the profile's options (the original frame)", st.options(memc) == null
                && "low".equals(st.get(memc)));
        ok(at + "the option row is there", r.f.implemented().contains(row) && "off".equals(st.get(row)));
        ok(at + "the unit takes the timing step", pic.originalTimingStep() && RealCinema.timingStep(m));
        pic.log.clear();
        Result o = r.set(memc, "original");
        int fd = pic.log.indexOf("toggleFDBoost(0,1)"), step = pic.log.indexOf("setOutputTiming(6)");
        ok(at + "160(0, 1) first, then setOutputTiming(6), no toast, read back", o.kind == ResultKind.DONE && o.note == null
                && fd >= 0 && step > fd && pic.fd == 1 && pic.outputTiming == PictureSequences.TIMING_DEFAULT
                && !has(pic.log, "getImaxType") && !has(pic.log, "setMemcLevel") && "original".equals(r.read().get(memc)));
        ok(at + "the mutex reads before any write", pic.log.indexOf("getOutputTimingInfo()") >= 0
                && pic.log.indexOf("getOutputTimingInfo()") < fd && pic.log.indexOf("getCurrent3DFormat()") >= 0
                && pic.log.indexOf("getCurrent3DFormat()") < fd);
        // the vendor refuses the timing (IMAX content, its VRR open): the original frame stays, the stock toast
        pic.timingTakes = false;
        for (int imax : new int[]{0, 1}) {
            pic.fd = 0;
            pic.imaxType = imax;
            pic.log.clear();
            o = r.set(memc, "original");
            String want = imax == 0 ? X50MenuTokens.R_ORIGINAL_IMAX : X50MenuTokens.R_ORIGINAL_VIDEO;
            ok(at + "timing refused, getImaxType " + imax + ": the original frame stays, toast " + want, o.kind == ResultKind.DONE
                    && pic.fd == 1 && o.note != null && o.note.toast && want.equals(o.note.res)
                    && pic.log.indexOf("getImaxType()") > pic.log.indexOf("setOutputTiming(6)")
                    && "original".equals(r.read().get(memc)));
        }
        pic.timingTakes = true;
        // the 49 call itself fails (stock simpleCatch: false): the same toast, the original frame stays
        pic.timingFails = true;
        pic.fd = 0;
        pic.log.clear();
        o = r.set(memc, "original");
        ok(at + "timing call failed: the original frame stays, the video toast", o.kind == ResultKind.DONE && pic.fd == 1
                && o.note != null && o.note.toast && X50MenuTokens.R_ORIGINAL_VIDEO.equals(o.note.res)
                && has(pic.log, "fail(setOutputTiming)"));
        pic.timingFails = false;
        ok(at + "the game mode driver's rows have the option (X50GameAuto)", X50GameFrame.rows(m).contains(FeatureId.GAME_NATIVE_FPS));
        // the stock mutex refuses before any write: Ultra 120 Hz on, 3D
        pic.fd = 0;
        pic.timing = PictureSequences.TIMING_120;
        pic.log.clear();
        o = r.set(memc, "original");
        ok(at + "Ultra 120 Hz on: refused with the stock note, no 160, no timing step", o.kind == ResultKind.REFUSED
                && X50MenuTokens.R_ORIGINAL_120.equals(o.reason) && pic.fd == 0 && !has(pic.log, "toggleFDBoost")
                && !has(pic.log, "setOutputTiming"));
        pic.timing = 0;
        pic.format = 3;
        pic.log.clear();
        o = r.set(memc, "original");
        ok(at + "3D: refused with the stock note, no 160, no timing step", o.kind == ResultKind.REFUSED
                && X50MenuTokens.R_ORIGINAL_3D.equals(o.reason) && pic.fd == 0 && !has(pic.log, "toggleFDBoost")
                && !has(pic.log, "setOutputTiming"));
        pic.format = PictureSequences.FORMAT_2D;
        // leaving the original frame: the other levels as stock, no timing given back
        r.set(memc, "original");
        pic.log.clear();
        ok(at + "high: 160(0, 0) then 31(0, 3), no timing call", r.set(memc, "high").kind == ResultKind.DONE && pic.memc == 3
                && pic.fd == 0 && pic.log.indexOf("toggleFDBoost(0,0)") >= 0
                && pic.log.indexOf("toggleFDBoost(0,0)") < pic.log.indexOf("setMemcLevel(0,3)") && !has(pic.log, "setOutputTiming"));
        ok(at + "no call outside the allow list ranges", pic.outOfRange == 0);
        frameOff3d(m, "v1.2.99");
        Mt9681FeaturesTest.realCinema = false;                                 // a v1.3.38 unit whose file cannot be read
        pic = new Rs30RowsTest.FakePicture();
        r = new Mt9681FeaturesTest.Rig(m, pic, new ProPictureTest.FakePro(), null, "v1.3.38");
        Mt9681FeaturesTest.realCinema = null;
        openMode(r);
        pic.log.clear();
        ok(m + ", no feature.xml: the original frame with the timing step (stock's default 0) and the option row",
                r.read().options(memc) == null && r.f.implemented().contains(row) && r.set(memc, "original").kind == ResultKind.DONE
                && has(pic.log, "setOutputTiming(6)"));
        PictureHolds.use(null);
    }

    /**
     * A model whose stock motion row has no original frame (G0170 image_mode_motion_compensation, the RS30 old line,
     * MIRA): never offered, even if its feature.xml said real_cinema_mode 1; its row keeps the profile's options (no
     * runtime list) with the feature off or on.
     */
    static void noOriginalFrame(String m) throws Exception {
        FeatureId memc = FeatureId.PICTURE_MEMC;
        for (boolean feature : new boolean[]{false, true}) {
            Mt9681FeaturesTest.realCinema = feature;
            Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
            Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m, pic, new ProPictureTest.FakePro(), null, "");
            Mt9681FeaturesTest.realCinema = null;
            openMode(r);
            String at = m + ", real_cinema_mode " + (feature ? "1" : "absent") + ": ";
            if (!r.f.implemented().contains(memc)) {
                ok(at + "no motion compensation row, no option row", !r.f.implemented().contains(FeatureId.PICTURE_NATIVE_FPS_OFF_3D));
                continue;
            }
            ok(at + "the motion row keeps the profile's options", r.read().options(memc) == null);
            pic.log.clear();
            ok(at + "no original frame: refused, nothing written", r.set(memc, "original").kind == ResultKind.REFUSED
                    && pic.fd == 0 && !has(pic.log, "toggleFDBoost") && !has(pic.log, "setOutputTiming"));
            ok(at + "no timing step without the original frame in the stock row", !RealCinema.timingStep(m) && !pic.originalTimingStep());
            ok(at + "no option row", !r.f.implemented().contains(FeatureId.PICTURE_NATIVE_FPS_OFF_3D));
        }
    }

    /** The rig's picture mode: the first of the model whose picture settings page is open (not AI, not Performance). */
    static void openMode(Mt9681FeaturesTest.Rig r) {
        for (int id : r.hal.menu.pictureModes()) {
            if (id != PictureSettingsRule.MODE_AI && id != PictureSettingsRule.MODE_PERFORMANCE) { r.hal.picMode = id; break; }
        }
    }

    /** {@link #frameOff3d(String)} on the stock firmware {@code firmware} ("" unknown). */
    static void frameOff3d(String m, String firmware) throws Exception {
        java.util.Map<String, Integer> store = keepStore();
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m, pic, pro, null, firmware);
        r.td.defaultTiming = () -> pic.fd == 0;                             // the original frame runs REAL_CINEMA
        openMode(r);
        String at = m + (firmware.isEmpty() ? "" : " " + firmware) + ", original frame in 3D: ";
        FeatureId row = FeatureId.PICTURE_NATIVE_FPS_OFF_3D, memc = FeatureId.PICTURE_MEMC;
        Set<FeatureId> impl = r.f.implemented();
        boolean has = ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(m)) && impl.contains(FeatureId.PICTURE_3D)
                && impl.contains(memc);
        ok(at + "the row " + (has ? "is" : "is not") + " the model's (3D and the original frame)", impl.contains(row) == has);
        if (!has) {
            ok(at + "no row: the option is refused", r.set(row, "on").kind != ResultKind.DONE);
            PictureHolds.use(null);
            return;
        }
        org.lumen.aipq.ThreeDOriginalFrame frame = PictureHolds.frame3d();
        pic.fd = 1;                                                         // motion compensation: the original frame
        ok(at + "off by default (stock), motion compensation reads original", "off".equals(r.read().get(row))
                && "original".equals(r.read().get(memc)));
        r.clear();
        pic.log.clear();
        r.set3d("sbs");
        drain(r, 3);
        ok(at + "off: the vendor starts no 3D on the original frame, Lumen writes nothing", r.td.format == ThreeDHal.FORMAT_OFF
                && pic.fd == 1 && !has(pic.log, "toggleFDBoost") && !has(pic.log, "setMemcLevel"));
        ok(at + "on: stored and read back", r.set(row, "on").kind == ResultKind.DONE
                && Integer.valueOf(1).equals(store.get(org.lumen.aipq.ThreeDOriginalFrame.OPTION)) && "on".equals(r.read().get(row)));
        r.clear();
        pic.log.clear();
        r.set3d("sbs");
        ok(at + "3D side by side: motion compensation Off with 160(0, 0) and 31(0, 0), then 3D starts",
                r.td.format == ThreeDHal.FORMAT_SBS && pic.fd == 0 && pic.memc == PictureHal.MEMC_OFF
                && has(pic.log, "toggleFDBoost(0,0)") && has(pic.log, "setMemcLevel(0,0)") && has(r.td.log, "enable3D(2)")
                && frame.owes() && !has(pic.log, "setOutputTiming"));
        r.clear();
        pic.log.clear();
        r.read();
        ok(at + "a menu read in the same 3D: nothing written", !has(pic.log, "toggleFDBoost") && !has(pic.log, "setMemcLevel"));
        r.set3d("off");
        drain(r, 3);
        ok(at + "3D off: the original frame back with 160(0, 1)" + (pic.originalTimingStep() ? " and setOutputTiming(6)" : ""),
                pic.fd == 1 && has(pic.log, "toggleFDBoost(0,1)") && !frame.owes() && "original".equals(r.read().get(memc))
                && has(pic.log, "setOutputTiming(6)") == pic.originalTimingStep() && (!pic.originalTimingStep()
                || pic.log.indexOf("setOutputTiming(6)") > pic.log.indexOf("toggleFDBoost(0,1)")));
        // the watch: the video ends, Lumen sends Off, the original frame back after the vendor's black frame
        r.set3d("tb");
        ok(at + "3D top and bottom: the original frame off", r.td.format == ThreeDHal.FORMAT_TB && pic.fd == 0);
        r.td.video = false;
        r.clear();
        drain(r, 4);
        ok(at + "the video ends: the watch sends Off, the original frame back", r.td.format == ThreeDHal.FORMAT_OFF && pic.fd == 1);
        r.td.video = true;
        // the vendor ends 3D itself (signal loss, HDR): the watch sees it
        r.set3d("sbs");
        r.td.format = ThreeDHal.FORMAT_OFF;
        drain(r, 3);
        ok(at + "the vendor ends 3D itself: the original frame back", pic.fd == 1 && !frame.owes());
        // another input ends it: one original frame for every input, back there too
        r.set3d("sbs");
        r.td.format = ThreeDHal.FORMAT_OFF;
        r.td.source = 23;
        drain(r, 3);
        ok(at + "3D ended by another input: the original frame back", pic.fd == 1 && !frame.owes());
        r.td.source = 0;
        // a restart in 3D: owed in the store; the first trigger's check gives it back
        r.set3d("sbs");
        ok(at + "3D on again: owed", pic.fd == 0 && frame.owes());
        PictureHolds.use(new org.lumen.aipq.PictureHold.Store() {
            @Override public int get(String key, int none) { return store.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) { store.put(key, value); return true; }
        });
        r.td.format = ThreeDHal.FORMAT_OFF;                                 // 3D gone over the restart
        List<Long> checks = new ArrayList<>();
        PictureChecks.onTvEvent(0, "status:3", checks::add);
        ok(at + "after a restart the owed original frame alone schedules the checks of a trigger", !PictureHolds.on()
                && !PictureHolds.threeD().active() && !IrisLight.holding() && PictureHolds.frame3d().owes()
                && checks.size() == org.lumen.aipq.PictureHold.CHECKS_MS.length);
        int back = PictureHoldTable.lookFrame(X50ThreeD.read(r.td), pic);   // the trigger's look (X50AiPq.holdCheck)
        frame = PictureHolds.frame3d();
        ok(at + "  the trigger's look gives it back", back == org.lumen.aipq.PictureHold.WRITTEN && pic.fd == 1 && !frame.owes());
        // the user's own motion setting in 3D wins over the owed original frame
        r.set3d("sbs");
        r.read();
        ok(at + "the user picks medium motion compensation in 3D", r.set(memc, "medium").kind == ResultKind.DONE
                && pic.memc == 2 && frame.owes());
        r.set3d("off");
        drain(r, 3);
        ok(at + "  3D off: his medium stays, nothing owed", pic.fd == 0 && pic.memc == 2 && !frame.owes());
        // Ultra 120 Hz on when 3D ends: stock refuses the original frame, it stays off
        pic.fd = 1;
        r.set3d("sbs");
        pic.timing = PictureSequences.TIMING_120;
        r.set3d("off");
        drain(r, 3);
        ok(at + "Ultra 120 Hz on at the end: the original frame stays off, nothing owed", pic.fd == 0 && !frame.owes());
        pic.timing = 0;
        // another stock refusal: nothing switched
        pic.fd = 1;
        r.td.hdr = 1;
        r.clear();
        pic.log.clear();
        Mt9681FeaturesTest.Set3d hdr = r.set3d("sbs");
        ok(at + "HDR: the stock refusal, the original frame left on", hdr.now != null && hdr.now.kind == ResultKind.REFUSED
                && pic.fd == 1 && !has(pic.log, "toggleFDBoost") && !frame.owes());
        r.td.hdr = 0;
        // the vendor does not take the 3D: given back at once
        r.td.takes = false;
        r.set3d("sbs");
        ok(at + "a 3D the vendor does not take: the original frame back at once", r.td.format == ThreeDHal.FORMAT_OFF
                && pic.fd == 1 && !frame.owes());
        r.td.takes = true;
        // the vendor does not take the off of the original frame: the pick fails, no 3D call is sent
        pic.fdStuck = true;
        r.clear();
        pic.log.clear();
        Mt9681FeaturesTest.Set3d stuck = r.set3d("sbs");
        Result stuckAnswer = stuck.now != null ? stuck.now : stuck.later;
        ok(at + "the off of the original frame not taken: FAILED, no 3D call, nothing owed", stuckAnswer != null
                && stuckAnswer.kind == ResultKind.FAILED && !has(r.td.log, "enable3D") && pic.fd == 1 && !frame.owes());
        pic.fdStuck = false;
        // as 2D is a 3D mode as well (the vendor refuses every format on that timing)
        r.set3d("sbs_2d");
        ok(at + "3D as 2D: the original frame off, 3D on", r.td.to2d && r.td.format == ThreeDHal.FORMAT_SBS && pic.fd == 0);
        r.set3d("off");
        drain(r, 3);
        ok(at + "  3D off: back", pic.fd == 1);
        // the original frame off already: nothing written, nothing owed
        r.read();                                                           // the menu reads again (host.menuChanged)
        ok(at + "motion compensation low", r.set(memc, "low").kind == ResultKind.DONE && pic.fd == 0 && pic.memc == 1);
        r.clear();
        pic.log.clear();
        r.set3d("sbs");
        ok(at + "  3D on: low stays, nothing written, nothing owed", r.td.format == ThreeDHal.FORMAT_SBS && pic.memc == 1
                && !has(pic.log, "toggleFDBoost") && !has(pic.log, "setMemcLevel") && !frame.owes());
        r.set3d("off");
        drain(r, 3);
        // option off: stock again
        ok(at + "option off: stored", r.set(row, "off").kind == ResultKind.DONE && "off".equals(r.read().get(row)));
        pic.fd = 1;
        r.set3d("sbs");
        drain(r, 3);
        ok(at + "  off: the original frame stays, no 3D (stock)", pic.fd == 1 && r.td.format == ThreeDHal.FORMAT_OFF);
        PictureHolds.use(null);
        ok(at + "no store: reads off, takes nothing", "off".equals(r.read().get(row)) && r.set(row, "on").kind != ResultKind.DONE);
    }

    /**
     * The vendor's picture keys of the original frame (MT9681 xgimipq.db settings_field_info: memc and frame_multix per
     * window-input-mode-videotype, the game picture 4 included): the game mode switch (146) loads the game picture's own
     * value and its end the user's picture's again, as DispDispatchV4::_setGameModeState switches the key.
     */
    static final class GameKeys {
        int userFd, userMemc, gameFd, gameMemc;

        GameKeys(Mt9681FeaturesTest.Rig r, Rs30RowsTest.FakePicture pic) {
            r.hdmi.onGameState = () -> {
                boolean starts = r.hdmi.prop[0] != 0;                        // 146(0) while game mode is off
                if (starts) {
                    userFd = pic.fd;
                    userMemc = pic.memc;
                    pic.fd = gameFd;
                    pic.memc = gameMemc;
                } else {
                    gameFd = pic.fd;
                    gameMemc = pic.memc;
                    pic.fd = userFd;
                    pic.memc = userMemc;
                }
            };
        }
    }

    /**
     * Allow original frame rate in game mode (org.lumen.aipq.GameOriginalFrame over PictureSequences.frame3d,
     * X50GameFrame): the Game page row where the model's motion compensation offers the original frame (ModelMenu
     * ORIGINAL_FRAME; the TITAN v1.2.99 adds the stock timing step, RealCinema.timingStep), off by default = stock: game
     * mode loads the game picture's own value (off) and Lumen
     * reads nothing. On: the user's original frame seen outside game mode (the game mode row's write looks first) goes
     * into the game picture with 160(0, 1) once game mode runs (X50GameAuto's re-send moment); game mode ending needs no
     * write; the game picture's own value comes back with 160(0, 0) and 31(0, 0) when the user's value is another level
     * or the option goes off. Ultra 120 Hz on (the stock refusal) and another HDR type or input leave it alone.
     */
    static void frameGame(String m, String firmware) throws Exception {
        java.util.Map<String, Integer> store = keepStore();
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig(m, pic, pro, null, firmware);
        openMode(r);
        String at = m + (firmware.isEmpty() ? "" : " " + firmware) + ", original frame in game mode: ";
        FeatureId row = FeatureId.GAME_NATIVE_FPS;
        Set<FeatureId> impl = r.f.implemented();
        boolean has = ModelMenu.ORIGINAL_FRAME.contains(ModelMenu.of(m)) && impl.contains(FeatureId.PICTURE_MEMC)
                && impl.contains(FeatureId.GAME_MODE);
        ok(at + "the row " + (has ? "is" : "is not") + " this unit's (game mode and the original frame)", impl.contains(row) == has);
        if (!has) {
            ok(at + "no row: the option is refused, nothing read", r.set(row, "on").kind != ResultKind.DONE
                    && r.read().get(row) == null);
            pic.log.clear();
            r.clear();
            ok(at + "no row: the driver reads nothing", X50GameFrame.look(r.hdmi, pro, pic, impl).startsWith("kept: no row")
                    && pic.log.isEmpty() && r.all().isEmpty());
            PictureHolds.use(null);
            return;
        }
        org.lumen.aipq.GameOriginalFrame e = PictureHolds.frameGame();
        GameKeys keys = new GameKeys(r, pic);
        String here = org.lumen.aipq.GameOriginalFrame.where(2, 0);
        r.hdmi.source = 2;
        pro.hdrType = 0;
        pic.fd = 1;                                                         // the user's original frame
        r.hdmi.prop = new int[]{1, 0, r.hdmi.option};                       // game mode off
        ok(at + "off by default (stock)", "off".equals(r.read().get(row)) && !e.on());
        // off: a game mode start loads the game picture (its own original frame: off), Lumen reads and writes nothing
        r.clear();
        pic.log.clear();
        ok(at + "off: the game mode row starts game mode", r.set(FeatureId.GAME_MODE, "on").kind == ResultKind.DONE
                && r.hdmi.prop[0] == 0 && pic.fd == 0);
        ok(at + "off: no original frame write around the start (the row's read-back only)", !has(pic.log, "toggleFDBoost")
                && !has(pic.log, "setMemcLevel"));
        pic.log.clear();
        r.clear();
        ok(at + "off: the re-send moment reads nothing", X50GameFrame.look(r.hdmi, pro, pic, impl).startsWith("kept: option off")
                && pic.log.isEmpty() && r.all().isEmpty());
        ok(at + "off: game mode as stock, the original frame off", pic.fd == 0);
        // on, in game mode: stored and read back; the user's value is not known yet (seen only outside game mode)
        pic.log.clear();
        ok(at + "on: stored and read back", r.set(row, "on").kind == ResultKind.DONE
                && Integer.valueOf(1).equals(store.get(org.lumen.aipq.GameOriginalFrame.OPTION)) && "on".equals(r.read().get(row)));
        ok(at + "on in game mode, the user's value unknown: nothing written", !has(pic.log, "toggleFDBoost") && pic.fd == 0);
        // game mode ends (the user's picture with its original frame back), then the game mode row starts it again
        ok(at + "game mode off", r.set(FeatureId.GAME_MODE, "off").kind == ResultKind.DONE && pic.fd == 1);
        r.clear();
        pic.log.clear();
        ok(at + "game mode on: the row's write notes the user's original frame first", r.set(FeatureId.GAME_MODE, "on").kind
                == ResultKind.DONE && e.keeps(here) && pic.fd == 0 && !has(pic.log, "toggleFDBoost"));
        // X50GameAuto's re-send moment after the start: the original frame into the game picture
        pic.log.clear();
        r.clear();
        String l = X50GameFrame.look(r.hdmi, pro, pic, impl);
        ok(at + "game mode runs: the original frame with 160(0, 1)" + (pic.originalTimingStep() ? " and setOutputTiming(6)" : "")
                + ", read back (" + l + ")", pic.fd == 1
                && has(pic.log, "toggleFDBoost(0,1)") && !has(pic.log, "setMemcLevel") && e.owes(here)
                && r.all().contains("148") && r.all().contains("4") && has(pro.log, "78")
                && has(pic.log, "setOutputTiming(6)") == pic.originalTimingStep() && !has(pic.log, "getImaxType"));
        pic.log.clear();
        X50GameFrame.look(r.hdmi, pro, pic, impl);
        ok(at + "the next moment: already on, nothing written", !has(pic.log, "toggleFDBoost") && pic.fd == 1);
        ok(at + "the motion row in game mode still closed (stock)", r.set(FeatureId.PICTURE_MEMC, "low").kind == ResultKind.REFUSED
                && pic.fd == 1);
        // another HDR type on the same input: the user's value of HDR10 is unknown, nothing written
        pro.hdrType = 1;
        pic.fd = 0;
        pic.log.clear();
        X50GameFrame.look(r.hdmi, pro, pic, impl);
        ok(at + "HDR10 in game mode, never seen outside: nothing written", !has(pic.log, "toggleFDBoost") && pic.fd == 0);
        pro.hdrType = 0;
        pic.fd = 1;
        // game mode ends: the vendor loads the user's picture, nothing to write
        r.set(FeatureId.GAME_MODE, "off");
        pic.log.clear();
        X50GameFrame.look(r.hdmi, pro, pic, impl);
        ok(at + "game mode ends: the user's original frame as it was, no write", pic.fd == 1 && !has(pic.log, "toggleFDBoost")
                && !has(pic.log, "setMemcLevel") && e.owes(here));
        // the user picks medium outside game mode: the game picture gets its own value back at the next game look
        ok(at + "medium outside game mode", r.set(FeatureId.PICTURE_MEMC, "medium").kind == ResultKind.DONE && pic.memc == 2);
        X50GameFrame.look(r.hdmi, pro, pic, impl);
        ok(at + "  noted: no original frame to keep", !e.keeps(here));
        r.set(FeatureId.GAME_MODE, "on");
        ok(at + "  the game picture loads the original frame Lumen left there", pic.fd == 1);
        pic.log.clear();
        X50GameFrame.look(r.hdmi, pro, pic, impl);
        ok(at + "  its own value back with 160(0, 0) and 31(0, 0), medium never carried, no timing", pic.fd == 0 && pic.memc == 0
                && has(pic.log, "toggleFDBoost(0,0)") && has(pic.log, "setMemcLevel(0,0)") && !e.owes(here)
                && !has(pic.log, "setOutputTiming"));
        r.set(FeatureId.GAME_MODE, "off");
        ok(at + "  the user's medium after the game", pic.memc == 2 && pic.fd == 0);
        // the original frame again outside game mode, then the option goes off in game mode: the game picture's own back
        ok(at + "the original frame again", r.set(FeatureId.PICTURE_MEMC, "original").kind == ResultKind.DONE && pic.fd == 1);
        r.set(FeatureId.GAME_MODE, "on");
        X50GameFrame.look(r.hdmi, pro, pic, impl);
        ok(at + "  kept in game mode", pic.fd == 1 && e.owes(here));
        pic.log.clear();
        ok(at + "option off in game mode: stored, the game picture's own value back at once", r.set(row, "off").kind
                == ResultKind.DONE && !e.on() && pic.fd == 0 && has(pic.log, "toggleFDBoost(0,0)") && !e.owes(here));
        pic.log.clear();
        r.clear();
        ok(at + "option off, nothing owed: stock, nothing read", X50GameFrame.look(r.hdmi, pro, pic, impl)
                .startsWith("kept: option off") && pic.log.isEmpty() && r.all().isEmpty());
        r.set(FeatureId.GAME_MODE, "off");
        ok(at + "  the user's original frame after the game", pic.fd == 1);
        // Ultra 120 Hz on in game mode: stock refuses the original frame, nothing written
        r.set(row, "on");
        X50GameFrame.look(r.hdmi, pro, pic, impl);
        r.set(FeatureId.GAME_MODE, "on");
        pic.timing = PictureSequences.TIMING_120;
        pic.log.clear();
        X50GameFrame.look(r.hdmi, pro, pic, impl);
        ok(at + "Ultra 120 Hz on: the stock refusal stands, nothing written", pic.fd == 0 && !has(pic.log, "toggleFDBoost")
                && !e.owes(here));
        pic.timing = 0;
        // another input (no HDMI on screen): nothing read past the input
        r.hdmi.source = 0;
        pic.log.clear();
        ok(at + "no HDMI input on screen: nothing read", X50GameFrame.look(r.hdmi, pro, pic, impl).startsWith("kept: no HDMI")
                && pic.log.isEmpty());
        r.hdmi.source = 2;
        // the store outlives a restart: the option, the user's value and the debt
        X50GameFrame.look(r.hdmi, pro, pic, impl);
        ok(at + "kept again", pic.fd == 1 && e.owes(here));
        PictureHolds.use(new org.lumen.aipq.PictureHold.Store() {
            @Override public int get(String key, int none) { return store.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) { store.put(key, value); return true; }
        });
        ok(at + "after a restart: on, kept and owed", PictureHolds.frameGame().on() && PictureHolds.frameGame().keeps(here)
                && PictureHolds.frameGame().owes(here));
        r.hdmi.onGameState = null;
        PictureHolds.use(null);
        ok(at + "no store: reads off, takes nothing", "off".equals(r.read().get(row)) && r.set(row, "on").kind != ResultKind.DONE);
    }

    /**
     * Where the option row stands (Mt9681Features.withFrameGame): only with the game mode row and the motion row next to the
     * original frame of the model; and on a unit whose motion client is missing the row refuses the option and stores
     * nothing (X50HdmiRows: its write needs the motion row's calls).
     */
    static void frameGameRows() throws Exception {
        Set<FeatureId> both = java.util.EnumSet.of(FeatureId.GAME_MODE, FeatureId.PICTURE_MEMC);
        ok("original frame in game mode: the row with game mode and the motion row",
                Mt9681Features.withFrameGame(both, "G0111").contains(FeatureId.GAME_NATIVE_FPS));
        ok("original frame in game mode: no game mode row, no option",
                !Mt9681Features.withFrameGame(java.util.EnumSet.of(FeatureId.PICTURE_MEMC), "G0111").contains(FeatureId.GAME_NATIVE_FPS));
        ok("original frame in game mode: no motion row, no option",
                !Mt9681Features.withFrameGame(java.util.EnumSet.of(FeatureId.GAME_MODE), "G0111").contains(FeatureId.GAME_NATIVE_FPS));
        ok("original frame in game mode: no original frame in the model's motion row, no option",
                !Mt9681Features.withFrameGame(both, "G0170").contains(FeatureId.GAME_NATIVE_FPS));
        java.util.Map<String, Integer> store = keepStore();
        try {
            Mt9681FeaturesTest.Rig r = new Mt9681FeaturesTest.Rig("G0111", null, new ProPictureTest.FakePro(), null, "");
            ok("original frame in game mode, no motion client: the row is the model's",
                    r.f.implemented().contains(FeatureId.GAME_NATIVE_FPS));
            ok("original frame in game mode, no motion client: the option refused, nothing stored, nothing read",
                    r.set(FeatureId.GAME_NATIVE_FPS, "on").kind != ResultKind.DONE && !PictureHolds.frameGame().on()
                    && store.isEmpty() && r.read().get(FeatureId.GAME_NATIVE_FPS) == null);
        } finally {
            PictureHolds.use(null);
        }
    }

    static Mt9681FeaturesTest.Rig rig(String model, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro) {
        return new Mt9681FeaturesTest.Rig(model, pic, pro);
    }

    static boolean has(List<String> log, String s) {
        for (String l : log) if (l.contains(s)) return true;
        return false;
    }

    static void antiRbe(String m) {
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = rig(m, pic, pro);
        if (!r.f.implemented().contains(FeatureId.PICTURE_ANTI_RBE)) {
            ok(m + ": no anti rainbow row, nothing to keep", true);
            return;
        }
        r.hal.picMode = r.hal.menu.pictureModes()[0];
        pro.lightMode = 24;                                       // D65
        pic.onRbe = () -> pro.lightMode = 0;                      // the vendor puts standard back
        pro.log.clear();
        boolean done = r.set(FeatureId.PICTURE_ANTI_RBE, "on").kind == ResultKind.DONE;
        ok(m + ": anti rainbow on keeps D65 (4(24) after the switch, 5 read back)", done && pic.rbe == 1 && pro.lightMode == 24
                && has(pro.log, "4 setDlpLumensMode(24)"));
        pic.onRbe = null;
        pro.log.clear();
        r.set(FeatureId.PICTURE_ANTI_RBE, "off");
        ok(m + ": a switch that leaves the colour temperature alone writes no colour temperature", pic.rbe == 0
                && !has(pro.log, "setDlpLumensMode") && has(pro.log, "5 getDlpLumensMode()"));
        for (int office : new int[]{ProPictureSequences.MODE_OFFICE, ProPictureSequences.MODE_OFFICE_X50}) {
            r.hal.picMode = office;                               // stock refuses the colour temperature there
            pic.onRbe = () -> pro.lightMode = 0;
            pro.lightMode = 24;
            pro.log.clear();
            r.set(FeatureId.PICTURE_ANTI_RBE, "on");
            ok(m + ": office mode " + office + ": the switch runs alone, the colour temperature is not written back",
                    pic.rbe == 1 && pro.lightMode == 0 && !has(pro.log, "setDlpLumensMode"));
            pic.onRbe = null;
            r.set(FeatureId.PICTURE_ANTI_RBE, "off");
        }
    }

    /**
     * The rainbow reduction mode (stock TITAN dianahy* picture_anti_rbe_entrance, PictureRepository and PictureViewModel
     * of the 1.2.99 newsettings): shown while rainbow reduction is on (203), the mode 204, written with 206(mode) and
     * read back; enhanced greyed and refused while Boost is on (152 reads 1), standard always open. Only the TITAN
     * models have it: elsewhere nothing reads or writes 204 / 206.
     */
    static void antiRbeMode(String m) {
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = rig(m, pic, pro);
        FeatureId f = FeatureId.PICTURE_ANTI_RBE_MODE;
        boolean titan = m.startsWith("H006");
        ok(m + ": the rainbow reduction mode row " + (titan ? "is" : "is not") + " the model's", r.f.implemented().contains(f) == titan
                && Mt9681Features.featuresOf(m).contains(f) == titan);
        r.hal.picMode = r.hal.menu.pictureModes()[0];
        pic.rbe = 0;
        pic.rbeMode = PictureHal.RBE_ENHANCED;
        pic.log.clear();
        MenuState s = r.read();
        if (!titan) {
            Result x = r.set(f, "enhanced");
            ok(m + ": no mode row: nothing reads or writes 204 / 206, a write is refused", x.kind == ResultKind.REFUSED
                    && !has(pic.log, "RainbowReductionLevel") && s.get(f) == null);
            return;
        }
        ok(m + ": the mode is a firmware row of the switch's table (GmpfFirmware.RAINBOW_REDUCTION: 203 to 206)",
                X50FirmwareRows.firmwareOf(f) == org.lumen.hal.GmpfFirmware.RAINBOW_REDUCTION
                && X50FirmwareRows.firmwareOf(FeatureId.PICTURE_ANTI_RBE) == org.lumen.hal.GmpfFirmware.RAINBOW_REDUCTION
                && Mt9681Features.featuresOf(m, "v1.3.38").contains(f) && Mt9681Features.featuresOf(m, "").contains(f));
        ok(m + ": rainbow reduction off: the mode row hidden, 204 not read", s.hidden(f) && s.get(f) == null
                && !has(pic.log, "getRainbowReductionLevel"));
        Result x = r.set(f, "standard");
        ok(m + ": rainbow reduction off: a mode write refused, 206 not sent", x.kind == ResultKind.REFUSED
                && X50MenuTokens.R_UNAVAILABLE.equals(x.reason) && !has(pic.log, "setRainbowReductionLevel"));
        pic.rbe = 1;
        r.hal.lensDisp = 0;
        s = r.read();
        ok(m + ": rainbow reduction on: the mode shown, 204 reads enhanced, enhanced open without Boost", !s.hidden(f)
                && "enhanced".equals(s.get(f)) && !s.greyed(f, "enhanced") && !s.greyed(f, "standard"));
        pic.log.clear();
        x = r.set(f, "standard");
        ok(m + ": standard: 206(0), read back standard", x.kind == ResultKind.DONE && pic.rbeMode == PictureHal.RBE_STANDARD
                && pic.log.contains("setRainbowReductionLevel(0)") && "standard".equals(x.after.get(f)));
        pic.log.clear();
        x = r.set(f, "enhanced");
        ok(m + ": enhanced without Boost: 206(1), read back enhanced", x.kind == ResultKind.DONE
                && pic.rbeMode == PictureHal.RBE_ENHANCED && pic.log.contains("setRainbowReductionLevel(1)")
                && "enhanced".equals(x.after.get(f)));
        r.hal.lensDisp = Hal.LENS_DISP_BOOST;
        pic.rbeMode = PictureHal.RBE_STANDARD;
        s = r.read();
        ok(m + ": Boost on: enhanced greyed, standard open", s.greyed(f, "enhanced") && !s.greyed(f, "standard")
                && "standard".equals(s.get(f)));
        pic.log.clear();
        x = r.set(f, "enhanced");
        ok(m + ": enhanced while Boost is on: refused with the Boost note, 206 not sent", x.kind == ResultKind.REFUSED
                && X50MenuTokens.R_NOT_BOOST.equals(x.reason) && !has(pic.log, "setRainbowReductionLevel")
                && pic.rbeMode == PictureHal.RBE_STANDARD);
        pic.log.clear();
        x = r.set(f, "standard");
        ok(m + ": standard while Boost is on: 206(0)", x.kind == ResultKind.DONE && pic.log.contains("setRainbowReductionLevel(0)"));
        pic.log.clear();
        x = r.set(f, "high");
        ok(m + ": an unknown mode: failed, nothing sent", x.kind == ResultKind.FAILED && !has(pic.log, "setRainbowReductionLevel"));
        pic.takes = false;
        r.hal.lensDisp = 0;
        x = r.set(f, "enhanced");
        ok(m + ": the vendor keeps standard: the write reads back standard and fails", x.kind != ResultKind.DONE
                && pic.rbeMode == PictureHal.RBE_STANDARD);
        pic.takes = true;
    }

    static void sharpness(String m) {
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = rig(m, pic, pro);
        int[] ids = r.hal.menu.pictureModes();
        List<String> tokens = r.hal.menu.pictureTokens();
        int from = -1, to = -1;
        for (int i = 0; i < ids.length; i++) {
            boolean closed = ids[i] == PictureSettingsRule.MODE_AI || ids[i] == PictureSettingsRule.MODE_PERFORMANCE;
            if (closed) continue;
            if (from < 0) from = i;
            else if (to < 0) to = i;
        }
        r.hal.picMode = ids[from];
        r.hal.pic.put(PictureItem.SHARPNESS, 0);
        r.clear();
        boolean done = r.set(FeatureId.PICTURE_MODE, tokens.get(to)).kind == ResultKind.DONE;
        int a = r.hal.log.indexOf("setSHARPNESS(0,1)"), b = r.hal.log.lastIndexOf("setSHARPNESS(0,0)");
        ok(m + ": a picture mode change sends the stored sharpness again (1 then 0, read back)", done && a >= 0 && b > a
                && r.hal.log.lastIndexOf("getSHARPNESS") > b && r.hal.pic.get(PictureItem.SHARPNESS) == 0);
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] != PictureSettingsRule.MODE_AI) continue;
            r.hal.picMode = ids[to];
            r.clear();
            r.set(FeatureId.PICTURE_MODE, tokens.get(i));
            ok(m + ": into AI (the picture page closed) no sharpness write", !has(r.hal.log, "setSHARPNESS"));
        }
    }

    static void toneMapping(String m) {
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = rig(m, pic, pro);
        if (!r.f.implemented().contains(FeatureId.PICTURE_HDR_MAPPING)) {
            ok(m + ": no tone mapping row, nothing to keep", true);
            return;
        }
        r.hal.picMode = r.hal.menu.pictureModes()[0];
        pro.hdrType = 1;                                          // HDR10
        pro.hdrMapping = 1;
        r.hdmi.onGameState = () -> pro.hdrMapping = 0;           // the vendor drops it on the switch
        pro.log.clear();
        boolean done = r.set(FeatureId.GAME_MODE, "on").kind == ResultKind.DONE;
        ok(m + ": game mode on keeps the tone mapping (174(1) after the switch, 175 read back)", done && pro.hdrMapping == 1
                && has(pro.log, "174 ToggleHDRDyToneMapping(0,1)"));
        pro.hdrType = 0;                                          // SDR: the row cannot be written, the switch alone
        pro.log.clear();
        r.set(FeatureId.GAME_MODE, "off");
        ok(m + ": SDR = the switch alone, no tone mapping written", !has(pro.log, "174 "));
        r.hdmi.onGameState = null;
        gamePick(m, r, pro);
    }

    /** The app's preference on the host. */
    static final class Pick implements GameHdr.Store {
        int v = GameHdr.NONE;

        @Override public int load() { return v; }
        @Override public void save(int mode) { v = mode; }
    }

    /**
     * The game mode's HDR pick (core GameHdr) on the picture settings' tone mapping row: a write in game mode with HDR10
     * is the pick (148 read after it), outside game mode it is not; with a pick the game mode switch runs alone (the
     * pick comes back at the re-send after the vendor's game mode event, X50GameAuto), without one the TITAN keep stays.
     */
    static void gamePick(String m, Mt9681FeaturesTest.Rig r, ProPictureTest.FakePro pro) {
        Pick store = new Pick();
        GameHdr.install(store);
        try {
            for (int id : r.hal.menu.pictureModes()) {             // a mode whose picture settings page opens (not AI,
                if (id != PictureSettingsRule.MODE_AI && id != PictureSettingsRule.MODE_PERFORMANCE   // Performance or
                        && ProPictureSequences.hdrMappingAllowed(1, id)) {                            // IMAX)
                    r.hal.picMode = id;
                    break;
                }
            }
            pro.hdrType = 1;
            pro.hdrMapping = 1;
            r.hdmi.prop = new int[]{1, 0, r.hdmi.option};        // game mode off
            r.clear();
            ok(m + ": tone mapping off outside game mode is written", r.set(FeatureId.PICTURE_HDR_MAPPING, "off").kind
                    == ResultKind.DONE && pro.hdrMapping == 0);
            ok(m + ": outside game mode it is not the game pick", store.v == GameHdr.NONE);
            r.hdmi.prop = new int[]{0, 0, r.hdmi.option};         // game mode on
            pro.hdrMapping = 1;
            r.clear();
            ok(m + ": tone mapping off in game mode with HDR10 is written", r.set(FeatureId.PICTURE_HDR_MAPPING, "off").kind
                    == ResultKind.DONE && pro.hdrMapping == 0);
            ok(m + ": in game mode with HDR10 it is the game pick (off)", store.v == GameHdr.OFF);
            ok(m + ": the pick needs the game state read after the write", r.hdmi.log.contains("148"));
            // with a pick the game mode switch runs alone: no tone mapping write of the keep
            r.hdmi.prop = new int[]{1, 0, r.hdmi.option};
            pro.hdrMapping = 1;
            r.hdmi.onGameState = () -> pro.hdrMapping = 1;       // the vendor's dtmo: tone mapping on at the start
            pro.log.clear();
            boolean done = r.set(FeatureId.GAME_MODE, "on").kind == ResultKind.DONE;
            ok(m + ": with a pick the game mode switch runs alone, no 174 of the keep", done && !has(pro.log, "174 "));
            r.hdmi.onGameState = null;
        } finally {
            GameHdr.install(null);
        }
    }

    /** The picture settings rows in game mode: written and read back, except the rows that add delay. */
    static void gameOpen() {
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        Mt9681FeaturesTest.Rig r = rig("H0062", pic, pro);
        r.hal.picMode = r.hal.menu.pictureModes()[0];
        r.hdmi.prop = new int[]{0, 0, r.hdmi.option};             // game mode on
        r.read();
        r.clear();
        ok("game on: contrast is written and read back", r.set(FeatureId.PQ_CONTRAST, "40").kind == ResultKind.DONE
                && r.hal.pic.get(PictureItem.CONTRAST) == 40);
        r.clear();
        ok("game on: the colour temperature is written", r.set(FeatureId.PICTURE_COLOR_TEMP, "d65").kind == ResultKind.DONE
                && pro.lightMode == 24);
        if (r.f.implemented().contains(FeatureId.PICTURE_NOISE)) {
            pro.log.clear();
            ProjectorFeaturesView.Result x = ProjectorFeaturesView.of(r.set(FeatureId.PICTURE_NOISE, "high"));
            ok("game on: noise reduction stays closed (adds delay), nothing sent", x.refused
                    && PictureSettingsRule.NOTE_GAME.equals(x.reason) && !has(pro.log, "29 set3DNR"));
        }
        if (r.f.implemented().contains(FeatureId.PICTURE_MEMC)) {
            pic.log.clear();
            ProjectorFeaturesView.Result x = ProjectorFeaturesView.of(r.set(FeatureId.PICTURE_MEMC, "off"));
            ok("game on: motion compensation stays closed", x.refused && PictureSettingsRule.NOTE_GAME.equals(x.reason));
        }
    }

    /** The two fields of a result the checks read. */
    static final class ProjectorFeaturesView {
        static final class Result {
            boolean refused;
            String reason;
        }

        static Result of(org.lumen.menu.ProjectorFeatures.Result r) {
            Result x = new Result();
            x.refused = r != null && r.kind == ResultKind.REFUSED;
            x.reason = r == null ? null : r.reason;
            return x;
        }
    }
}
