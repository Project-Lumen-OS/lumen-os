// SPDX-License-Identifier: GPL-2.0
/* Host driver for the Lumen HDR engine: same C file as the kernel module, fed from stdin.
 *   curve SRC_NITS TARGET_DNITS PANEL_DNITS        -> 256 output codes
 *   run TARGET_DNITS STRENGTH BUDGET_PPM            -> then per line: dt_ms nbins b0..bn-1
 *                                                     prints: raw_nits smooth_nits src_nits cut apl_nits out0..out255
 * Highlight options (lumen_hdr_curve.h; the two commands above use the defaults = the original engine):
 *   curve2 SRC_NITS TARGET_DNITS PANEL_DNITS KNEE_PCT KNEE_MIN_PCT END_SLOPE_PCT
 *   run2 TARGET_DNITS PANEL_DNITS STRENGTH BUDGET_PPM META_MODE META_NITS KNEE_PCT KNEE_MIN_PCT END_SLOPE_PCT
 *        same per-line input as run; nbins 0 = a failed histogram read. Same output as run plus knee_nits
 *        after apl_nits.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "../lumen_hdr_curve.h"

int main(int argc, char **argv)
{
	struct lh_cfg c;
	struct lh_state s;
	u16 in[LH_POINTS];
	u32 out[LH_POINTS], h[LH_MAX_BINS];
	int i;

	lh_cfg_default(&c);
	lh_state_reset(&s);
	if (argc >= 5 && !strcmp(argv[1], "curve")) {
		c.target_dnits = atoi(argv[3]);
		c.panel_dnits = atoi(argv[4]);
		lh_build_curve(lh_nq_to_pq((u32)atoi(argv[2]) * LH_NQ), &c, in, out);
		for (i = 0; i < LH_POINTS; i++)
			printf("%u%c", out[i], i == LH_POINTS - 1 ? '\n' : ' ');
		return 0;
	}
	if (argc >= 5 && !strcmp(argv[1], "run")) {
		unsigned dt, nb;

		c.target_dnits = atoi(argv[2]);
		c.strength = atoi(argv[3]);
		c.budget_ppm = atoi(argv[4]);
		while (scanf("%u %u", &dt, &nb) == 2) {
			int cut;
			u32 src;

			if (nb > LH_MAX_BINS)
				return 2;
			for (i = 0; i < (int)nb; i++)
				if (scanf("%u", &h[i]) != 1)
					return 2;
			cut = lh_observe(&s, &c, h, nb, dt);
			src = lh_source_pq(&s, &c);
			lh_build_curve(src, &c, in, out);
			printf("%u %u %u %d %u", lh_pq_to_nq(s.pq_raw) / LH_NQ, lh_pq_to_nq(s.pq_smooth) / LH_NQ,
			       lh_pq_to_nq(src) / LH_NQ, cut, lh_pq_to_nq(s.apl_pq) / LH_NQ);
			for (i = 0; i < LH_POINTS; i++)
				printf(" %u", out[i]);
			printf("\n");
		}
		return 0;
	}
	if (argc >= 8 && !strcmp(argv[1], "curve2")) {
		c.target_dnits = atoi(argv[3]);
		c.panel_dnits = atoi(argv[4]);
		c.knee_pct = atoi(argv[5]);
		c.knee_min_pct = atoi(argv[6]);
		c.end_slope_pct = atoi(argv[7]);
		lh_build_curve(lh_nq_to_pq((u32)atoi(argv[2]) * LH_NQ), &c, in, out);
		for (i = 0; i < LH_POINTS; i++)
			printf("%u%c", out[i], i == LH_POINTS - 1 ? '\n' : ' ');
		return 0;
	}
	if (argc >= 11 && !strcmp(argv[1], "run2")) {
		unsigned dt, nb, meta;

		c.target_dnits = atoi(argv[2]);
		c.panel_dnits = atoi(argv[3]);
		c.strength = atoi(argv[4]);
		c.budget_ppm = atoi(argv[5]);
		c.meta_mode = atoi(argv[6]);
		meta = atoi(argv[7]);
		c.knee_pct = atoi(argv[8]);
		c.knee_min_pct = atoi(argv[9]);
		c.end_slope_pct = atoi(argv[10]);
		while (scanf("%u %u", &dt, &nb) == 2) {
			int cut = 0;
			u32 src, sp;
			s64 ks;

			if (nb > LH_MAX_BINS)
				return 2;
			for (i = 0; i < (int)nb; i++)
				if (scanf("%u", &h[i]) != 1)
					return 2;
			s.meta_pq = c.meta_mode && meta ? lh_nq_to_pq(meta * LH_NQ) : 0;	/* as the module sets it */
			if (nb)
				cut = lh_observe(&s, &c, h, nb, dt);
			else
				lh_hist_missed(&s, dt);
			src = lh_source_pq(&s, &c);
			lh_build_curve(src, &c, in, out);
			sp = src < 64 ? 64 : src;
			ks = lh_knee_q16(sp, &c);
			printf("%u %u %u %d %u %u", lh_pq_to_nq(s.pq_raw) / LH_NQ, lh_pq_to_nq(s.pq_smooth) / LH_NQ,
			       lh_pq_to_nq(src) / LH_NQ, cut, lh_pq_to_nq(s.apl_pq) / LH_NQ,
			       lh_pq_to_nq((u32)((ks * sp) >> 16)) / LH_NQ);
			for (i = 0; i < LH_POINTS; i++)
				printf(" %u", out[i]);
			printf("\n");
		}
		return 0;
	}
	fprintf(stderr, "usage: curve SRC TGT PANEL | run TGT STRENGTH BUDGET < hist | curve2 SRC TGT PANEL KNEE KMIN SLOPE |"
		" run2 TGT PANEL STRENGTH BUDGET META_MODE META_NITS KNEE KMIN SLOPE < hist\n");
	return 1;
}
