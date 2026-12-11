// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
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
        frameGameLatency();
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
            blackFrame(m);
        }
        // after Full frame to black: its reads stay where the golden has them, these come after
        for (String m : new String[]{"H0061", "H0062", "H0063", "G0111", "G0100", "G0155", "G0170", "G0171", "G0114", "G0115",
                "G0124", "G0125", "G0109", "G0110", "G0104"}) {
            dynamicLight(m);
            dynamicLightModule(m);
        }
        // after Dynamic laser: the Full frame to black module's reads come last in the golden
        for (String m : new String[]{"H0061", "H0062", "H0063", "G0111", "G0100", "G0155", "G0170", "G0171", "G0114", "G0115",
                "G0124", "G0125", "G0109", "G0110", "G0104"}) {
            blackFrameModule(m);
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
    static int pageMode(X50FeaturesTest.Rig r) {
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

    /** One check of every held setting of the rig's model, as X50AiPq runs it on the HAL thread after a trigger. */
    static int checkAll(X50FeaturesTest.Rig r, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro) {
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
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m, pic, pro, null, firmware);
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
                    && (!ai || r.read().hidden(FeatureId.PICTURE_AI_CONTRAST)));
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
        ok(at + "option off, HDR10: the AI contrast and local contrast rows gone again (stock)", (!ai || r.read().hidden(FeatureId.PICTURE_AI_CONTRAST))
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
    static int blackMode(X50FeaturesTest.Rig r) {
        for (int mode : r.hal.menu.pictureModes()) {
            if (mode != 10 && mode != ProPictureSequences.MODE_IMAX && Sequences.dynamicBlackAllowed(mode)) return mode;
        }
        return r.hal.menu.pictureModes()[0];
    }

    /** Runs the rig's timers (the 3D read-back, the watch, its read after Off) until none is left, at most n rounds. */
    static void drain(X50FeaturesTest.Rig r, int n) {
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
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m, pic, pro, null, firmware);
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
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m, pic, pro);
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
     * Turn off rainbow reduction in 3D where the model offers the row but the adapter has no picture client (X50Features
     * takes null where there is none): the row reads nothing and the option is refused, nothing stored
     * (X50PictureRows.rbeOff3dRow guards the write as it guards the read).
     */
    /**
     * The module capabilities of the family (X50ModuleCaps, Lumen Core's "frames" and "dble" for the Store modules): ONE
     * capture for every module; "lit" captures a frame for Turn off light on black frames and renews its light lease;
     * "stats" of Dynamic laser is that frame's while the lit client captures, a frame of its own otherwise; "level" (the
     * brightest 0.05 %, ClipGuard); the capture closes with its last client (close or the lease); a DBLE lease that is
     * taken once, renewed by calls, refused while Dynamic laser holds DBLE, and ends by itself or when the client dies.
     */
    static void moduleCaps() throws Exception {
        long[] now = {0};
        java.util.List<String> log = new java.util.ArrayList<>();
        java.util.List<Object> renewed = new java.util.ArrayList<>();
        boolean[] busy = {false};
        long[] took = {0}, dbleTook = {0};
        X50ModuleCaps.Capture capture = new X50ModuleCaps.Capture() {
            org.lumen.aipq.FrameStats last;
            long at;

            @Override public boolean open() { log.add("open"); return true; }

            @Override public int next(int black, int noiseMax, int allow) {
                log.add("capture " + black);
                now[0] += took[0];
                last = org.lumen.aipq.FrameStats.flat(250, 10);
                at = now[0];
                return 7;
            }

            @Override public void wantStats(int bar, int subtitle) {}

            @Override public org.lumen.aipq.FrameStats lastStats(long t, long maxAge) {
                return last != null && t - at <= maxAge ? last : null;
            }

            @Override public void close() { log.add("close"); }

            @Override public int width() { return 640; }

            @Override public int height() { return 360; }
        };
        X50ModuleCaps c = new X50ModuleCaps(capture, new X50ModuleCaps.Dble() {
            @Override public void off() { log.add("dble off"); now[0] += dbleTook[0]; }

            @Override public void back() { log.add("dble back"); }

            @Override public boolean busy() { return busy[0]; }
        }, Runnable::run, () -> now[0], renewed::add, () -> false);
        ok("module caps: frames.level = the brightest 0.05 % (a flat 250: its bin)",
                Integer.valueOf(252).equals(c.frames("level", null, "clipguard").get("level"))
                        && log.equals(java.util.List.of("open", "capture 16")));
        ok("module caps: an unknown verb is no verb", c.frames("other", null, "x") == null);
        ok("module caps: every capture is numbered: a second level call = frame 2",
                Long.valueOf(2).equals(c.frames("level", null, "clipguard").get("seq")));
        log.clear();
        java.util.Map<String, Object> lit = c.frames("lit", java.util.Map.of("black", 8, "noise_max", 32, "allowance", 100), "fftb");
        ok("module caps: lit captures a frame with the module's black level, renews its light lease",
                Integer.valueOf(7).equals(lit.get("lit")) && Boolean.FALSE.equals(lit.get("user_off"))
                        && log.equals(java.util.List.of("capture 8")) && renewed.contains("fftb"));
        now[0] = 100;
        java.util.Map<String, Object> st = c.frames("stats", null, "dl");
        ok("module caps: stats while lit captures = that frame's, no second capture", log.size() == 1
                && Integer.valueOf(250).equals(st.get("mean")) && st.get("hist") instanceof int[]);
        ok("module caps: stats per frame: the lit frame's number, its age (100 ms), the peak = DBLE's brightest 0.05 %",
                Long.valueOf(3).equals(st.get("seq")) && Integer.valueOf(100).equals(st.get("age_ms"))
                        && Integer.valueOf(252).equals(st.get("peak")) && Integer.valueOf(0).equals(st.get("capture_ms")));
        java.util.Map<String, Object> again = c.frames("stats", null, "cg");
        ok("module caps: a second reader of the same frame gets the same number (a module counts each frame once)",
                Long.valueOf(3).equals(again.get("seq")) && log.size() == 1);
        now[0] = 500;
        took[0] = 12;
        java.util.Map<String, Object> own = c.frames("stats", null, "dl");
        took[0] = 0;
        ok("module caps: stats with lit idle past 300 ms = a frame of its own", log.size() == 2);
        ok("module caps: its own frame: the next number, what the capture took (12 ms), age 0",
                Long.valueOf(4).equals(own.get("seq")) && Integer.valueOf(12).equals(own.get("capture_ms"))
                        && Integer.valueOf(0).equals(own.get("age_ms")));
        c.closeFor("fftb");
        c.closeFor("clipguard");
        c.closeFor("cg");
        ok("module caps: the capture stays while a client is left", !log.contains("close") && c.capturing());
        c.closeFor("dl");
        ok("module caps: the last client closes it", log.contains("close") && !c.capturing());
        log.clear();
        now[0] = 1000;
        c.frames("lit", null, "fftb");
        now[0] = 4100;
        c.tick();
        ok("module caps: a client silent over 3 s is dropped, the capture closes", log.contains("close") && !c.capturing());
        dbleTook[0] = 7;
        java.util.Map<String, Object> d = c.dble("off");
        dbleTook[0] = 0;
        ok("module caps: dble.off takes DBLE off once", Boolean.FALSE.equals(d.get("busy"))
                && log.get(log.size() - 1).equals("dble off"));
        ok("module caps: dble answers what the vendor's DBLE call took (7 ms)", Integer.valueOf(7).equals(d.get("dble_ms")));
        now[0] = 6000;
        c.dble("off");
        ok("module caps: a renewal sends nothing", log.stream().filter("dble off"::equals).count() == 1);
        now[0] = 8500;
        c.tick();
        ok("module caps: a lease renewed 2.5 s ago holds", c.held());
        now[0] = 9100;
        c.tick();
        ok("module caps: no renewal for over 3 s: DBLE back", !c.held() && log.get(log.size() - 1).equals("dble back"));
        busy[0] = true;
        ok("module caps: Dynamic laser holds DBLE: busy, nothing sent", Boolean.TRUE.equals(c.dble("off").get("busy"))
                && !c.held());
        busy[0] = false;
        c.dble("off");
        c.back();                                   // App: the client gone
        ok("module caps: the client dies: DBLE back", !c.held() && log.get(log.size() - 1).equals("dble back"));
        ok("module caps: the frames limits name the capture and no raw frame", "640".equals(c.frameLimits().get("width"))
                && "never".equals(c.frameLimits().get("raw")) && "pull".equals(c.frameLimits().get("rate")));
    }

    /** A module session as Lumen Core runs it (ModuleRun): the light it holds comes back when it stops with relight. */
    static final class FakeSession implements org.lumen.core.ModuleSession {
        boolean running, owed;
        int relit;

        @Override public void start() { running = true; }

        @Override public void stop(boolean relight) {
            running = false;
            if (relight && owed) {
                relit++;
                owed = false;
            }
        }

        @Override public void release(String why) {
            if (owed) {
                relit++;
                owed = false;
            }
        }

        @Override public void restore(boolean boot) {}

        @Override public void wake() {}

        @Override public boolean running() { return running; }
    }

    /**
     * Full frame to black (beta) (org.lumen.aipq.BlackFrame, X50BlackFrame): the row on every MT9681 model, whose profile
     * lists it (mt9681.menu.json: the stock frame capture service of every line), off by default = stock; on and off are
     * stored in the picture store and read back; the light calls of its session are BlackFrameTest's (lumen-aipq). A store
     * that does not take it fails the row and leaves the option off. An app start keeps the user's stored choice.
     */
    static void blackFrame(String m) throws Exception {
        java.util.Map<String, Integer> store = new java.util.HashMap<>();
        boolean[] refuse = {false};
        org.lumen.aipq.PictureHold.Store ps = new org.lumen.aipq.PictureHold.Store() {
            @Override public int get(String key, int none) { return store.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) {
                if (refuse[0]) return false;
                store.put(key, value);
                return true;
            }
        };
        X50BlackFrame.use(ps);
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m);
        FeatureId row = FeatureId.PICTURE_BLACK_FRAME;
        String at = m + ", full frame to black: ";
        ok(at + "the model offers the row", r.f.implemented().contains(row));
        ok(at + "the option reads off by default (stock)", "off".equals(r.read().get(row)));
        ok(at + "option on: stored and read back", r.set(row, "on").kind == ResultKind.DONE
                && Integer.valueOf(1).equals(store.get(org.lumen.aipq.BlackFrame.OPTION)) && "on".equals(r.read().get(row)));
        ok(at + "option off: stored and read back", r.set(row, "off").kind == ResultKind.DONE
                && Integer.valueOf(0).equals(store.get(org.lumen.aipq.BlackFrame.OPTION)) && "off".equals(r.read().get(row)));
        refuse[0] = true;
        ok(at + "a store that refuses: the row fails, the option stays off", r.set(row, "on").kind == ResultKind.FAILED
                && "off".equals(r.read().get(row)));
        refuse[0] = false;
        // 2026-12-10 «По дефолту выкл»: nothing stored (a new install) reads off; the user's own choice stays as he
        // set it across app starts, ON as well as OFF (no one-time reset: a stored value is only ever his)
        store.clear();
        X50BlackFrame.use(ps);
        ok(at + "nothing stored (a new install): off", "off".equals(r.read().get(row)) && store.isEmpty());
        r.set(row, "on");
        X50BlackFrame.use(ps);
        ok(at + "the user's ON survives the next app start", "on".equals(r.read().get(row)));
        r.set(row, "off");
        X50BlackFrame.use(ps);
        ok(at + "the user's OFF survives the next app start", "off".equals(r.read().get(row)));
        X50BlackFrame.use(null);
    }

    /**
     * Dynamic laser (beta) (org.lumen.aipq.DynamicLight, X50DynamicLight): the row on every MT9681 model, whose profile
     * lists it (mt9681.menu.json), off by default = stock; each preset token is stored as its number (1.. in the tuning's
     * order) in the picture store and read back as its token, off stores 0; an unknown token is refused with nothing
     * stored; a store that does not take it fails the row and leaves the option as it was. Only the store here: the
     * session's light calls are DynamicLightTest's (lumen-aipq), its start and stop X50DynamicLight's with the app.
     */
    static void dynamicLight(String m) throws Exception {
        java.util.Map<String, Integer> store = new java.util.HashMap<>();
        boolean[] refuse = {false};
        X50DynamicLight.use(new org.lumen.aipq.PictureHold.Store() {
            @Override public int get(String key, int none) { return store.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) {
                if (refuse[0]) return false;
                store.put(key, value);
                return true;
            }
        });
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m);
        FeatureId row = FeatureId.PICTURE_DYNAMIC_LIGHT;
        String at = m + ", dynamic laser: ";
        String key = org.lumen.aipq.DynamicLight.OPTION;
        ok(at + "the model offers the row", r.f.implemented().contains(row));
        ok(at + "the option reads off by default (stock)", "off".equals(r.read().get(row)) && !store.containsKey(key));
        java.util.List<org.lumen.aipq.DynamicLight.Preset> ps = org.lumen.aipq.DynamicLight.Tuning.DEFAULT.presets;
        for (int i = 0; i < ps.size(); i++) {
            String name = ps.get(i).name;
            ok(at + name + ": stored as " + (i + 1) + " and read back", r.set(row, name).kind == ResultKind.DONE
                    && Integer.valueOf(i + 1).equals(store.get(key)) && name.equals(r.read().get(row)));
        }
        ok(at + "off: stored as 0 and read back", r.set(row, "off").kind == ResultKind.DONE
                && Integer.valueOf(0).equals(store.get(key)) && "off".equals(r.read().get(row)));
        r.set(row, "balanced");
        ResultKind unknown;
        try {
            var x = r.set(row, "brightest");
            unknown = x == null ? null : x.kind;
        } catch (RuntimeException e) {
            unknown = null;
        }
        ok(at + "an unknown token: refused, nothing stored", unknown != ResultKind.DONE
                && Integer.valueOf(2).equals(store.get(key)) && "balanced".equals(r.read().get(row)));
        r.set(row, "off");
        refuse[0] = true;
        ok(at + "a store that refuses: the row fails, the option stays off", r.set(row, "deep").kind == ResultKind.FAILED
                && "off".equals(r.read().get(row)));
        X50DynamicLight.use(null);
    }

    /**
     * Dynamic laser (beta) as a Lumen Store module (org.lumen.module.dynamiclight, preinstalled on every MT9681 image):
     * the row and the rule live only while Lumen Core reports the module serving picture.dynamic_light. Without it the
     * menu shows no row (available false), the row reads nothing, a write is refused with nothing stored and a stored
     * preset does not run; the stored value stays and is the user's again when the module is back.
     */
    static void dynamicLightModule(String m) throws Exception {
        java.util.Map<String, Integer> store = new java.util.HashMap<>();
        X50DynamicLight.use(new org.lumen.aipq.PictureHold.Store() {
            @Override public int get(String key, int none) { return store.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) {
                store.put(key, value);
                return true;
            }
        });
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m);
        FeatureId row = FeatureId.PICTURE_DYNAMIC_LIGHT;
        String at = m + ", dynamic laser module: ";
        String key = org.lumen.aipq.DynamicLight.OPTION;
        ok(at + "installed: the row shows and reads off", r.f.available(row) && "off".equals(r.read().get(row)));
        ok(at + "installed: a preset is stored and runs", r.set(row, "balanced").kind == ResultKind.DONE
                && Integer.valueOf(2).equals(store.get(key)) && X50DynamicLight.on());
        X50DynamicLight.served(false);
        ok(at + "removed: no row in the menu", !r.f.available(row));
        ok(at + "removed: the row reads nothing", r.read().get(row) == null);
        ok(at + "removed: a write is refused, the stored preset stays", r.set(row, "deep").kind == ResultKind.REFUSED
                && Integer.valueOf(2).equals(store.get(key)));
        ok(at + "removed: the stored preset does not run", !X50DynamicLight.on());
        ok(at + "other rows stay available", r.f.available(FeatureId.PICTURE_BLACK_FRAME));
        X50DynamicLight.served(true);
        ok(at + "back: the user's preset is there and runs again", "balanced".equals(r.read().get(row))
                && X50DynamicLight.on());
        r.set(row, "off");
        ok(at + "back, set off: nothing runs", !X50DynamicLight.on());
        X50DynamicLight.use(null);
    }

    /**
     * Full frame to black (beta) as a Lumen Store module (org.lumen.module.blackframe, preinstalled on every MT9681
     * image, like Dynamic laser): the row and the session live only while Lumen Core reports the module serving
     * picture.black_frame. Installed: the row is where it was, off by default, a choice is stored and its session runs.
     * Removed: no row in the menu or over the network (available false), the row reads nothing, a write is refused with
     * nothing stored, the running session ends and gives the light back; the stored choice stays and is the user's again
     * when the module is back (no reset). Core's first answer at app start: no module = nothing ever started.
     */
    static void blackFrameModule(String m) throws Exception {
        java.util.Map<String, Integer> store = new java.util.HashMap<>();
        org.lumen.aipq.PictureHold.Store ps = new org.lumen.aipq.PictureHold.Store() {
            @Override public int get(String key, int none) { return store.getOrDefault(key, none); }

            @Override public boolean put(String key, int value) {
                store.put(key, value);
                return true;
            }
        };
        FakeSession run = new FakeSession();                   // the module as Core runs it (ModuleRun)
        String key = org.lumen.aipq.BlackFrame.OPTION;
        String at = m + ", full frame to black module: ";
        FeatureId row = FeatureId.PICTURE_BLACK_FRAME;
        // an app start with the user's ON stored and no module (Core's first answer: none): nothing starts
        store.put(key, 1);
        X50BlackFrame.served(false);
        X50BlackFrame.install(ps, run, Runnable::run, false);
        ok(at + "app start without the module: the stored ON does not run", !run.running() && !X50BlackFrame.runs());
        X50BlackFrame.served(true);
        ok(at + "the module reported: the stored ON runs", run.running() && X50BlackFrame.runs());
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m);
        MenuState withModule = r.read();
        java.util.Set<FeatureId> shownWith = shown(r.f);
        ok(at + "installed: the row shows and reads the stored on", r.f.available(row) && "on".equals(withModule.get(row)));
        ok(at + "installed: off is stored, the session ends", r.set(row, "off").kind == ResultKind.DONE
                && Integer.valueOf(0).equals(store.get(key)) && !run.running());
        ok(at + "installed: on is stored, the session runs", r.set(row, "on").kind == ResultKind.DONE
                && Integer.valueOf(1).equals(store.get(key)) && run.running());
        int before = run.relit;
        run.owed = true;                                    // the module holds the light off right now
        X50BlackFrame.served(false);
        ok(at + "removed: the session ends", !run.running() && !X50BlackFrame.runs());
        ok(at + "removed: the light it held off comes back at once", run.relit == before + 1 && !run.owed);
        ok(at + "removed: no row in the menu", !r.f.available(row));
        MenuState withoutModule = r.read();
        ok(at + "removed: the row reads nothing", withoutModule.get(row) == null);
        // line by line: the module changes exactly one row of the menu and of the read, nothing else moves
        java.util.Set<FeatureId> shownWithout = shown(r.f);
        java.util.Set<FeatureId> lost = new java.util.TreeSet<>(shownWith);
        lost.removeAll(shownWithout);
        ok(at + "removed: the rows shown lose exactly this row", lost.equals(java.util.Collections.singleton(row))
                && shownWith.containsAll(shownWithout));
        java.util.Set<String> unread = new java.util.TreeSet<>(withModule.asMap().keySet());
        unread.removeAll(withoutModule.asMap().keySet());
        ok(at + "removed: the read loses exactly this row", unread.equals(java.util.Collections.singleton(row.id))
                && withModule.asMap().keySet().containsAll(withoutModule.asMap().keySet()));
        ok(at + "removed: a write is refused, the stored ON stays", r.set(row, "off").kind == ResultKind.REFUSED
                && Integer.valueOf(1).equals(store.get(key)) && !run.running());
        ok(at + "removed: other rows stay available", r.f.available(FeatureId.PICTURE_DYNAMIC_LIGHT));
        X50BlackFrame.onScreenOff();
        X50BlackFrame.onScreenOn();
        ok(at + "removed: a wake does not start it", !run.running());
        ok(at + "removed: ON from any other path is kept but does not start it", X50BlackFrame.option(true)
                && !run.running());
        X50BlackFrame.served(false);
        ok(at + "removed twice: still nothing runs", !run.running());
        X50BlackFrame.served(true);
        ok(at + "back: the user's ON is there and runs again", r.f.available(row) && "on".equals(r.read().get(row))
                && run.running());
        X50BlackFrame.served(true);
        ok(at + "back twice: one session", run.running());
        r.set(row, "off");
        ok(at + "back, set off: nothing runs", !run.running() && !X50BlackFrame.runs());
        X50BlackFrame.served(false);
        X50BlackFrame.served(true);
        ok(at + "back with OFF stored: nothing starts", !run.running());
        // a new install: nothing stored reads off with the module, and nothing runs
        store.clear();
        X50BlackFrame.use(ps);
        ok(at + "nothing stored: off, nothing runs", "off".equals(r.read().get(row)) && !X50BlackFrame.runs());
        run.stop(true);
        X50BlackFrame.use(null);
    }

    /** The rows of this adapter the menu shows now: implemented and available. */
    static java.util.Set<FeatureId> shown(org.lumen.menu.ProjectorFeatures f) {
        java.util.Set<FeatureId> s = new java.util.TreeSet<>();
        for (FeatureId id : f.implemented()) if (f.available(id)) s.add(id);
        return s;
    }

    static void rbeOff3dNoPicture(String m) throws Exception {
        java.util.Map<String, Integer> store = keepStore();
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m, null, new ProPictureTest.FakePro());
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

    /** The option row needs the 3D row and the motion row of the model (X50Features.withFrameOff3d). */
    static void frameRowNeeds3d() {
        java.util.Set<FeatureId> rows = new java.util.LinkedHashSet<>(X50Features.featuresOf("G0111"));
        ok("G0111: the option row with the 3D and motion rows", X50Features.withFrameOff3d(rows, "G0111")
                .contains(FeatureId.PICTURE_NATIVE_FPS_OFF_3D));
        for (FeatureId gone : new FeatureId[]{FeatureId.PICTURE_3D, FeatureId.PICTURE_MEMC}) {
            java.util.Set<FeatureId> less = new java.util.LinkedHashSet<>(rows);
            less.remove(FeatureId.PICTURE_NATIVE_FPS_OFF_3D);
            less.remove(gone);
            ok("G0111 without " + gone + ": no option row", !X50Features.withFrameOff3d(less, "G0111")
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
     * On v1.2.99 (no such key; stock PictureViewModel postArrowAbout, ~/lumen-build-tmp/of1299-1203/STOCK.md P3): the
     * mutex (Ultra 120 Hz, 3D) first, then 160(0, 1), then DisplayManager 49 setOutputTiming(6); the row is the original
     * frame whatever the timing step answers, a refused one shows the stock toast (getImaxType 0: the IMAX note, else the
     * video note), the other levels send no timing (stock gives none back), and the option rows are there too.
     */
    static void titanOriginalFrame(String m) throws Exception {
        FeatureId row = FeatureId.PICTURE_NATIVE_FPS_OFF_3D, memc = FeatureId.PICTURE_MEMC;
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m, pic, new ProPictureTest.FakePro(), null, "v1.3.38");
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
        r = new X50FeaturesTest.Rig(m, pic, new ProPictureTest.FakePro(), null, "v1.2.99");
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
        X50FeaturesTest.realCinema = false;                                 // a v1.3.38 unit whose file cannot be read
        pic = new Rs30RowsTest.FakePicture();
        r = new X50FeaturesTest.Rig(m, pic, new ProPictureTest.FakePro(), null, "v1.3.38");
        X50FeaturesTest.realCinema = null;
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
            X50FeaturesTest.realCinema = feature;
            Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
            X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m, pic, new ProPictureTest.FakePro(), null, "");
            X50FeaturesTest.realCinema = null;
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
    static void openMode(X50FeaturesTest.Rig r) {
        for (int id : r.hal.menu.pictureModes()) {
            if (id != PictureSettingsRule.MODE_AI && id != PictureSettingsRule.MODE_PERFORMANCE) { r.hal.picMode = id; break; }
        }
    }

    /** {@link #frameOff3d(String)} on the stock firmware {@code firmware} ("" unknown). */
    static void frameOff3d(String m, String firmware) throws Exception {
        java.util.Map<String, Integer> store = keepStore();
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m, pic, pro, null, firmware);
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
        X50FeaturesTest.Set3d hdr = r.set3d("sbs");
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
        X50FeaturesTest.Set3d stuck = r.set3d("sbs");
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

        GameKeys(X50FeaturesTest.Rig r, Rs30RowsTest.FakePicture pic) {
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
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig(m, pic, pro, null, firmware);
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
     * Allow picture mode in game mode next to it (core GamePicture, X50GamePicture): a pick in game mode turns the
     * settings that add frames of delay off, but the original frame the option keeps is no motion compensation and stays.
     */
    static void frameGameLatency() throws Exception {
        java.util.Map<String, Integer> store = keepStore();
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        X50FeaturesTest.Rig r = new X50FeaturesTest.Rig("G0111", pic, pro, null, "");
        X50FeaturesTest.PicStore picks = new X50FeaturesTest.PicStore();
        org.lumen.projector.game.GamePicture.install(picks);
        org.lumen.menu.GamePictureOption.install(() -> true);
        try {
            org.lumen.aipq.GameOriginalFrame e = PictureHolds.frameGame();
            r.hdmi.source = 2;
            pro.hdrType = 0;
            r.hal.picMode = 9;
            pic.fd = 1;
            r.hdmi.prop = new int[]{1, 0, r.hdmi.option};
            r.set(FeatureId.GAME_NATIVE_FPS, "on");
            Set<FeatureId> impl = r.f.implemented();
            X50GameFrame.look(r.hdmi, pro, pic, impl);                       // the user's original frame noted
            r.hdmi.prop = new int[]{0, 0, r.hdmi.option};                    // game mode on, the user's mode picked
            r.hal.picMode = 4;
            pic.log.clear();
            Result x = r.set(FeatureId.PICTURE_MODE, "sport");
            ok("picture mode in game mode with the original frame kept: the pick sent", x.kind == ResultKind.DONE);
            ok("  the original frame stays (no 160(0, 0))", pic.fd == 1 && !has(pic.log, "toggleFDBoost(0,0)"));
            ok("  nothing held for it", picks.get(org.lumen.projector.game.GamePicture.heldKey(9, 0, "memc"))
                    == org.lumen.projector.game.GamePicture.NONE && e.keeps(org.lumen.aipq.GameOriginalFrame.where(2, 0)));
            pic.fd = 0;
            pic.memc = 2;                                                    // a motion level in the picked mode
            r.hal.picMode = 4;
            pic.log.clear();
            r.set(FeatureId.PICTURE_MODE, "sport");
            ok("  a motion level still goes off", pic.memc == 0 && has(pic.log, "setMemcLevel(0,0)"));
            r.set(FeatureId.GAME_NATIVE_FPS, "off");
            pic.fd = 1;
            r.hal.picMode = 4;
            pic.log.clear();
            r.set(FeatureId.PICTURE_MODE, "sport");
            ok("option off: the original frame goes off like any motion level", pic.fd == 0 && has(pic.log, "toggleFDBoost(0,0)"));
        } finally {
            org.lumen.menu.GamePictureOption.install(null);
            org.lumen.projector.game.GamePicture.install(null);
            PictureHolds.use(null);
        }
    }

    /**
     * Where the option row stands (X50Features.withFrameGame): only with the game mode row and the motion row next to the
     * original frame of the model; and on a unit whose motion client is missing the row refuses the option and stores
     * nothing (X50HdmiRows: its write needs the motion row's calls).
     */
    static void frameGameRows() throws Exception {
        Set<FeatureId> both = java.util.EnumSet.of(FeatureId.GAME_MODE, FeatureId.PICTURE_MEMC);
        ok("original frame in game mode: the row with game mode and the motion row",
                X50Features.withFrameGame(both, "G0111").contains(FeatureId.GAME_NATIVE_FPS));
        ok("original frame in game mode: no game mode row, no option",
                !X50Features.withFrameGame(java.util.EnumSet.of(FeatureId.PICTURE_MEMC), "G0111").contains(FeatureId.GAME_NATIVE_FPS));
        ok("original frame in game mode: no motion row, no option",
                !X50Features.withFrameGame(java.util.EnumSet.of(FeatureId.GAME_MODE), "G0111").contains(FeatureId.GAME_NATIVE_FPS));
        ok("original frame in game mode: no original frame in the model's motion row, no option",
                !X50Features.withFrameGame(both, "G0170").contains(FeatureId.GAME_NATIVE_FPS));
        java.util.Map<String, Integer> store = keepStore();
        try {
            X50FeaturesTest.Rig r = new X50FeaturesTest.Rig("G0111", null, new ProPictureTest.FakePro(), null, "");
            ok("original frame in game mode, no motion client: the row is the model's",
                    r.f.implemented().contains(FeatureId.GAME_NATIVE_FPS));
            ok("original frame in game mode, no motion client: the option refused, nothing stored, nothing read",
                    r.set(FeatureId.GAME_NATIVE_FPS, "on").kind != ResultKind.DONE && !PictureHolds.frameGame().on()
                    && store.isEmpty() && r.read().get(FeatureId.GAME_NATIVE_FPS) == null);
        } finally {
            PictureHolds.use(null);
        }
    }

    static X50FeaturesTest.Rig rig(String model, Rs30RowsTest.FakePicture pic, ProPictureTest.FakePro pro) {
        return new X50FeaturesTest.Rig(model, pic, pro);
    }

    static boolean has(List<String> log, String s) {
        for (String l : log) if (l.contains(s)) return true;
        return false;
    }

    static void antiRbe(String m) {
        Rs30RowsTest.FakePicture pic = new Rs30RowsTest.FakePicture();
        ProPictureTest.FakePro pro = new ProPictureTest.FakePro();
        X50FeaturesTest.Rig r = rig(m, pic, pro);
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
        X50FeaturesTest.Rig r = rig(m, pic, pro);
        FeatureId f = FeatureId.PICTURE_ANTI_RBE_MODE;
        boolean titan = m.startsWith("H006");
        ok(m + ": the rainbow reduction mode row " + (titan ? "is" : "is not") + " the model's", r.f.implemented().contains(f) == titan
                && X50Features.featuresOf(m).contains(f) == titan);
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
                && X50Features.featuresOf(m, "v1.3.38").contains(f) && X50Features.featuresOf(m, "").contains(f));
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
        X50FeaturesTest.Rig r = rig(m, pic, pro);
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
        X50FeaturesTest.Rig r = rig(m, pic, pro);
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
    static void gamePick(String m, X50FeaturesTest.Rig r, ProPictureTest.FakePro pro) {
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
        X50FeaturesTest.Rig r = rig("H0062", pic, pro);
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
