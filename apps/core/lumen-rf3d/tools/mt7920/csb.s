; SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
; CSB transmitter for MT7920 (RS30), runs from chip RAM only
; ---- stage A: driver init + HCI handlers, no radio ----
.equ MAGIC,0x43534231
; entry used by the HCI hook once: a0..a5 must survive
init:
PUSH25 s4,0x8
li s0,D
LWI a0,[s0 + 0x0]
li a1,MAGIC
BEQ a0,a1,@init_ok
MOV55 a0,s0
MOVI a1,0x0
MOVI a2,0x7e0
call 0x82af4e
call 0x8413a4
call 0x836df8
MOVI a0,0x1c
li a1,0x009470f2
call 0x8360ce
; an earlier record that the firmware still counts as ours?
LWI a0,[s0 + 0x7f0]
LWI a1,[s0 + 0x7f4]
XOR a1,a1,a0
li a2,0x5a5a1234
BNE a1,a2,@in_new
LWI a1,[a0 + -0x4]
MOVI a2,0x1
BNE a1,a2,@in_new
LWI a1,[a0 + 0x0]
MOVI a2,0x10
BNE a1,a2,@in_new
LBI a1,[a0 + 0x2e1]
li a2,0x02011b54
LWI a2,[a2 + 0x0]
SLLI a1,a1,0x2
ADD a2,a2,a1
LWI a2,[a2 + 0x0]
BEQ a2,a0,@in_have
in_new:
call 0x841714
BEQZ a0,@init_fail
in_have:
SWI a0,[s0 + 0x4]
SWI a0,[s0 + 0x7f0]
li a1,0x5a5a1234
XOR a1,a1,a0
SWI a1,[s0 + 0x7f4]
LBI a1,[a0 + 0x2e1]
SWI a1,[s0 + 0x8]
MOV55 a0,a1
call 0x8351e0
SWI a0,[s0 + 0xc]
MOVI a0,0x1
call 0x834f9c
SWI a0,[s0 + 0x2c]
LWI a0,[s0 + 0x8]
MOVI a1,0x1
call 0x836be6
JAL @train_init
MOVI a1,0x1
SWI a1,[s0 + 0x44]
; how early to ask for the radio, slots: a BLE scan window holds it for up to 48
MOVI a1,0x32
SWI a1,[s0 + 0x70]
; trace off by default (write 0 to D+0x100 to record)
MOVI a1,0x50
SWI a1,[s0 + 0x100]
li a1,MAGIC
SWI a1,[s0 + 0x0]
init_ok:
MOVI a0,0x0
POP25 s4,0x8
init_fail:
MOVI a0,0x9
POP25 s4,0x8

; status = h_lt(params, opcode) : 0c74 / 0c75 / 0c76
h_lt:
PUSH25 s4,0x8
MOV55 s0,a0
MOV55 s1,a1
li s4,D
MOVI a1,0xc74
BEQ s1,a1,@h74
MOVI a1,0xc76
BEQ s1,a1,@h76
; 0c75 delete: nothing to undo yet
MOVI a0,0x0
POP25 s4,0x8
h74:
LBI a0,[s0 + 0x0]
ADDI a1,a0,-0x1
SLTI ta,a1,0x7
BEQZ ta,@bad
JAL @init
POP25 s4,0x8
h76:
LWI a0,[s4 + 0x0]
li a1,MAGIC
BNE a0,a1,@noinit
LBI a0,[s0 + 0x0]
MOVI a1,0x1
BNE a0,a1,@bad
LBI a1,[s0 + 0x2]
LBI a2,[s0 + 0x1]
ADDI a0,s0,0x3
call 0x836d6a
LWI a1,[s4 + 0x20]
ADDI a1,a1,0x1
SWI a1,[s4 + 0x20]
POP25 s4,0x8
bad:
MOVI a0,0x12
POP25 s4,0x8
noinit:
MOVI a0,0xc
POP25 s4,0x8

; ---- sync train ----
.equ STP,0x0040212c
.equ WHITE,0x0200ff20
train_init:
PUSH25 s4,0x8
li s0,D
li a0,0x0201107c
MOVI a1,0x0
SBI a1,[a0 + 0x0]
MOVI a1,0x18
SBI a1,[a0 + 0x1]
MOVI a1,0x4e
SBI a1,[a0 + 0x2]
; full 79 channel map for the packet
li a0,0x00858058
call 0x836fe2
li s1,STP
li a0,0x02011578
SWI s1,[a0 + 0x0]
MOV55 a0,s1
MOVI a1,0x0
MOVI a2,0x1c
call 0x82af4e
ADDI a0,s1,0x12
li a1,0x0200ff18
MOVI a2,0x6
call 0x82af18
MOVI a0,0x1
SBI a0,[s1 + 0x1a]
; descriptor: pointer, type DM3, LLID 2, length 28
SWI s1,[s0 + 0x58]
MOVI a0,0x0
SWI a0,[s0 + 0x5c]
MOVI a0,0xa
SBI a0,[s0 + 0x60]
MOVI a0,0x2
SBI a0,[s0 + 0x61]
MOVI a0,0x0
SBI a0,[s0 + 0x62]
LWI a0,[s0 + 0x8]
SBI a0,[s0 + 0x63]
MOVI a0,0x1c
SHI a0,[s0 + 0x64]
POP25 s4,0x8

; restore(): link back to its normal state
restore:
li a2,D
LWI a1,[a2 + 0x48]
BEQZ a1,@rs1
LWI a0,[a2 + 0xc]
SWI a1,[a0 + 0x1c]
MOVI a1,0x0
SWI a1,[a2 + 0x48]
rs1:
LWI a0,[a2 + 0xc]
LWI a0,[a0 + 0x44]
MOVI a1,0x1
SBI a1,[a0 + 0x195]
li a0,WHITE
SWI a1,[a0 + 0x0]
RET5 lp

; h_train(on): 0443 -> status
h_train:
li a2,D
LWI a1,[a2 + 0x3c]
BEQZ a1,@ht_no
SWI a0,[a2 + 0x50]
MOVI a0,0x0
RET5 lp
ht_no:
MOVI a0,0xc
RET5 lp

; ---- stage B: scheduler task ----
.equ O,D+0x80
.equ TR,D+0x100

; tr(tag,val): linear trace, stops when full
tr:
li a2,TR
LWI a3,[a2 + 0x0]
SLTI ta,a3,0x50
BEQZ ta,@tr_end
ADDI a4,a3,0x1
SWI a4,[a2 + 0x0]
SLLI a3,a3,0x4
ADD a3,a3,a2
SLLI a0,a0,0x18
li a4,0x02015df8
LWI a4,[a4 + 0x0]
SLLI a4,a4,0x8
SRLI a4,a4,0x8
OR a0,a0,a4
SWI a0,[a3 + 0x10]
li a4,0x81002000
LWI a5,[a4 + 0x38]
SWI a5,[a3 + 0x14]
LWI a5,[a4 + 0x3c]
SWI a5,[a3 + 0x18]
SWI a1,[a3 + 0x1c]
tr_end:
RET5 lp

; radio registers -> D+0x680
snap:
li a0,0x81000000
li a1,D+0x680
MOVI a2,0x10
snap1:
LWI a3,[a0 + 0x0]
SWI a3,[a1 + 0x0]
ADDI a0,a0,0x4
ADDI a1,a1,0x4
ADDI a2,a2,-0x1
BNEZ a2,@snap1
li a0,0x81000100
MOVI a2,0x4
snap2:
LWI a3,[a0 + 0x0]
SWI a3,[a1 + 0x0]
ADDI a0,a0,0x4
ADDI a1,a1,0x4
ADDI a2,a2,-0x1
BNEZ a2,@snap2
RET5 lp

obj_init:
PUSH25 s4,0x8
li s0,O
MOV55 a0,s0
MOVI a1,0x0
MOVI a2,0x48
call 0x82af4e
MOV55 a0,s0
call 0x82aff6
ADDI a0,s0,0x8
call 0x82aff6
li a0,0x02013af4
SWI a0,[s0 + 0x10]
MOVI a0,0x2
SWI a0,[s0 + 0x14]
li a0,@cb_yield
SWI a0,[s0 + 0x18]
li a0,@cb_start
SWI a0,[s0 + 0x1c]
li a0,@cb_slot
SWI a0,[s0 + 0x20]
MOVI a0,-0x1
SWI a0,[s0 + 0x30]
MOVI a0,0x28
SBI a0,[s0 + 0x40]
MOVI a0,0x8
SBI a0,[s0 + 0x41]
MOVI a0,0x32
SBI a0,[s0 + 0x44]
POP25 s4,0x8

; cb_yield(reason): 0 keep, else let go and try again later
cb_yield:
PUSH25 s4,0x8
MOV55 s0,a0
MOV55 a1,a0
MOVI a0,0x18
JAL @tr
SLTI ta,s0,0x2
BNEZ ta,@y0
; pressed hard: stay until the packets are out, but never longer than 0x28 such requests
li a1,D
LWI a0,[a1 + 0x78]
ADDI a0,a0,0x1
SWI a0,[a1 + 0x78]
SLTI ta,a0,0x28
BNEZ ta,@y0
JAL @restore
li a1,D
LWI a0,[a1 + 0x4c]
ADDI a0,a0,0x1
SWI a0,[a1 + 0x4c]
MOVI a0,0x1
SWI a0,[a1 + 0x10]
MOVI a0,0x3
POP25 s4,0x8
y0:
MOVI a0,0x0
POP25 s4,0x8

; cb_start(id): may we begin now?
cb_start:
PUSH25 s4,0x8
li s0,D
LWI a1,[s0 + 0x10]
MOVI a0,0x1c
JAL @tr
LWI a0,[s0 + 0x28]
ADDI a0,a0,0x1
SWI a0,[s0 + 0x28]
LWI a0,[s0 + 0x10]
XORI a0,a0,0x1
SLTI a0,a0,0x1
POP25 s4,0x8

; cb_slot(event): one call per slot
cb_slot:
PUSH25 s4,0x8
li s0,D
li s1,O
MOV55 s3,a0
SLLI a1,a0,0x10
LWI a0,[s0 + 0x10]
OR a1,a1,a0
MOVI a0,0x20
JAL @tr
LWI a0,[s0 + 0x38]
ADDI a0,a0,0x1
SWI a0,[s0 + 0x38]
LWI a0,[s0 + 0x10]
MOVI a1,0x3
BEQ a0,a1,@sl_done
MOVI a1,0x4
BEQ a0,a1,@sl_train
MOVI a1,0x1
BNE a0,a1,@sl_wait
MOV55 a0,s1
LWI a1,[s0 + 0xc]
call 0x93880c
MOVI a0,0x2
call 0x93890e
MOVI a0,0x2
SWI a0,[s0 + 0x10]
sl_wait:
MOVI a0,0x0
call 0x82d6dc
ADDI a0,a0,0x4
SRLI a0,a0,0x2
SLLI a0,a0,0x2
LWI a1,[s0 + 0x14]
SUB a1,a1,a0
SLLI a1,a1,0x4
SRAI a1,a1,0x4
BEQZ a1,@sl_tx
BLTZ a1,@sl_miss
MOVI a0,0x2
POP25 s4,0x8
sl_miss:
; already sent for this instant: not a miss
LWI a0,[s0 + 0x74]
BNEZ a0,@sl_end
LWI a0,[s0 + 0x34]
ADDI a0,a0,0x1
SWI a0,[s0 + 0x34]
MOVI a0,0x34
JAL @tr
J @sl_end
sl_tx:
LWI a0,[s0 + 0x44]
BEQZ a0,@sl_dry
LWI a0,[s0 + 0xc]
call 0x938270
; pick up fresh data: swap the two ROM buffers when a new one is pending
li a2,0x02011548
LBI a3,[a2 + 0x26]
BEQZ a3,@sl_noswap
LWI a4,[a2 + 0x8]
LWI a5,[a2 + 0xc]
SWI a5,[a2 + 0x8]
SWI a4,[a2 + 0xc]
MOVI a3,0x0
SBI a3,[a2 + 0x26]
sl_noswap:
LWI a4,[a2 + 0x8]
LWI a1,[s0 + 0x8]
SBI a1,[a4 + 0xb]
LWI a0,[s0 + 0xc]
LWI a5,[a0 + 0x1c]
SWI a5,[s0 + 0x48]
SWI a4,[a0 + 0x1c]
LBI a2,[a4 + 0x8]
MOVI a1,0x2
call 0x92bcaa
li a1,0x0201108c
LWI a1,[a1 + 0x0]
MOVI a0,0x43
JAL @tr
sl_dry:
LWI a0,[s0 + 0x30]
ADDI a0,a0,0x1
SWI a0,[s0 + 0x30]
MOVI a0,0x1
SWI a0,[s0 + 0x74]
MOVI a0,0x3
SWI a0,[s0 + 0x10]
LWI a1,[s0 + 0x14]
MOVI a0,0x30
JAL @tr
MOVI a0,0x2
POP25 s4,0x8
sl_done:
LWI a0,[s0 + 0x44]
BEQZ a0,@sl_end
JAL @restore
LWI a0,[s0 + 0x50]
BEQZ a0,@sl_end
MOVI a0,0x0
SWI a0,[s0 + 0x54]
sl_train:
LWI s3,[s0 + 0x54]
LWI a0,[s0 + 0x44]
BEQZ a0,@sl_end
LWI a0,[s0 + 0x50]
BEQZ a0,@sl_tr_end
SLTI ta,s3,0x3
BEQZ ta,@sl_tr_end
li a0,STP
call 0x836512
li a0,STP
LWI a1,[s0 + 0x18]
SBI a1,[a0 + 0x18]
SRLI a1,a1,0x8
SBI a1,[a0 + 0x19]
LWI a0,[s0 + 0xc]
call 0x938270
LWI a0,[s0 + 0xc]
LWI a1,[a0 + 0x44]
MOVI a2,0x0
SBI a2,[a1 + 0x195]
li a1,WHITE
SWI a2,[a1 + 0x0]
LWI a1,[s0 + 0x48]
BNEZ a1,@sl_tr1
LWI a1,[a0 + 0x1c]
SWI a1,[s0 + 0x48]
sl_tr1:
ADDI a1,s0,0x58
SWI a1,[a0 + 0x1c]
MOVI a1,0x2
MOVI a2,0xa
call 0x92bcaa
MOV55 a0,s3
call 0x830724
ADDI a0,s3,0x1
SWI a0,[s0 + 0x54]
LWI a0,[s0 + 0x40]
ADDI a0,a0,0x1
SWI a0,[s0 + 0x40]
li a1,0x0201108c
LWI a1,[a1 + 0x0]
MOVI a0,0x53
JAL @tr
MOVI a0,0x4
SWI a0,[s0 + 0x10]
MOVI a0,0x2
POP25 s4,0x8
sl_tr_end:
JAL @snap
JAL @restore
sl_end:
MOV55 a0,s1
MOVI a1,0x0
call 0x93870c
MOVI a0,0x0
SWI a0,[s0 + 0x10]
POP25 s4,0x8

; tmr(arg): some slots ahead of every CSB instant
tmr:
PUSH25 s4,0x8
li s0,D
LWI a1,[s0 + 0x10]
MOVI a0,0x54
JAL @tr
LWI a0,[s0 + 0x24]
ADDI a0,a0,0x1
SWI a0,[s0 + 0x24]
LWI a0,[s0 + 0x3c]
BEQZ a0,@tm_end
MOVI a0,0x0
call 0x82d6dc
MOV55 s1,a0
LWI s3,[s0 + 0x14]
LWI s2,[s0 + 0x18]
SLLI s2,s2,0x1
; next instant that is still at least 8 ticks away
tm_adv:
SUB a1,s3,s1
SLLI a1,a1,0x4
SRAI a1,a1,0x4
SLTSI ta,a1,0x8
BEQZ ta,@tm_ok
ADD s3,s3,s2
SLLI s3,s3,0x4
SRLI s3,s3,0x4
J @tm_adv
tm_ok:
SWI s3,[s0 + 0x14]
SRLI a0,s3,0x0
li a1,0x02011548
SWI a0,[a1 + 0x0]
; again D+0x70 slots before the one after
ADD a1,s3,s2
SUB a1,a1,s1
SLLI a1,a1,0x4
SRLI a1,a1,0x5
LWI a2,[s0 + 0x70]
SUB a1,a1,a2
ADDI a0,s0,0x1c
call 0x82ac26
LWI a0,[s0 + 0x10]
BNEZ a0,@tm_end
SWI a0,[s0 + 0x74]
SWI a0,[s0 + 0x78]
MOVI a0,0x1
SWI a0,[s0 + 0x10]
li a0,O
MOVI a1,0x1
call 0x93870c
tm_end:
POP25 s4,0x8

; csb_start(interval slots)
csb_start:
PUSH25 s4,0x8
li s0,D
SWI a0,[s0 + 0x18]
LWI a0,[s0 + 0x3c]
BNEZ a0,@cs_end
LWI a0,[s0 + 0x8]
MOVI a1,0x1
MOVI a2,0x8
LWI a3,[s0 + 0x18]
li a4,0xfffe
MOVI a5,0x1
call 0x836e38
SWI a0,[s0 + 0x4c]
JAL @obj_init
li a0,0x020132b4
li a1,0x10101060
SWI a1,[a0 + 0x0]
li a1,0x101040fe
SWI a1,[a0 + 0x4]
li a1,0x10101010
SWI a1,[a0 + 0xc]
li a1,0x10102828
SWI a1,[a0 + 0x10]
MOVI a0,0x0
call 0x82d6dc
ADDI a0,a0,0x40
SRLI a0,a0,0x2
SLLI a0,a0,0x2
SLLI a0,a0,0x4
SRLI a0,a0,0x4
SWI a0,[s0 + 0x14]
MOVI a0,0x0
SWI a0,[s0 + 0x10]
MOVI a0,0x1
SWI a0,[s0 + 0x3c]
MOVI a0,0x10
li a1,@tmr
MOVI a2,0x0
MOVI a3,0x0
MOVI a4,0x1
call 0x82ab24
SBI a0,[s0 + 0x1c]
cs_end:
MOVI a0,0x0
POP25 s4,0x8

csb_stop:
PUSH25 s4,0x8
li s0,D
MOVI a0,0x0
SWI a0,[s0 + 0x50]
LWI a0,[s0 + 0x3c]
BEQZ a0,@cp_end
MOVI a0,0x0
SWI a0,[s0 + 0x3c]
ADDI a0,s0,0x1c
call 0x82abde
li a0,0x020132b4
li a1,0x10301060
SWI a1,[a0 + 0x0]
li a1,0x103040fe
SWI a1,[a0 + 0x4]
li a1,0x10301030
SWI a1,[a0 + 0xc]
li a1,0x10101414
SWI a1,[a0 + 0x10]
LWI a0,[s0 + 0x10]
BEQZ a0,@cp_noobj
li a0,O
MOVI a1,0x0
call 0x93870c
JAL @restore
MOVI a0,0x0
SWI a0,[s0 + 0x10]
cp_noobj:
LWI a0,[s0 + 0x8]
MOVI a1,0x0
MOVI a2,0x0
MOVI a3,0x0
MOVI a4,0x0
MOVI a5,0x0
call 0x836e38
cp_end:
MOVI a0,0x0
POP25 s4,0x8

; h_csb(resp, params) : 0441
h_csb:
PUSH25 s4,0x8
MOV55 s0,a0
ADDI s1,a1,0x3
li s4,D
LBI a2,[s1 + 0x1]
SBI a2,[s0 + 0x35]
LWI a0,[s4 + 0x0]
li a1,MAGIC
MOVI a2,0xc
BNE a0,a1,@hc_end
LBI a0,[s1 + 0x0]
BEQZ a0,@hc_off
LBI a0,[s1 + 0x5]
LBI a1,[s1 + 0x6]
SLLI a1,a1,0x8
OR a0,a0,a1
LBI a2,[s1 + 0x7]
LBI a1,[s1 + 0x8]
SLLI a1,a1,0x8
OR a1,a1,a2
ADD a0,a0,a1
SRLI a0,a0,0x2
SLLI a0,a0,0x1
SHI a0,[s0 + 0x2c]
JAL @csb_start
MOV55 a2,a0
J @hc_end
hc_off:
JAL @csb_stop
MOV55 a2,a0
hc_end:
SWI a2,[s0 + 0x30]
POP25 s4,0x8

; hook_run: stays in the HCI hook; before an HCI reset the broadcast is taken down cleanly
hook_run:
BEQZ a2,@hr_go
MOVI ta,0x1
BNE a0,ta,@hr_go
LBI ta,[a2 + 0x0]
XORI ta,ta,0x3
BNEZ ta,@hr_go
LBI ta,[a2 + 0x1]
XORI ta,ta,0xc
BNEZ ta,@hr_go
ADDI sp,sp,-0x20
SWI a0,[sp + 0x0]
SWI a1,[sp + 0x4]
SWI a2,[sp + 0x8]
SWI a3,[sp + 0xc]
SWI a4,[sp + 0x10]
SWI a5,[sp + 0x14]
SWI lp,[sp + 0x18]
li a0,D
LWI a0,[a0 + 0x0]
li a1,MAGIC
BNE a0,a1,@hr_back
JAL @csb_stop
li a0,D
MOVI a1,0x0
SWI a1,[a0 + 0x0]
LWI a1,[a0 + 0x7f8]
ADDI a1,a1,0x1
SWI a1,[a0 + 0x7f8]
hr_back:
LWI a0,[sp + 0x0]
LWI a1,[sp + 0x4]
LWI a2,[sp + 0x8]
LWI a3,[sp + 0xc]
LWI a4,[sp + 0x10]
LWI a5,[sp + 0x14]
LWI lp,[sp + 0x18]
ADDI sp,sp,0x20
hr_go:
li ta,0x008121b2
JR ta
