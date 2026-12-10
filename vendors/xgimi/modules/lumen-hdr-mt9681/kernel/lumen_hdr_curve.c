// SPDX-License-Identifier: GPL-2.0
/* Lumen HDR tone-curve engine, integer only. See lumen_hdr_curve.h. */
#include "lumen_hdr_curve.h"
#include "lumen_hdr_tables.h"

#ifdef __KERNEL__
#include <linux/string.h>
#else
#include <string.h>
#endif

void lh_cfg_default(struct lh_cfg *c)
{
	c->panel_dnits = 3405;
	c->target_dnits = 3405;
	c->static_nits = 1000;
	c->strength = 100;
	c->budget_ppm = 100;
	c->min_peak_nits = 400;
	c->max_peak_nits = 4000;
	c->rise_ms = 350;
	c->fall_ms = 2500;
	c->cut_permille = 600;
	c->meta_mode = 0;
	c->knee_pct = 150;
	c->knee_min_pct = 0;
	c->end_slope_pct = 0;
	c->hist_stale_ms = 1000;
}

void lh_state_reset(struct lh_state *s)
{
	memset(s, 0, sizeof(*s));
}

u32 lh_pq_to_nq(u32 pq)
{
	u32 k, f, a, b;

	if (pq >= LH_Q16)
		return lh_pq2nits[1024];
	k = pq >> 6;		/* table step = 1/1024 = 64 in Q16 */
	f = pq & 63;
	a = lh_pq2nits[k];
	b = lh_pq2nits[k + 1];
	return a + (u32)(((u64)(b - a) * f + 32) >> 6);
}

u32 lh_nq_to_pq(u32 n)
{
	int lo = 0, hi = 1024;
	u32 a, b;

	if (n == 0)
		return 0;
	if (n >= lh_pq2nits[1024])
		return LH_Q16;
	while (hi - lo > 1) {	/* largest lo with table[lo] <= n */
		int mid = (lo + hi) / 2;

		if (lh_pq2nits[mid] <= n)
			lo = mid;
		else
			hi = mid;
	}
	a = lh_pq2nits[lo];
	b = lh_pq2nits[lo + 1];
	if (b == a)
		return (u32)lo << 6;
	return ((u32)lo << 6) + (u32)(((u64)(n - a) << 6) / (b - a));
}

u32 lh_encode_out(u32 nq, u32 panel_dnits)
{
	/* lin = nits / panel in Q24; nearest code with code2lin[c] ~ lin */
	u64 lin;
	int lo = 0, hi = 1023;

	if (!panel_dnits)
		return 0;
	lin = ((u64)nq * 10 << 24) / ((u64)panel_dnits * LH_NQ);
	if (lin >= lh_code2lin[1023])
		return 1023;
	while (hi - lo > 1) {
		int mid = (lo + hi) / 2;

		if (lh_code2lin[mid] <= lin)
			lo = mid;
		else
			hi = mid;
	}
	return (lin - lh_code2lin[lo] <= lh_code2lin[hi] - lin) ? (u32)lo : (u32)hi;
}

static u32 lh_alpha_q16(u32 dt_ms, u32 tau_ms)
{
	/* first-order low pass: alpha = dt / (tau + dt) */
	if (!tau_ms)
		return LH_Q16;
	return (u32)(((u64)dt_ms << 16) / (tau_ms + dt_ms));
}

static u32 lh_hist_peak_pq(const u32 *h, int n, u32 budget_ppm, u32 *apl)
{
	u64 total = 0, acc = 0, thr, wsum = 0;
	int i;
	u32 width = LH_Q16 / n;	/* bin width in Q16 PQ */

	for (i = 0; i < n; i++) {
		total += h[i];
		wsum += (u64)h[i] * (2 * i + 1);
	}
	if (!total) {
		*apl = 0;
		return 0;
	}
	*apl = (u32)((wsum * width / 2) / total);
	thr = total * budget_ppm / 1000000;
	for (i = n - 1; i >= 0; i--) {
		if (h[i] && acc + h[i] > thr) {
			/* the peak lies inside bin i: (thr - acc) of h[i] pixels sit above it */
			u64 frac = ((thr - acc) << 16) / h[i];	/* Q16 share of the bin above the peak */

			return (u32)((u64)(i + 1) * width - ((frac * width) >> 16));
		}
		acc += h[i];
	}
	return 0;
}

int lh_observe(struct lh_state *s, const struct lh_cfg *c, const u32 *hist, int n, u32 dt_ms)
{
	u32 norm[LH_MAX_BINS];
	u64 total = 0;
	u32 l1 = 0, pq, lo, hi, a;
	int i, cut = 0;

	if (n <= 0 || n > LH_MAX_BINS) {
		lh_hist_missed(s, dt_ms);
		return 0;
	}
	for (i = 0; i < n; i++)
		total += hist[i];
	if (!total) {
		lh_hist_missed(s, dt_ms);
		return 0;
	}
	for (i = 0; i < n; i++) {
		norm[i] = (u32)(((u64)hist[i] * 1000) / total);
		if (s->have_prev)
			l1 += norm[i] > s->prev_norm[i] ? norm[i] - s->prev_norm[i] : s->prev_norm[i] - norm[i];
	}
	pq = lh_hist_peak_pq(hist, n, c->budget_ppm, &s->apl_pq);
	lo = lh_nq_to_pq(c->min_peak_nits * LH_NQ);
	hi = lh_nq_to_pq(c->max_peak_nits * LH_NQ);
	if (pq < lo)
		pq = lo;
	if (pq > hi)
		pq = hi;
	s->pq_raw = pq;
	s->last_l1 = l1;
	s->hist_age_ms = 0;
	if (!s->have_prev || l1 >= c->cut_permille) {
		if (s->have_prev)
			cut = 1;
		s->pq_smooth = pq;
	} else {
		a = lh_alpha_q16(dt_ms, pq > s->pq_smooth ? c->rise_ms : c->fall_ms);
		if (pq > s->pq_smooth)
			s->pq_smooth += (u32)(((u64)(pq - s->pq_smooth) * a) >> 16);
		else
			s->pq_smooth -= (u32)(((u64)(s->pq_smooth - pq) * a) >> 16);
	}
	for (i = 0; i < n; i++)
		s->prev_norm[i] = norm[i];
	s->have_prev = 1;
	s->frames++;
	s->cuts += cut;
	return cut;
}

void lh_hist_missed(struct lh_state *s, u32 dt_ms)
{
	s->hist_age_ms = s->hist_age_ms > 0x7fffffff - dt_ms ? 0x7fffffff : s->hist_age_ms + dt_ms;
}

u32 lh_source_pq(const struct lh_state *s, const struct lh_cfg *c)
{
	u32 st = lh_nq_to_pq(c->static_nits * LH_NQ);
	int meta = c->meta_mode && s->meta_pq;
	u32 dy, k = c->strength > 100 ? 100 : c->strength, src;

	if (meta)
		st = s->meta_pq;	/* the stream's own peak replaces the static guess */
	dy = s->have_prev ? s->pq_smooth : st;
	if (c->meta_mode && s->hist_age_ms > c->hist_stale_ms)
		dy = st;		/* no fresh scene data: metadata (or the static peak), never the ceiling */
	if (dy >= st)
		src = st + (u32)(((u64)(dy - st) * k) / 100);
	else
		src = st - (u32)(((u64)(st - dy) * k) / 100);
	if (meta && src > s->meta_pq)
		src = s->meta_pq;
	return src;
}

/* Q16 multiply */
static inline s64 qm(s64 a, s64 b)
{
	return (a * b) >> 16;
}

/* BT.2390 knee start relative to the source peak: 1.5 * maxlum - 0.5 */
static s64 lh_knee_2390(s64 maxlum)
{
	s64 ks = (3 * maxlum) / 2 - LH_Q16 / 2;

	return ks < 0 ? 0 : ks;
}

static s64 lh_maxlum(u32 src_pq, const struct lh_cfg *c)
{
	u32 tgt_pq = lh_nq_to_pq((u32)((u64)c->target_dnits * LH_NQ / 10));

	if (src_pq < 64)
		src_pq = 64;
	return ((s64)tgt_pq << 16) / src_pq;	/* BT.2390: target peak relative to the source range */
}

/*
 * Knee start. knee_pct > 150 starts the roll-off lower (k * maxlum - (k - 1)), which leaves the
 * segment above it a steeper average slope; knee_min_pct keeps the levels below that share of the
 * target 1:1 (25 = a quarter of the screen peak).
 * Never above the BT.2390 knee: the chord slope of the segment stays >= 1/3, so with an end slope
 * <= 1 the Hermite segment is monotone.
 */
static s64 lh_knee(s64 maxlum, u32 src_pq, const struct lh_cfg *c)
{
	s64 ks = lh_knee_2390(maxlum), k2;
	u32 kp = c->knee_pct < 150 ? 150 : c->knee_pct > 400 ? 400 : c->knee_pct;

	if (kp == 150 && !c->knee_min_pct)
		return ks;
	k2 = ((s64)kp * maxlum) / 100 - ((s64)(kp - 100) << 16) / 100;
	if (c->knee_min_pct) {
		u32 kn = (u32)((u64)c->target_dnits * (c->knee_min_pct > 100 ? 100 : c->knee_min_pct) * LH_NQ / 1000);
		s64 kf = ((s64)lh_nq_to_pq(kn) << 16) / (src_pq < 64 ? 64 : src_pq);

		if (k2 < kf)
			k2 = kf;
	}
	if (k2 < 0)
		k2 = 0;
	return k2 < ks ? k2 : ks;
}

s64 lh_knee_q16(u32 src_pq, const struct lh_cfg *c)
{
	return lh_knee(lh_maxlum(src_pq, c), src_pq, c);
}

void lh_build_curve(u32 src_pq, const struct lh_cfg *c, u16 *in, u32 *out)
{
	u32 tgt_pq = lh_nq_to_pq((u32)((u64)c->target_dnits * LH_NQ / 10));
	s64 maxlum, ks, se;
	u32 prev = 0;
	int i;

	if (src_pq < 64)
		src_pq = 64;
	maxlum = lh_maxlum(src_pq, c);
	ks = lh_knee(maxlum, src_pq, c);	/* knee start */
	se = ((s64)(c->end_slope_pct > 100 ? 100 : c->end_slope_pct) << 16) / 100;
	if (se && maxlum < LH_Q16) {
		/*
		 * The end slope takes its room from the middle of the roll-off: with the chord slope dl of the
		 * segment at 1/3 (the BT.2390 knee) any end slope starves the middle (minimum slope 0.04 at an
		 * end slope of 0.85). Cap it at 9 * (dl - 1/3): 0 at the BT.2390 knee (the original curve),
		 * full at dl >= ~0.43, and the middle keeps a slope of at least ~0.4 * dl in between.
		 */
		s64 dl = ((maxlum - ks) << 16) / (LH_Q16 - ks);
		s64 cap = 9 * (dl - LH_Q16 / 3);

		if (cap < 0)
			cap = 0;
		if (se > cap)
			se = cap;
	}
	for (i = 0; i < LH_POINTS; i++) {
		u32 code = 4 * i;
		u32 e_in = (u32)(((u64)code << 16) / 1023);	/* Q16 PQ of the input */
		s64 e1, e2;
		u32 e4, nq, o;

		in[i] = (u16)code;
		if (maxlum >= LH_Q16) {
			/* scene fits the screen: identity up to the target, clip above */
			e4 = e_in < tgt_pq ? e_in : tgt_pq;
		} else {
			e1 = ((s64)e_in << 16) / src_pq;
			if (e1 >= LH_Q16) {
				e2 = maxlum;
			} else if (e1 < ks) {
				e2 = e1;
			} else {
				/* Hermite spline from (ks, slope 1) to (1, maxlum, slope se) */
				s64 t = ((e1 - ks) << 16) / (LH_Q16 - ks);
				s64 t2 = qm(t, t), t3 = qm(t2, t);
				s64 h00 = 2 * t3 - 3 * t2 + LH_Q16;
				s64 h10 = t3 - 2 * t2 + t;
				s64 h01 = -2 * t3 + 3 * t2;

				e2 = qm(h00, ks) + qm(h10, LH_Q16 - ks) + qm(h01, maxlum);
				if (se)
					e2 += qm(qm(t3 - t2, LH_Q16 - ks), se);	/* h11 * (1 - ks) * se */
			}
			if (e2 < 0)
				e2 = 0;
			e4 = (u32)qm(e2, src_pq);
		}
		nq = lh_pq_to_nq(e4);
		o = lh_encode_out(nq, c->panel_dnits);
		if (o < prev)	/* keep monotonic against rounding */
			o = prev;
		out[i] = o;
		prev = o;
	}
}

u32 lh_curve_diff(const u32 *a, const u32 *b)
{
	u32 m = 0, d;
	int i;

	for (i = 0; i < LH_POINTS; i++) {
		d = a[i] > b[i] ? a[i] - b[i] : b[i] - a[i];
		if (d > m)
			m = d;
	}
	return m;
}
