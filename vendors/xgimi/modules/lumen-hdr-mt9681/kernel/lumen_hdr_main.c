// SPDX-License-Identifier: GPL-2.0
/*
 * Lumen HDR: scene-adaptive HDR10 tone curve for the MediaTek MI display stack (XGIMI X50 family).
 *
 * Every tick the worker reads the hardware luma histogram of the main video window through the
 * mik.ko MI_DISP API, follows the scene peak (open BT.2390 method, see lumen_hdr_curve.c) and
 * writes a 256-point TMO LUT through MI_DISP_SetAttr. With meta_mode the stream's static HDR
 * metadata (MaxCLL, else the mastering display peak, GetAttr 0x306) caps that peak, and a failed
 * histogram read counts as no data (the curve falls back to the metadata, never to the ceiling).
 * It only writes while the main window
 * reports the configured HDR10 type and the module is enabled. The stock PQ takes that LUT only
 * with the TMO IP in customer mode, so the module turns that mode on right before its first
 * write (lumen_hdr_pq.c, memory only) and puts the saved stock state back on disable, on any
 * other signal, when the video window goes away, before suspend and on unload.
 *
 * Control: /sys/module/lumen_hdr/parameters/{enable,mode,strength,target_dnits,...},
 * status: /sys/kernel/lumen_hdr/{stats,pq}, custom LUT: /sys/kernel/lumen_hdr/custom_lut.
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/kthread.h>
#include <linux/freezer.h>
#include <linux/mutex.h>
#include <linux/slab.h>
#include <linux/kobject.h>
#include <linux/sysfs.h>
#include <linux/suspend.h>
#include <linux/jiffies.h>
#include <linux/string.h>
#include <linux/build_bug.h>
#include "lumen_hdr_curve.h"
#include "lumen_hdr_pq.h"

/* ---- mik.ko MI_DISP interface (prototypes and layouts from the stock mik.ko) ---- */
typedef u32 mi_handle_t;
struct mi_disp_query { const char *name; };

extern int MI_DISP_GetHandle(struct mi_disp_query *q, mi_handle_t *h);
extern int MI_DISP_GetAttr(mi_handle_t h, u32 type, void *in, void *out);
extern int MI_DISP_SetAttr(mi_handle_t h, u32 type, void *in);
extern int MI_DISP_GetPictureParam(mi_handle_t h, u32 type, void *in, void *out);

#define MI_ATTR_HDR_TYPE	0x303	/* GetAttr: u32 HDR type of the window (CFD control 0xa) */
#define MI_ATTR_HDR_META	0x306	/* GetAttr: static HDR metadata of the window (CFD status), struct mi_hdr_meta */
#define MI_ATTR_TMO_1DLUT	0x307	/* SetAttr: TMO 1D LUT, see struct mi_tmo_lut */
#define MI_PP_HIST_INFO		0x201	/* GetPictureParam: histogram bin counts */
#define MI_PP_HIST_DATA		0x202	/* GetPictureParam: histogram bins */
#define MI_PP_LUMA_STATS	0x203	/* GetPictureParam: ACE luma min/max/average (MApi_XC_ACE_GetLumaInfo) */
#define MI_TMO_256P		0x200	/* points field: 256-point LUT path */
#define MI_TMO_DEFAULT		0x0000	/* any value other than 0x100/0x200: back to the PQ default */

struct mi_tmo_lut {
	u16 points;
	u16 in[256];
	u16 pad0;
	u32 out[256];
	u32 flag0;
	u8 flag1, pad1[3];
	u32 flag2;
	u8 flag3, pad2[3];
};
static_assert(offsetof(struct mi_tmo_lut, in) == 0x2);
static_assert(offsetof(struct mi_tmo_lut, out) == 0x204);
static_assert(offsetof(struct mi_tmo_lut, flag0) == 0x604);
static_assert(offsetof(struct mi_tmo_lut, flag1) == 0x608);
static_assert(offsetof(struct mi_tmo_lut, flag2) == 0x60c);
static_assert(offsetof(struct mi_tmo_lut, flag3) == 0x610);

struct mi_hist_in { u32 type; u16 bins; u16 pad; };
struct mi_hist_out { u16 bins; u16 pad[3]; u32 *data; };
struct mi_hist_info { u16 luma_bins, hue_bins, sat_bins, sbh_windows, sbh_bins, sbh_slices; };
struct mi_luma_stats { u32 bits, min, max; s32 avg; };
static_assert(offsetof(struct mi_hist_out, data) == 8);

/*
 * GetAttr 0x306 (mik MI_DISP_GetAttr -> xcker MI_DISP_IMPL_XC_Get_CFD_Control(0xf) -> kdrv_xc CFD
 * status, the same code on the X50 1.3.38 and Z9X 6.15.58 drivers): SMPTE ST 2086 mastering display
 * and CTA-861.3 content light level of the stream in the window, for file/stream sources (decoder SEI)
 * and HDMI (DRM infoframe). The driver writes 0x38 bytes. max_lum: 0.0001 nit units from the decoder,
 * 1 nit units from HDMI.
 */
struct mi_hdr_meta {
	u8 master_flag, pad0[3];
	u32 primaries[8];
	u32 max_lum, min_lum;
	u8 cll_flag, pad1[3];
	u32 max_cll, max_fall;
	u32 slack[2];
};
static_assert(offsetof(struct mi_hdr_meta, max_lum) == 0x24);
static_assert(offsetof(struct mi_hdr_meta, cll_flag) == 0x2c);
static_assert(offsetof(struct mi_hdr_meta, max_cll) == 0x30);
static_assert(offsetof(struct mi_hdr_meta, max_fall) == 0x34);

/* ---- parameters (all live, read each tick) ---- */
static int enable;		/* 0: touch nothing */
static int mode = 1;		/* 1 observe, 2 write custom_lut, 3 scene adaptive */
static int strength = 100;
static int target_dnits = 3405;
static int panel_dnits = 3405;
static int static_nits = 1000;
static int interval_ms = 40;
static int min_write_ms = 80;
static int min_delta = 2;	/* rewrite when a curve code moves by at least this much */
static int hdr10_type = -1;	/* value GetAttr(HDR type) reports for HDR10; -1 = never write */
static int hist_type;		/* MI histogram type, 0 = luma */
static int budget_ppm = 100;
static int rise_ms = 350;
static int fall_ms = 2500;
static int cut_permille = 600;
/*
 * Bytes 4..7 of the 256-point block: input transfer, input fraction bits, output transfer, output
 * fraction bits (kdrv_alg MDrv_CFD_TransferCodeToNits: 0 raw, 1 gamma 2.2, 2 PQ). The curve is PQ code
 * in, gamma 2.2 code out: 0x00010002. Measured live: 0 (raw) reads PQ codes as linear light, too dark.
 */
static uint lut_flags = 0x00010002;
static char *window = "MI_DISP_HD0";
static int verbose;
static int cust_mode = 1;	/* 1: TMO customer mode while writing (lumen_hdr_pq.c), 0: never touch it */
/*
 * Highlights (lumen_hdr_curve.h). The defaults are the original engine; the Z9X kit loads
 * meta_mode=1 knee_pct=200 knee_min_pct=25 end_slope_pct=85: the stream's MaxCLL / mastering peak
 * caps the scene peak, the roll-off starts lower and keeps a slope up to the source peak.
 */
static int meta_mode;
static int knee_pct = 150;
static int knee_min_pct;
static int end_slope_pct;
static int hist_stale_ms = 1000;
static int meta_ms = 500;	/* metadata re-read period while HDR10 plays */

module_param(enable, int, 0644);
module_param(mode, int, 0644);
module_param(strength, int, 0644);
module_param(target_dnits, int, 0644);
module_param(panel_dnits, int, 0644);
module_param(static_nits, int, 0644);
module_param(interval_ms, int, 0644);
module_param(min_write_ms, int, 0644);
module_param(min_delta, int, 0644);
module_param(hdr10_type, int, 0644);
module_param(hist_type, int, 0644);
module_param(budget_ppm, int, 0644);
module_param(rise_ms, int, 0644);
module_param(fall_ms, int, 0644);
module_param(cut_permille, int, 0644);
module_param(lut_flags, uint, 0644);
module_param(window, charp, 0444);
module_param(verbose, int, 0644);
module_param(cust_mode, int, 0644);
module_param(meta_mode, int, 0644);
module_param(knee_pct, int, 0644);
module_param(knee_min_pct, int, 0644);
module_param(end_slope_pct, int, 0644);
module_param(hist_stale_ms, int, 0644);
module_param(meta_ms, int, 0644);

/* ---- state ---- */
static DEFINE_MUTEX(lh_lock);
static struct task_struct *lh_task;
static struct kobject *lh_kobj;
static struct mi_tmo_lut *lh_lut;
static u32 lh_hist[LH_MAX_BINS];
static u32 lh_cur[LH_POINTS], lh_next[LH_POINTS];
static u16 lh_in[LH_POINTS];
static u32 lh_custom[LH_POINTS];
static int lh_custom_valid, lh_custom_gen, lh_custom_written = -1;
static struct lh_state lh_st;
static struct lh_cfg lh_c;
static mi_handle_t lh_h;
static int lh_have_h, lh_dirty, lh_paused;
static struct mi_hist_info lh_info;
static u32 lh_hdr_type = 0xffffffff;
static struct mi_luma_stats lh_luma;
static unsigned long lh_last_write, lh_last_tick, lh_last_handle_try;
static u32 n_ticks, n_hist_ok, n_hist_err, n_writes, n_write_err, n_restores, n_restore_err, n_handle_err;
static int last_err;
static int lh_errs_in_row;
static int lh_write_fails;
static int lh_last_mode = -1;	/* consecutive refused writes; at 5 the module stops writing (PQ refuses the TMO IP) */
static struct mi_hdr_meta lh_meta;
static unsigned long lh_last_meta;
static int lh_meta_fresh;	/* 0: read the metadata on the next HDR10 tick */
static u32 lh_meta_nits_now, n_meta_ok, n_meta_err, lh_src_nq;

static void lh_fill_cfg(void)
{
	lh_c.panel_dnits = clamp(panel_dnits, 500, 40000);
	lh_c.target_dnits = clamp(target_dnits, 500, 40000);
	lh_c.static_nits = clamp(static_nits, 100, 10000);
	lh_c.strength = clamp(strength, 0, 100);
	lh_c.budget_ppm = clamp(budget_ppm, 0, 100000);
	lh_c.min_peak_nits = 400;
	lh_c.max_peak_nits = 4000;
	lh_c.rise_ms = clamp(rise_ms, 0, 60000);
	lh_c.fall_ms = clamp(fall_ms, 0, 60000);
	lh_c.cut_permille = clamp(cut_permille, 0, 2001);
	lh_c.meta_mode = meta_mode ? 1 : 0;
	lh_c.knee_pct = clamp(knee_pct, 150, 400);
	lh_c.knee_min_pct = clamp(knee_min_pct, 0, 100);
	lh_c.end_slope_pct = clamp(end_slope_pct, 0, 100);
	lh_c.hist_stale_ms = clamp(hist_stale_ms, 100, 60000);
}

/*
 * Peak the stream declares: MaxCLL when it is a plausible value, else the mastering display peak
 * (0.0001 nit units from the decoder, 1 nit units from HDMI). 0 = nothing usable.
 */
static u32 lh_meta_peak_nits(const struct mi_hdr_meta *m)
{
	if (m->max_cll >= 100 && m->max_cll <= 10000)
		return m->max_cll;
	if (m->max_lum >= 1000000 && m->max_lum <= 100000000)
		return m->max_lum / 10000;
	if (m->max_lum >= 100 && m->max_lum <= 10000)
		return m->max_lum;
	return 0;
}

static void lh_read_meta(void)
{
	u32 in_buf[4] = { 0 };
	int r;

	lh_last_meta = jiffies;
	lh_meta_fresh = 1;
	memset(&lh_meta, 0, sizeof(lh_meta));
	r = MI_DISP_GetAttr(lh_h, MI_ATTR_HDR_META, in_buf, &lh_meta);
	if (r) {
		n_meta_err++;
		memset(&lh_meta, 0, sizeof(lh_meta));
	} else {
		n_meta_ok++;
	}
	lh_meta_nits_now = lh_meta_peak_nits(&lh_meta);
	lh_st.meta_pq = lh_meta_nits_now ? lh_nq_to_pq(lh_meta_nits_now * LH_NQ) : 0;
}

static int lh_get_handle(void)
{
	struct mi_disp_query q = { .name = window };
	int r;

	if (lh_have_h)
		return 0;
	if (time_before(jiffies, lh_last_handle_try + HZ))
		return -EAGAIN;
	lh_last_handle_try = jiffies;
	r = MI_DISP_GetHandle(&q, &lh_h);
	if (r) {
		n_handle_err++;
		last_err = r;
		return -ENODEV;
	}
	lh_have_h = 1;
	memset(&lh_info, 0, sizeof(lh_info));
	MI_DISP_GetPictureParam(lh_h, MI_PP_HIST_INFO, NULL, &lh_info);
	pr_info("lumen_hdr: window %s handle 0x%x, histogram bins luma %u hue %u sat %u\n",
		window, lh_h, lh_info.luma_bins, lh_info.hue_bins, lh_info.sat_bins);
	return 0;
}

static int lh_write_lut(const u32 *out)
{
	int r, i;

	if (cust_mode && !lh_pq_active()) {
		r = lh_pq_enter();
		if (r) {
			n_write_err++;
			last_err = r;
			lh_write_fails = 5;	/* no usable customer block: stop until mode or enable changes */
			return r;
		}
	}
	memset(lh_lut, 0, sizeof(*lh_lut));
	lh_lut->points = MI_TMO_256P;
	for (i = 0; i < LH_POINTS; i++) {
		lh_lut->in[i] = lh_in[i];
		lh_lut->out[i] = min_t(u32, out[i], 1023);
	}
	lh_lut->flag0 = lut_flags & 0xff;
	lh_lut->flag1 = (lut_flags >> 8) & 0xff;
	lh_lut->flag2 = (lut_flags >> 16) & 0xff;
	lh_lut->flag3 = (lut_flags >> 24) & 0xff;
	r = MI_DISP_SetAttr(lh_h, MI_ATTR_TMO_1DLUT, lh_lut);
	if (r) {
		n_write_err++;
		last_err = r;
		if (++lh_write_fails == 5) {
			pr_warn("lumen_hdr: TMO LUT refused (%d) 5 times, not writing until mode or enable changes\n", r);
			lh_pq_leave();
		}
		return r;
	}
	lh_write_fails = 0;
	n_writes++;
	lh_dirty = 1;
	lh_last_write = jiffies;
	memcpy(lh_cur, out, sizeof(lh_cur));
	return 0;
}

static void lh_forget_curve(void)
{
	lh_dirty = 0;
	lh_custom_written = -1;
	memset(lh_cur, 0, sizeof(lh_cur));
	lh_state_reset(&lh_st);
	lh_meta_fresh = 0;
}

/*
 * Hand the TMO back to stock: with customer mode on, the saved stock block, CFD type and mode bit
 * (lumen_hdr_pq.c); otherwise the vendor default write (mik _MI_DISP_SetHdrTmo1DLutByDefault).
 */
static void lh_restore(const char *why)
{
	int r;

	if (lh_pq_active()) {
		r = lh_pq_leave();
		if (r) {
			n_restore_err++;
			last_err = r;
		} else {
			n_restores++;
		}
		lh_forget_curve();
		pr_info("lumen_hdr: stock TMO state back (%s): %d\n", why, r);
		return;
	}
	if (!lh_dirty)
		return;
	if (lh_get_handle()) {
		lh_have_h = 0;
		lh_last_handle_try = 0;
		if (lh_get_handle()) {
			n_restore_err++;
			pr_warn("lumen_hdr: restore (%s) without a display handle\n", why);
			return;
		}
	}
	memset(lh_lut, 0, sizeof(*lh_lut));
	lh_lut->points = MI_TMO_DEFAULT;
	r = MI_DISP_SetAttr(lh_h, MI_ATTR_TMO_1DLUT, lh_lut);
	if (r) {
		n_restore_err++;
		last_err = r;
		pr_warn("lumen_hdr: restore (%s) failed %d\n", why, r);
		if (!n_writes)
			lh_dirty = 0;	/* nothing of ours ever landed: no retry loop */
		return;
	}
	n_restores++;
	lh_forget_curve();
	pr_info("lumen_hdr: vendor TMO restored (%s)\n", why);
}

static int lh_read_hist(void)
{
	struct mi_hist_in hin = { .type = hist_type };
	struct mi_hist_out hout = { .data = lh_hist };
	int bins = lh_info.luma_bins;
	int r;

	if (bins <= 0 || bins > LH_MAX_BINS)
		bins = 32;
	hin.bins = bins;
	memset(lh_hist, 0, sizeof(lh_hist));
	r = MI_DISP_GetPictureParam(lh_h, MI_PP_HIST_DATA, &hin, &hout);
	if (r || hout.bins != bins) {
		n_hist_err++;
		last_err = r ? r : -EIO;
		return -EIO;
	}
	n_hist_ok++;
	return bins;
}

static void lh_tick(void)
{
	u32 dt, src;
	u32 in_buf[4] = { 0 }, type = 0xffffffff;
	int bins, cut, is_hdr10, r;

	mutex_lock(&lh_lock);
	n_ticks++;
	dt = jiffies_to_msecs(jiffies - lh_last_tick);
	lh_last_tick = jiffies;
	if (!enable || mode <= 0 || lh_paused) {
		lh_restore("disabled");
		lh_write_fails = 0;
		goto out;
	}
	if (mode != lh_last_mode) {
		lh_last_mode = mode;
		lh_write_fails = 0;
	}
	if (lh_get_handle()) {
		if (lh_pq_active())
			lh_restore("no video window");
		goto out;	/* otherwise keep lh_dirty, restore once a window is back */
	}
	r = MI_DISP_GetAttr(lh_h, MI_ATTR_HDR_TYPE, in_buf, &type);
	if (r) {
		last_err = r;
		lh_have_h = 0;
		if (++lh_errs_in_row > 50) {
			pr_warn("lumen_hdr: display API keeps failing (%d), disabling\n", r);
			enable = 0;
		}
		goto out;
	}
	lh_errs_in_row = 0;
	if (type != lh_hdr_type)
		pr_info("lumen_hdr: hdr type %u -> %u\n", lh_hdr_type, type);
	lh_hdr_type = type;
	is_hdr10 = hdr10_type >= 0 && type == (u32)hdr10_type;

	if (!is_hdr10) {
		lh_meta_fresh = 0;
		lh_restore("not HDR10");
		goto out;
	}
	/*
	 * Histogram and luma statistics only while HDR10 plays: with no video signal (Home, menus) every
	 * histogram read fails and the vendor driver logs four lines per failed read, ~100 lines/s at the
	 * 40 ms tick. The HDR10 path makes the same calls in the same order as before.
	 */
	bins = lh_read_hist();
	if (MI_DISP_GetPictureParam(lh_h, MI_PP_LUMA_STATS, NULL, &lh_luma))
		memset(&lh_luma, 0, sizeof(lh_luma));
	lh_fill_cfg();
	if (!lh_c.meta_mode) {
		lh_st.meta_pq = 0;
		lh_meta_fresh = 0;
	} else if (!lh_meta_fresh || time_after_eq(jiffies, lh_last_meta + msecs_to_jiffies(clamp(meta_ms, 40, 10000)))) {
		lh_read_meta();
	}
	if (bins > 0) {
		cut = lh_observe(&lh_st, &lh_c, lh_hist, bins, dt ? dt : 1);
		if (cut && verbose)
			pr_info("lumen_hdr: scene cut, peak %u nits\n", lh_pq_to_nq(lh_st.pq_raw) / LH_NQ);
	} else {
		cut = 0;
		lh_hist_missed(&lh_st, dt ? dt : 1);	/* no data: ages the scene peak, never reads as a peak */
	}
	if (mode != 2 && mode != 3) {
		lh_restore("observe only");
		goto out;
	}
	if (lh_write_fails >= 5)
		goto out;
	if (lh_pq_keep()) {
		lh_dirty = 0;		/* the PQ dropped bit or descriptor (table reload): write the curve again */
		lh_custom_written = -1;
	}
	if (mode == 2) {
		if (lh_custom_valid && lh_custom_written != lh_custom_gen && !lh_write_lut(lh_custom))
			lh_custom_written = lh_custom_gen;
		goto out;
	}
	if (mode != 3)
		goto out;
	if (bins <= 0 && !lh_c.meta_mode)
		goto out;	/* original engine: no histogram, no new curve */
	src = lh_source_pq(&lh_st, &lh_c);
	lh_src_nq = lh_pq_to_nq(src);
	lh_build_curve(src, &lh_c, lh_in, lh_next);
	if (!lh_dirty || cut ||
	    (lh_curve_diff(lh_next, lh_cur) >= (u32)max(min_delta, 1) &&
	     time_after_eq(jiffies, lh_last_write + msecs_to_jiffies(min_write_ms)))) {
		if (!lh_write_lut(lh_next))
			lh_st.pq_used = src;
	}
out:
	mutex_unlock(&lh_lock);
}

static int lh_thread(void *arg)
{
	set_freezable();
	while (!kthread_should_stop()) {
		lh_tick();
		schedule_timeout_interruptible(msecs_to_jiffies(clamp(interval_ms, 10, 1000)));
		try_to_freeze();
	}
	return 0;
}

static int lh_pm(struct notifier_block *nb, unsigned long ev, void *unused)
{
	mutex_lock(&lh_lock);
	if (ev == PM_SUSPEND_PREPARE || ev == PM_HIBERNATION_PREPARE) {
		lh_paused = 1;
		lh_restore("suspend");
		lh_have_h = 0;
	} else if (ev == PM_POST_SUSPEND || ev == PM_POST_HIBERNATION) {
		lh_paused = 0;
		lh_last_handle_try = 0;
	}
	mutex_unlock(&lh_lock);
	return NOTIFY_OK;
}

static struct notifier_block lh_pm_nb = { .notifier_call = lh_pm };

/* ---- sysfs: /sys/kernel/lumen_hdr ---- */
static ssize_t stats_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	int n = 0, i, bins;

	mutex_lock(&lh_lock);
	bins = lh_info.luma_bins > 0 && lh_info.luma_bins <= LH_MAX_BINS ? lh_info.luma_bins : 32;
	n += sysfs_emit_at(buf, n, "enable %d mode %d handle %s0x%x hdr_type %d hdr10_type %d dirty %d paused %d\n",
			   enable, mode, lh_have_h ? "" : "none:", lh_h, (int)lh_hdr_type, hdr10_type, lh_dirty, lh_paused);
	n += sysfs_emit_at(buf, n, "ticks %u hist_ok %u hist_err %u writes %u write_err %u restores %u restore_err %u handle_err %u last_err %d refused %d\n",
			   n_ticks, n_hist_ok, n_hist_err, n_writes, n_write_err, n_restores, n_restore_err, n_handle_err, last_err,
			   lh_write_fails >= 5);
	n += sysfs_emit_at(buf, n, "peak_raw_nits %u peak_smooth_nits %u peak_used_nits %u apl_nits %u cuts %u frames %u l1 %u\n",
			   lh_pq_to_nq(lh_st.pq_raw) / LH_NQ, lh_pq_to_nq(lh_st.pq_smooth) / LH_NQ,
			   lh_pq_to_nq(lh_st.pq_used) / LH_NQ, lh_pq_to_nq(lh_st.apl_pq) / LH_NQ,
			   lh_st.cuts, lh_st.frames, lh_st.last_l1);
	n += sysfs_emit_at(buf, n, "luma bits %u min %u max %u avg %d cust_mode %d pq_active %d\n", lh_luma.bits, lh_luma.min,
			   lh_luma.max, lh_luma.avg, cust_mode, lh_pq_active());
	n += sysfs_emit_at(buf, n, "hist");
	for (i = 0; i < bins; i++)
		n += sysfs_emit_at(buf, n, " %u", lh_hist[i]);
	n += sysfs_emit_at(buf, n, "\ncurve");
	for (i = 0; i < LH_POINTS; i += 16)
		n += sysfs_emit_at(buf, n, " %u", lh_cur[i]);
	n += sysfs_emit_at(buf, n, " %u\n", lh_cur[LH_POINTS - 1]);
	{
		u32 sp = lh_nq_to_pq(lh_src_nq);
		s64 ks = sp ? lh_knee_q16(sp, &lh_c) : 0;

		n += sysfs_emit_at(buf, n, "meta mode %d nits %u max_cll %u max_lum %u flags %u %u reads %u err %u hist_age_ms %u src_nits %u knee_nits %u knee_pct %u knee_min %u end_slope %u\n",
				   meta_mode, lh_meta_nits_now, lh_meta.max_cll, lh_meta.max_lum, (u32)lh_meta.master_flag,
				   (u32)lh_meta.cll_flag, n_meta_ok, n_meta_err, lh_st.hist_age_ms, lh_src_nq / LH_NQ,
				   lh_pq_to_nq((u32)((ks * sp) >> 16)) / LH_NQ, lh_c.knee_pct, lh_c.knee_min_pct,
				   lh_c.end_slope_pct);
	}
	mutex_unlock(&lh_lock);
	return n;
}

static ssize_t custom_lut_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	int n = 0, i;

	mutex_lock(&lh_lock);
	n += sysfs_emit_at(buf, n, "valid %d gen %d\n", lh_custom_valid, lh_custom_gen);
	for (i = 0; i < LH_POINTS; i++)
		n += sysfs_emit_at(buf, n, "%u%c", lh_custom[i], (i % 16 == 15) ? '\n' : ' ');
	mutex_unlock(&lh_lock);
	return n;
}

/* 256 output codes (0..1023, monotonic), separated by spaces, commas or newlines */
static ssize_t custom_lut_store(struct kobject *k, struct kobj_attribute *a, const char *buf, size_t len)
{
	u32 v[LH_POINTS];
	const char *p = buf, *end = buf + len;
	int i = 0;

	while (p < end && i < LH_POINTS) {
		u32 x = 0;
		int digits = 0;

		while (p < end && (*p < '0' || *p > '9'))
			p++;
		while (p < end && *p >= '0' && *p <= '9') {
			x = x * 10 + (*p++ - '0');
			if (++digits > 5)
				return -EINVAL;
		}
		if (!digits)
			break;
		if (x > 1023 || (i && x < v[i - 1]))
			return -EINVAL;
		v[i++] = x;
	}
	if (i != LH_POINTS)
		return -EINVAL;
	mutex_lock(&lh_lock);
	memcpy(lh_custom, v, sizeof(v));
	lh_custom_valid = 1;
	lh_custom_gen++;
	mutex_unlock(&lh_lock);
	return len;
}

static ssize_t restore_store(struct kobject *k, struct kobj_attribute *a, const char *buf, size_t len)
{
	mutex_lock(&lh_lock);
	enable = 0;
	lh_dirty = 1;	/* force the default call even if we think we wrote nothing */
	lh_restore("sysfs");
	mutex_unlock(&lh_lock);
	return len;
}

static ssize_t pq_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	int n;

	mutex_lock(&lh_lock);
	n = lh_pq_show(buf, 0);
	mutex_unlock(&lh_lock);
	return n;
}

static ssize_t vr_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	int n;

	mutex_lock(&lh_lock);
	n = lh_pq_vr_show(buf, 0);
	mutex_unlock(&lh_lock);
	return n;
}

static ssize_t vr_store(struct kobject *k, struct kobj_attribute *a, const char *buf, size_t len)
{
	u32 off, n;

	if (sscanf(buf, "%x %x", &off, &n) != 2)
		return -EINVAL;
	mutex_lock(&lh_lock);
	lh_pq_vr_set(off, n);
	mutex_unlock(&lh_lock);
	return len;
}

static struct kobj_attribute a_stats = __ATTR_RO(stats);
static struct kobj_attribute a_pq = __ATTR_RO(pq);
static struct kobj_attribute a_vr = __ATTR(vr, 0644, vr_show, vr_store);
static struct kobj_attribute a_custom = __ATTR(custom_lut, 0644, custom_lut_show, custom_lut_store);
static struct kobj_attribute a_restore = __ATTR(restore, 0200, NULL, restore_store);
static struct attribute *lh_attrs[] = { &a_stats.attr, &a_pq.attr, &a_vr.attr, &a_custom.attr, &a_restore.attr, NULL };
static const struct attribute_group lh_group = { .attrs = lh_attrs };

static int __init lh_init(void)
{
	int i, r;

	lh_lut = kzalloc(sizeof(*lh_lut), GFP_KERNEL);
	if (!lh_lut)
		return -ENOMEM;
	for (i = 0; i < LH_POINTS; i++)
		lh_in[i] = 4 * i;
	lh_cfg_default(&lh_c);
	lh_state_reset(&lh_st);
	lh_kobj = kobject_create_and_add("lumen_hdr", kernel_kobj);
	if (!lh_kobj) {
		r = -ENOMEM;
		goto err_free;
	}
	r = sysfs_create_group(lh_kobj, &lh_group);
	if (r)
		goto err_kobj;
	r = register_pm_notifier(&lh_pm_nb);
	if (r)
		goto err_kobj;
	lh_last_tick = jiffies;
	lh_task = kthread_run(lh_thread, NULL, "lumen_hdr");
	if (IS_ERR(lh_task)) {
		r = PTR_ERR(lh_task);
		goto err_pm;
	}
	pr_info("lumen_hdr: loaded (enable %d mode %d), nothing written until enabled on HDR10\n", enable, mode);
	return 0;
err_pm:
	unregister_pm_notifier(&lh_pm_nb);
err_kobj:
	kobject_put(lh_kobj);
err_free:
	kfree(lh_lut);
	return r;
}

static void __exit lh_exit(void)
{
	kthread_stop(lh_task);
	unregister_pm_notifier(&lh_pm_nb);
	mutex_lock(&lh_lock);
	lh_restore("unload");
	mutex_unlock(&lh_lock);
	kobject_put(lh_kobj);
	kfree(lh_lut);
	lh_pq_free();
	pr_info("lumen_hdr: unloaded (writes %u restores %u)\n", n_writes, n_restores);
}

module_init(lh_init);
module_exit(lh_exit);
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Lumen HDR scene-adaptive HDR10 tone curve");
MODULE_SOFTDEP("pre: mik utpa2k kdrv_xc");
