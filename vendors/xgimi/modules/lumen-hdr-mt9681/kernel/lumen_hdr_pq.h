/* SPDX-License-Identifier: GPL-2.0 */
/*
 * TMO customer mode of the stock MediaTek PQ (X50 family, utpa2k.ko + kdrv_xc.ko), in memory only.
 *
 * The PQ keeps one mode bit and one block descriptor (u32 offset, u16 size) per customer IP in its
 * virtual register (VR) memory. While the TMO bit is clear, or the descriptor is empty, the driver
 * refuses every customer TMO write (mik.ko MI_DISP_SetAttr 0x307). The module sets them only while
 * it drives the curve and on leave puts bit, descriptor and block bytes back as read, with the stock
 * CFD update in between so the CFD TMO type follows. Evidence: the design notes.
 */
#ifndef LUMEN_HDR_PQ_H
#define LUMEN_HDR_PQ_H

#include <linux/types.h>

struct lh_pq_info {
	u8 mode;	/* VR mode byte of the TMO IP */
	u32 param;	/* VR offset of the TMO parameter block */
	u16 size;	/* its size */
	u8 head[8];	/* first bytes of the block */
	int type;	/* CFD TMO customize type (kdrv_xc), -1 when not readable */
};

void lh_pq_read(struct lh_pq_info *i);
int lh_pq_active(void);
int lh_pq_enter(void);		/* 0 when the TMO IP is in customer mode and the old state is saved */
int lh_pq_keep(void);		/* while active: 1 when bit or descriptor had been dropped and were set again */
int lh_pq_leave(void);		/* bit, CFD type, descriptor and block back as before; 0 on success */
int lh_pq_show(char *buf, int n);
int lh_pq_vr_set(u32 off, u32 len);
int lh_pq_vr_show(char *buf, int n);
void lh_pq_free(void);

#endif
