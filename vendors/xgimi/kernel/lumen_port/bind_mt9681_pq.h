/* SPDX-License-Identifier: GPL-2.0 */
/*
 * TMO customer mode of the stock MediaTek PQ (MT9681 driver sets, utpa2k.ko + kdrv_xc.ko), in memory only. Moved
 * unchanged from Lumen HDR's lumen_hdr_pq.c (live-proven on an X50 Ultra, stock v1.3.38), names and log prefix only.
 *
 * The PQ keeps one mode bit and one block descriptor (u32 offset, u16 size) per customer IP in its
 * virtual register (VR) memory. While the TMO bit is clear, or the descriptor is empty, the driver
 * refuses every customer TMO write (mik.ko MI_DISP_SetAttr 0x307). The module sets them only while
 * it drives the curve and on leave puts bit, descriptor and block bytes back as read, with the stock
 * CFD update in between so the CFD TMO type follows. Evidence: the an earlier change the design notes.
 */
#ifndef BIND_MT9681_PQ_H
#define BIND_MT9681_PQ_H

#include "bind_mt9681_os.h"

struct mt_pq_info {
	u8 mode;	/* VR mode byte of the TMO IP */
	u32 param;	/* VR offset of the TMO parameter block */
	u16 size;	/* its size */
	u8 head[8];	/* first bytes of the block */
	int type;	/* CFD TMO customize type (kdrv_xc), -1 when not readable */
};

void mt_pq_read(struct mt_pq_info *i);
int mt_pq_active(void);
int mt_pq_enter(void);		/* 0 when the TMO IP is in customer mode and the old state is saved */
int mt_pq_keep(void);		/* while active: 1 when bit or descriptor had been dropped and were set again */
int mt_pq_leave(void);		/* bit, CFD type, descriptor and block back as before; 0 on success */
int mt_pq_show(char *buf, int n);
int mt_pq_vr_set(u32 off, u32 len);
int mt_pq_vr_show(char *buf, int n);
void mt_pq_free(void);

#endif
