/* SPDX-License-Identifier: GPL-2.0 */
/*
 * lk_reloc.S: the relocation code of lumen_kexec. It is arch/arm/kernel/relocate_kernel.S of Linux 4.19 with its four
 * parameter words kept inside the copy: lumen_kexec copies lk_reloc .. lk_reloc_end into a page that lies outside every
 * destination, writes the words there and enters it through soft_restart(), so it runs from its physical address with
 * the MMU and the caches off. It walks the page list (IND_* flags of include/linux/kexec.h), copies every source page
 * to its destination, invalidates the instruction cache and branch predictor (the old kernel's code lived at the same
 * addresses) and enters the new kernel with r0 = 0, r1 = machine type (~0: device tree boot), r2 = device tree.
 */
#include <linux/linkage.h>
#include <asm/assembler.h>

	.text
	.arm
	.align	5
	.globl	lk_reloc
lk_reloc:
	ldr	r0, lk_reloc_list
	ldr	r1, lk_reloc_start
	cmp	r0, #0
	beq	2f
0:	ldr	r3, [r0], #4			@ next entry of the list
	tst	r3, #1				@ IND_DESTINATION: r4 = where the next source pages go
	beq	1f
	bic	r4, r3, #1
	b	0b
1:	tst	r3, #2				@ IND_INDIRECTION: continue on the next list page
	beq	1f
	bic	r0, r3, #2
	b	0b
1:	tst	r3, #4				@ IND_DONE
	bne	2f
	tst	r3, #8				@ IND_SOURCE: copy one page (1024 words) to r4
	beq	0b
	bic	r3, r3, #8
	mov	r6, #1024
9:	ldr	r5, [r3], #4
	str	r5, [r4], #4
	subs	r6, r6, #1
	bne	9b
	b	0b
2:	dsb					@ every copied word in memory before the new kernel runs
	mov	r0, #0
	mcr	p15, 0, r0, c7, c5, 0		@ ICIALLU: no stale line of the old kernel
	mcr	p15, 0, r0, c7, c5, 6		@ BPIALL
	dsb
	isb
	mov	lr, r1
	ldr	r1, lk_reloc_mach
	ldr	r2, lk_reloc_dtb
	bx	lr

	.align	2
	.globl	lk_reloc_list
lk_reloc_list:					@ physical address of the first list page
	.long	0
	.globl	lk_reloc_start
lk_reloc_start:					@ physical entry of the new kernel
	.long	0
	.globl	lk_reloc_mach
lk_reloc_mach:					@ r1 of the new kernel
	.long	0
	.globl	lk_reloc_dtb
lk_reloc_dtb:					@ r2 of the new kernel: physical address of its device tree
	.long	0
	.globl	lk_reloc_end
lk_reloc_end:
