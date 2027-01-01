# The program for the MT7920

The MediaTek MT7920 is the Bluetooth chip of some projectors. Its firmware MT7920_2034 20240902122656 knows the commands of the Connectionless Peripheral Broadcast, which 3D glasses listen to, but behind them are stubs: the
part that sends has been left out. These two files are that part. They are ours, and only the addresses in them are those of the firmware.

`csb.s` is the program, `ld.s` the loader that runs once before it. Their words are in `assets/lumen_rf3d/mt7920_2034_20240902.txt`, and `Mt7920` writes them into the memory of the chip. Nothing goes into its flash: the next
start of the chip has the stock firmware again. Until then the program stays. Nothing takes it out, and without the commands of the broadcast it sends nothing.

## What it does

| command | label | what |
|---|---|---|
| 0x0c74, 0x0c75, 0x0c76 | `h_lt` | keeps the address for the broadcast and wakes the program (`init`), says yes to a release of it and does nothing, takes the next message |
| 0x0441 | `h_csb` | starts and ends the broadcast (`csb_start`, `csb_stop`) |
| 0x0443 | `h_train` | the synchronization train, by which glasses find the broadcast. It goes on as long as the broadcast |

* A timer (`tmr`) wakes a task of the firmware's own scheduler 50 slots before each message. That is so early because a search for Bluetooth LE devices keeps the radio for up to 48 slots. The task (`cb_slot`) waits for its moment,
  sends the message as one DM1 packet, and then three packets of the train.
* If others ask for the radio (`cb_yield`), it stays until its packets are out, but not for more than 40 such requests.
* While it broadcasts, the searches for other devices get shorter turns. They have their usual ones back when it ends.
* `hook_run` stands before each command that the chip gets. Before a reset it ends the broadcast.
* Its data are at 0x0202b800: the word 0x43534231 when it is awake, +0x24 the intervals, +0x30 the packets, +0x34 the missed ones, +0x3c whether it broadcasts, +0x40 the packets of the train.

## The words

Each line has a group, an address and a word of 32 bits, as it is read over USB.

| group | what it means |
|---|---|
| `F` | a word of the stock firmware at a place that the program calls or reads, two for each. All of them have to be there before anything is written. They are never written themselves |
| `O` | a word of the stock firmware that has to be there before anything is written. Another one is another firmware, and then nothing is written at all |
| `W` | a word of the program, 0x0097e100 to 0x0097eafc, and of its loader, 0x0097ff00 to 0x0097ffac |
| `S` | a word that switches it on, written in this order when all `W` have read back: the limit of the firmware's heap, which makes room for the data, and three jumps in the place of the stubs, to `h_lt`, `h_csb` and `h_train` |
| `H` | the two values of the hook at 0x02002ba4, through which each command goes: first the loader `hook_once`, which renews the instruction cache, wakes the program and puts in the second one, `hook_run`, which stays |

The hook is written last, and a second later the chip has taken it or still waits for its next command. A chip whose hook leads to another address between 0x0097e000 and 0x0097ffff has an earlier version of the program. That one
is not replaced while it runs: the projector has to be restarted first.

## How the words are made

The processor is an Andes NDS32, little endian for data. Any assembler for it will do, Ghidra has one. Four things in the sources are no instructions of it:

* `.equ NAME,value` is a name for a number. `D` is 0x0202b800. `INIT` and `RUN` in `ld.s` are the addresses of `init` and `hook_run`.
* `li register,value` becomes `MOVI` for a value below 0x80000, else `SETHI` with its upper 20 bits and `ORI` with the lower 12, without the `ORI` if they are zero. An address, `li register,@label`, always gets both.
* `call address` becomes `JAL`.
* `@label` is the address of a label.

1. Assemble `csb.s` at 0x0097e100 and `ld.s` at 0x0097ff00, and fill up each to whole words. Every four bytes, read as little endian, are one line `W`.
2. `S` has 0x02010878 with the address of the data, and at each place of an `O` the jump `J` to the label of its command.
3. `H` has the addresses of `hook_once` and `hook_run`.
4. `F` and `O` are read out of a chip that runs the firmware and has had no program of ours since it started: `F` at each address of the firmware in `csb.s`, and the word behind it.
5. The name of the file is the version of the firmware. `Mt7920Test` knows how many words there are and where, and changes with it.

A new version has to go through a restart of the projector on the trial too, and through a switch of Bluetooth off and on.
