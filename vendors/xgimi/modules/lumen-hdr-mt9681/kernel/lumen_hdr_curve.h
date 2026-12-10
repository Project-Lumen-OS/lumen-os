/* SPDX-License-Identifier: GPL-2.0 */
/*
 * Lumen HDR tone-curve engine (integer only, shared by the kernel module and host tests).
 * Open methods: ITU-R BT.2390 EETF in the PQ domain, scene peak from a luma histogram with a
 * pixel budget, first-order temporal smoothing (fast rise, slow fall), scene-cut reset by the
 * L1 distance of normalised histograms.
 */
#ifndef LUMEN_HDR_CURVE_H
#define LUMEN_HDR_CURVE_H

#ifdef __KERNEL__
#include <linux/types.h>
#else
#include <stdint.h>
typedef uint8_t u8;
typedef uint16_t u16;
typedef uint32_t u32;
typedef int32_t s32;
typedef uint64_t u64;
typedef int64_t s64;
#endif

#define LH_POINTS 256	/* TMO LUT points: input PQ codes 0, 4, ... 1020 */
#define LH_MAX_BINS 64
#define LH_Q16 65536

struct lh_cfg {
	u32 panel_dnits;	/* nits * 10 that output code 1023 means (stock HDR.ini PanelMaxLum 3405) */
	u32 target_dnits;	/* nits * 10 the curve aims at for the brightest output */
	u32 static_nits;	/* source peak of the static curve the strength blends from (stock: 1000) */
	u32 strength;		/* 0..100: 0 = static curve, 100 = fully scene adaptive */
	u32 budget_ppm;		/* pixels allowed above the measured scene peak, parts per million */
	u32 min_peak_nits;	/* scene peak floor */
	u32 max_peak_nits;	/* scene peak ceiling */
	u32 rise_ms;		/* time constant when the scene gets brighter */
	u32 fall_ms;		/* time constant when it gets darker */
	u32 cut_permille;	/* L1 histogram distance (0..2000) that counts as a scene cut */
	/*
	 * Highlight handling. The defaults (0, 150, 0, 0) are the original engine bit for bit: BT.2390
	 * knee, zero slope at the source peak, no stream metadata.
	 */
	u32 meta_mode;		/* 1: the stream's static peak (MaxCLL, else mastering max) caps the source peak */
	u32 knee_pct;		/* knee start ks = k * maxlum - (k - 1) with k = knee_pct / 100 (150 = BT.2390) */
	u32 knee_min_pct;	/* the knee never starts below this share of the target level (0 = off) */
	u32 end_slope_pct;	/* slope of the roll-off at the source peak, percent of 1:1 in PQ (0 = BT.2390) */
	u32 hist_stale_ms;	/* meta_mode: no good histogram for this long = no scene data */
};

struct lh_state {
	int have_prev;
	u32 prev_norm[LH_MAX_BINS];	/* previous histogram, per-mille per bin */
	u32 pq_raw;		/* Q16 PQ of the measured peak this frame */
	u32 pq_smooth;		/* Q16 PQ of the smoothed peak */
	u32 pq_used;		/* Q16 PQ of the source peak the last curve was built for */
	u32 cuts;
	u32 frames;
	u32 last_l1;
	u32 apl_pq;		/* Q16 mean PQ level of the frame */
	u32 meta_pq;		/* Q16 PQ of the stream's static peak, 0 = none (set by the caller) */
	u32 hist_age_ms;	/* time since the last usable histogram */
};

void lh_cfg_default(struct lh_cfg *c);
void lh_state_reset(struct lh_state *s);

/* PQ <-> nits helpers (Q16 PQ, nits in Q12 = 1/4096 nit units) */
#define LH_NQ 4096
u32 lh_pq_to_nq(u32 pq_q16);
u32 lh_nq_to_pq(u32 nq);

/* Output encoding: nits (Q12) -> 10-bit gamma 2.2 code relative to panel_dnits */
u32 lh_encode_out(u32 nq, u32 panel_dnits);

/*
 * Feed one histogram (bins over the 10-bit PQ code range, equal width) taken dt_ms after the
 * previous one. Returns 1 on a scene cut. Updates s->pq_raw / s->pq_smooth.
 */
int lh_observe(struct lh_state *s, const struct lh_cfg *c, const u32 *hist, int nbins, u32 dt_ms);

/* A tick without a usable histogram (read failed): ages the scene data, see hist_stale_ms. */
void lh_hist_missed(struct lh_state *s, u32 dt_ms);

/*
 * Q16 PQ source peak the curve should use now: static peak blended to the smoothed scene peak.
 * meta_mode: the stream's static peak replaces the static guess, caps the result, and is used alone
 * while there is no fresh histogram (never the ceiling).
 */
u32 lh_source_pq(const struct lh_state *s, const struct lh_cfg *c);

/* Q16 PQ knee start (relative to the source peak) the curve uses for this source peak. */
s64 lh_knee_q16(u32 src_pq, const struct lh_cfg *c);

/*
 * Build the 256-point curve for a source peak (Q16 PQ): in[i] = 4 * i (10-bit PQ code),
 * out[i] = 10-bit gamma 2.2 code relative to the panel peak. Output is monotonic: the knee never
 * starts above the BT.2390 one and the end slope is at most 1:1, which keeps the Hermite segment
 * inside the Fritsch-Carlson monotone region.
 */
void lh_build_curve(u32 src_pq_q16, const struct lh_cfg *c, u16 *in, u32 *out);

/* Max absolute code difference of two curves. */
u32 lh_curve_diff(const u32 *a, const u32 *b);

#endif
