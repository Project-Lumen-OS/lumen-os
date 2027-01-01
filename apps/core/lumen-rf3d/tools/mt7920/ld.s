; SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
; loader: runs once from the HCI hook, refreshes the instruction cache, then init
hook_once:
ADDI sp,sp,-0x20
SWI a0,[sp + 0x0]
SWI a1,[sp + 0x4]
SWI a2,[sp + 0x8]
SWI a3,[sp + 0xc]
SWI a4,[sp + 0x10]
SWI a5,[sp + 0x14]
SWI lp,[sp + 0x18]
li a3,0x0097e000
li a2,0x0097fc00
ldl:
CCTL a0,a3,0x18,0x0
ADDI a3,a3,0x20
BNE a3,a2,@ldl
li a3,0x00966cf8
CCTL a0,a3,0x18,0x0
li a3,0x0090071c
CCTL a0,a3,0x18,0x0
li a3,0x00900efc
CCTL a0,a3,0x18,0x0
DSB
ISB
li ta,INIT
JRAL ta
; from now on the light hook serves every command
li a0,0x02002ba4
li a1,RUN
SWI a1,[a0 + 0x0]
LWI a0,[sp + 0x0]
LWI a1,[sp + 0x4]
LWI a2,[sp + 0x8]
LWI a3,[sp + 0xc]
LWI a4,[sp + 0x10]
LWI a5,[sp + 0x14]
LWI lp,[sp + 0x18]
ADDI sp,sp,0x20
li ta,0x008121b2
JR ta
