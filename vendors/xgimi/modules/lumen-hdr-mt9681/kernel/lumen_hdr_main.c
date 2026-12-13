// SPDX-License-Identifier: GPL-2.0
/*
 * Lumen HDR: scene-adaptive HDR10 tone curve, a client of the Lumen kernel hub (lumen_port, API 1.1).
 *
 * It never touches a vendor driver. It registers one handler on the hub's stage pq.tmo_lut (priority 100, the hub's
 * lumen_port.h): the hub's picture binding of this kernel calls it once per tick with the facts of the main video window
 * (struct lumen_port_pq_info: HDR type, on HDR10 the luma histogram, the luma statistics and the stream's static
 * metadata) and hands the curve it returns to the display driver, only on HDR10; passing gives the vendor curve back.
 * The engine (lumen_hdr_curve.c) follows the scene peak (open BT.2390 method) and builds a 256-point curve (input PQ
 * code 4 * i, output 10-bit gamma 2.2 code relative to the panel peak). With meta_mode the stream's MaxCLL, else its
 * mastering peak, caps that peak, and a failed histogram read counts as no data (the curve falls back to the metadata,
 * never to the ceiling). A curve is handed on again unchanged while no rewrite is due (min_delta, min_write_ms; a scene
 * cut, or a curve the driver has not taken, rewrites at once).
 * It passes (the vendor curve): enable 0, mode 1 (observe only) or <= 0, any signal but HDR10, the hub refused writes.
 *
 * Control: /sys/module/lumen_hdr/parameters/{enable,mode,strength,target_dnits,panel_dnits,...} (Lumen Core sets the ones
 * its Store module's kmod.rows declares), status: /sys/kernel/lumen_hdr/stats, custom LUT (mode 2):
 * /sys/kernel/lumen_hdr/custom_lut, back to the vendor curve: /sys/kernel/lumen_hdr/restore.
 * The self-contained module of images without Lumen Core's kernel module loader is legacy/ (Kbuild LH_LEGACY=1).
 */
#include <linux/module.h>
#include <linux/kernel.h>
#include <linux/mutex.h>
#include <linux/kobject.h>
#include <linux/sysfs.h>
#include <linux/jiffies.h>
#include <linux/string.h>
#include <linux/build_bug.h>
#include "lumen_hdr_curve.h"
#include "lumen_port.h"

#define LH_PRIORITY	100
static_assert(LP_PQ_POINTS == LH_POINTS && LP_PQ_MAX_BINS == LH_MAX_BINS);

/* ---- parameters (all live, read each call) ---- */
static int enable;		/* 0: pass (the vendor curve) */
static int mode = 1;		/* 1 observe, 2 custom_lut, 3 scene adaptive */
static int strength = 100;
static int target_dnits = 3405;
static int panel_dnits = 3405;
static int static_nits = 1000;
static int min_write_ms = 80;
static int min_delta = 2;	/* a new curve when a code moves by at least this much */
static int hdr10_type = -1;	/* -1: the hub's HDR10 of this driver set; N: the raw HDR type N counts as HDR10 */
static int budget_ppm = 100;
static int rise_ms = 350;
static int fall_ms = 2500;
static int cut_permille = 600;
static int verbose;
/*
 * Highlights (lumen_hdr_curve.h). The defaults are the original engine; Lumen HDR's Store module sets
 * meta_mode=1 knee_pct=200 knee_min_pct=25 end_slope_pct=85: the stream's MaxCLL / mastering peak caps the scene peak,
 * the roll-off starts lower and keeps a slope up to the source peak.
 */
static int meta_mode;
static int knee_pct = 150;
static int knee_min_pct;
static int end_slope_pct;
static int hist_stale_ms = 1000;

module_param(enable, int, 0644);
module_param(mode, int, 0644);
module_param(strength, int, 0644);
module_param(target_dnits, int, 0644);
module_param(panel_dnits, int, 0644);
module_param(static_nits, int, 0644);
module_param(min_write_ms, int, 0644);
module_param(min_delta, int, 0644);
module_param(hdr10_type, int, 0644);
module_param(budget_ppm, int, 0644);
module_param(rise_ms, int, 0644);
module_param(fall_ms, int, 0644);
module_param(cut_permille, int, 0644);
module_param(verbose, int, 0644);
module_param(meta_mode, int, 0644);
module_param(knee_pct, int, 0644);
module_param(knee_min_pct, int, 0644);
module_param(end_slope_pct, int, 0644);
module_param(hist_stale_ms, int, 0644);

/* ---- state ---- */
static DEFINE_MUTEX(lh_lock);
static struct kobject *lh_kobj;
static struct lumen_port_reg *lh_reg;
static u32 lh_cur[LH_POINTS], lh_next[LH_POINTS];
static u16 lh_in[LH_POINTS];
static u32 lh_custom[LH_POINTS];
static int lh_custom_valid, lh_custom_gen;
static int lh_have_cur;			/* lh_cur is the curve handed on last */
static unsigned long lh_last_emit;
static struct lh_state lh_st;
static struct lh_cfg lh_c;
static struct lumen_port_pq_info lh_info;	/* the facts of the last call */
static int lh_hdr10, lh_set;
static u32 lh_meta_nits_now, lh_src_nq;
static u32 n_calls, n_hdr10, n_emits, n_custom, n_refused;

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
 * Peak the stream declares: MaxCLL when it is a plausible value, else the mastering display peak (0.0001 nit units
 * from the decoder, 1 nit units from HDMI). 0 = nothing usable.
 */
static u32 lh_meta_peak_nits(const struct lumen_port_pq_info *m)
{
	if (!m->meta_ok)
		return 0;
	if (m->max_cll >= 100 && m->max_cll <= 10000)
		return m->max_cll;
	if (m->max_lum >= 1000000 && m->max_lum <= 100000000)
		return m->max_lum / 10000;
	if (m->max_lum >= 100 && m->max_lum <= 10000)
		return m->max_lum;
	return 0;
}

/* the scene state and the curve handed on are forgotten (the vendor curve is back) */
static void lh_forget(void)
{
	lh_have_cur = 0;
	memset(lh_cur, 0, sizeof(lh_cur));
	lh_state_reset(&lh_st);
}

static int lh_on_tmo(void *priv, const struct lumen_port_ctx *ctx, const struct lumen_port_value *in,
		     struct lumen_port_value *out)
{
	const struct lumen_port_pq_info *i = ctx->info;
	u32 dt, src, nits;
	int cut, due, r = LUMEN_PORT_PASS;

	if (!i || i->size < sizeof(*i) || out->size != sizeof(lh_cur))
		return LUMEN_PORT_PASS;
	mutex_lock(&lh_lock);
	n_calls++;
	lh_info = *i;
	lh_hdr10 = hdr10_type < 0 ? i->hdr10 : i->hdr_type == (u32)hdr10_type;
	if (!enable || mode <= 0 || !lh_hdr10) {
		if (lh_have_cur || lh_st.frames)
			lh_forget();
		goto out;
	}
	n_hdr10++;
	dt = i->dt_ms ? i->dt_ms : 1;
	lh_fill_cfg();
	nits = lh_c.meta_mode ? lh_meta_peak_nits(i) : 0;
	lh_meta_nits_now = nits;
	lh_st.meta_pq = nits ? lh_nq_to_pq(nits * LH_NQ) : 0;
	if (i->hist_ok && i->bins > 0 && i->bins <= LH_MAX_BINS) {
		cut = lh_observe(&lh_st, &lh_c, i->hist, i->bins, dt);
		if (cut && verbose)
			pr_info("lumen_hdr: scene cut, peak %u nits\n", lh_pq_to_nq(lh_st.pq_raw) / LH_NQ);
	} else {
		cut = 0;
		lh_hist_missed(&lh_st, dt);	/* no data: ages the scene peak, never reads as a peak */
	}
	if (i->refused) {
		n_refused++;
		goto out;		/* the driver refused the curve: the vendor curve until the hub's handlers change */
	}
	if (mode == 2) {
		if (lh_custom_valid) {
			memcpy(out->data, lh_custom, sizeof(lh_custom));
			n_custom++;
			r = LUMEN_PORT_SET;
		}
		goto out;
	}
	if (mode != 3)
		goto out;		/* observe only */
	if (!i->hist_ok && !lh_c.meta_mode) {
		/* original engine: no histogram, no new curve (the one on screen stays) */
		if (lh_have_cur) {
			memcpy(out->data, lh_cur, sizeof(lh_cur));
			r = LUMEN_PORT_SET;
		}
		goto out;
	}
	src = lh_source_pq(&lh_st, &lh_c);
	lh_src_nq = lh_pq_to_nq(src);
	lh_build_curve(src, &lh_c, lh_in, lh_next);
	due = !lh_have_cur || !i->written || cut ||
	      (lh_curve_diff(lh_next, lh_cur) >= (u32)max(min_delta, 1) &&
	       time_after_eq(jiffies, lh_last_emit + msecs_to_jiffies(min_write_ms)));
	if (due) {
		memcpy(lh_cur, lh_next, sizeof(lh_cur));
		lh_have_cur = 1;
		lh_last_emit = jiffies;
		lh_st.pq_used = src;
		n_emits++;
	}
	memcpy(out->data, lh_cur, sizeof(lh_cur));
	r = LUMEN_PORT_SET;
out:
	lh_set = r == LUMEN_PORT_SET;
	mutex_unlock(&lh_lock);
	return r;
}

static struct lumen_port_handler lh_handler = {
	.abi = LUMEN_PORT_ABI,
	.size = sizeof(struct lumen_port_handler),
	.stage = LP_STAGE_PQ_TMO_LUT,
	.priority = LH_PRIORITY,
	.fn = lh_on_tmo,
	.owner = THIS_MODULE,
	.name = "lumen_hdr",
};

/* ---- sysfs: /sys/kernel/lumen_hdr ---- */
static ssize_t stats_show(struct kobject *k, struct kobj_attribute *a, char *buf)
{
	int n = 0, i, bins;

	mutex_lock(&lh_lock);
	bins = lh_info.bins > 0 && lh_info.bins <= LH_MAX_BINS ? lh_info.bins : 0;
	n += sysfs_emit_at(buf, n, "enable %d mode %d hdr_type %d hdr10_type %d hdr10 %d set %d written %d pq_active %d refused %d\n",
			   enable, mode, (int)lh_info.hdr_type, hdr10_type, lh_hdr10, lh_set, lh_info.written,
			   lh_info.pq_active, lh_info.refused);
	n += sysfs_emit_at(buf, n, "calls %u hdr10_calls %u curves %u custom %u refused_calls %u\n",
			   n_calls, n_hdr10, n_emits, n_custom, n_refused);
	n += sysfs_emit_at(buf, n, "peak_raw_nits %u peak_smooth_nits %u peak_used_nits %u apl_nits %u cuts %u frames %u l1 %u\n",
			   lh_pq_to_nq(lh_st.pq_raw) / LH_NQ, lh_pq_to_nq(lh_st.pq_smooth) / LH_NQ,
			   lh_pq_to_nq(lh_st.pq_used) / LH_NQ, lh_pq_to_nq(lh_st.apl_pq) / LH_NQ,
			   lh_st.cuts, lh_st.frames, lh_st.last_l1);
	n += sysfs_emit_at(buf, n, "luma ok %d bits %u min %u max %u avg %d\n", lh_info.luma_ok, lh_info.luma_bits,
			   lh_info.luma_min, lh_info.luma_max, lh_info.luma_avg);
	n += sysfs_emit_at(buf, n, "hist");
	for (i = 0; i < bins; i++)
		n += sysfs_emit_at(buf, n, " %u", lh_info.hist[i]);
	n += sysfs_emit_at(buf, n, "\ncurve");
	for (i = 0; i < LH_POINTS; i += 16)
		n += sysfs_emit_at(buf, n, " %u", lh_cur[i]);
	n += sysfs_emit_at(buf, n, " %u\n", lh_cur[LH_POINTS - 1]);
	{
		u32 sp = lh_nq_to_pq(lh_src_nq);
		s64 ks = sp ? lh_knee_q16(sp, &lh_c) : 0;

		n += sysfs_emit_at(buf, n, "meta mode %d nits %u ok %d max_cll %u max_lum %u flags %u %u hist_age_ms %u src_nits %u knee_nits %u knee_pct %u knee_min %u end_slope %u\n",
				   meta_mode, lh_meta_nits_now, lh_info.meta_ok, lh_info.max_cll, lh_info.max_lum,
				   lh_info.master_flag, lh_info.cll_flag, lh_st.hist_age_ms, lh_src_nq / LH_NQ,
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

/* back to the vendor curve: enable 0 (the hub puts the stock state back on its next tick) */
static ssize_t restore_store(struct kobject *k, struct kobj_attribute *a, const char *buf, size_t len)
{
	mutex_lock(&lh_lock);
	enable = 0;
	mutex_unlock(&lh_lock);
	return len;
}

static struct kobj_attribute a_stats = __ATTR_RO(stats);
static struct kobj_attribute a_custom = __ATTR(custom_lut, 0644, custom_lut_show, custom_lut_store);
static struct kobj_attribute a_restore = __ATTR(restore, 0200, NULL, restore_store);
static struct attribute *lh_attrs[] = { &a_stats.attr, &a_custom.attr, &a_restore.attr, NULL };
static const struct attribute_group lh_group = { .attrs = lh_attrs };

static int __init lh_init(void)
{
	int i, r;

	for (i = 0; i < LH_POINTS; i++)
		lh_in[i] = 4 * i;
	lh_cfg_default(&lh_c);
	lh_state_reset(&lh_st);
	lh_kobj = kobject_create_and_add("lumen_hdr", kernel_kobj);
	if (!lh_kobj)
		return -ENOMEM;
	r = sysfs_create_group(lh_kobj, &lh_group);
	if (r)
		goto err;
	/* last: the hub may call the handler from now on (-ENOENT: this kernel + driver set has no bound picture path) */
	r = lumen_port_register(&lh_handler, &lh_reg);
	if (r) {
		pr_info("lumen_hdr: %s not available from the hub (%d)\n", LP_STAGE_PQ_TMO_LUT, r);
		goto err;
	}
	pr_info("lumen_hdr: on the hub's %s (enable %d mode %d), the vendor curve until enabled on HDR10\n",
		LP_STAGE_PQ_TMO_LUT, enable, mode);
	return 0;
err:
	kobject_put(lh_kobj);
	return r;
}

static void __exit lh_exit(void)
{
	/* without lh_lock: unregister waits for a running call of the handler, which takes it */
	lumen_port_unregister(lh_reg);
	kobject_put(lh_kobj);
	pr_info("lumen_hdr: unloaded (curves %u), the hub puts the vendor curve back\n", n_emits);
}

module_init(lh_init);
module_exit(lh_exit);
#ifdef MODULE_IMPORT_NS
MODULE_IMPORT_NS(LUMEN_PORT);
#endif
MODULE_INFO(lumen_stage, "pq.tmo_lut:100");
MODULE_SOFTDEP("pre: lumen_port");
MODULE_LICENSE("GPL");
MODULE_DESCRIPTION("Lumen HDR scene-adaptive HDR10 tone curve, a client of the Lumen kernel hub");
