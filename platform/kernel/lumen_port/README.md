# lumen_port: the Lumen kernel hub (GPL-2.0)

The one Lumen kernel module per stock kernel profile that may hook a vendor driver path (picture and HDR curves,
audio, HDMI RX / EDID, CEC, display modes). Feature kernel modules (Lumen HDR and the next ones) never touch a vendor
driver: they register a handler for a named STAGE and the hub runs every stage as a CHAIN. Rules: one hub per
kernel build, every stage a chain ordered by declared priority then install order, pass-through allowed, never a
refusal because another module holds a stage; modules go into the running STOCK kernel, never an own kernel or a boot
write.

| file | what |
|---|---|
| `lumen_port.h` | the API v1 clients build against: stages, value kinds, the handler, `lumen_port_v1_register / unregister / stage_kind` |
| `lumen_port_core.c/.h` | registry and chain, no vendor code; builds in the kernel and on a host (`LP_HOST`) |
| `lumen_port_main.c` | module glue: the exports (namespace `LUMEN_PORT` on 5.x), `/sys/kernel/lumen_port/{api,stages,install_order,selftest,selftest_result}` |
| `lp_bind_none.c` | the bindings of a hub without a vendor binding (only the selftest stages) |
| `lp_os.h` | the few primitives the core needs, kernel or host |
| `test/run.sh`, `test/host_chain.c` | host test of the registry and chain (suite `lumen_port`) |
| `test/mutate.sh` | mutation check of the core: every rule removed once, the host test must turn red (CI mutator `lumen_port`) |
| `test/gate.sh` | `tools/kt/kt kmod gate`: the prebuilt hubs against their gate records (suite `lumen_port_gate`) |

## Chain, order, versions
- Value 0 of a stage is the stock value (what the vendor path does without Lumen); handler k gets value k-1 and returns
  `LUMEN_PORT_PASS` (its input goes on) or `LUMEN_PORT_SET` (its output buffer, pre-filled with a copy of the input).
  A fault (negative return, a value of the wrong size or kind, another buffer) counts as PASS; 3 in a row and the
  handler is skipped until it registers again. When every handler passes, or the result equals stock, the binding
  leaves the vendor path untouched.
- Order: `priority` ascending, then the install order Core writes (`install_order`: `module=N` before the clients
  load; modules without a number after those with one), then registration.
- The API major is in every symbol name (`lumen_port_v1_*`): a client of another major is refused by insmod before
  any of its code runs; the symbols carry MODVERSIONS CRCs; within a major the hub refuses a newer minor (`-EPROTO`).
- A call pins the client module (a module being unloaded is skipped); `unregister` returns only when no call of the
  handler runs or can start; the kernel keeps the hub while any client imports it.

## Builds, gate, where it ships
The hub of each profile is built from this folder (plus the profile's bindings) by
`vendors/<vendor>/kernel/lumen_port/build.sh` and kept as `prebuilt/lumen_port_<profile>.ko` with a gate record
(`README.md` there). The image installs its profile's file as `/system/etc/lumen/lumen_port_<profile>.ko` and names it
in the `hub` row of `kprofiles.tsv`; Lumen Core's capability `kmod` loads it (through the root loader
`platform/image/lumen_kmod.sh`) before the first client that needs it, never otherwise. Any edit of a source file here
turns the gate red until every profile's hub is rebuilt and recorded again.

GPL-2.0 (`LICENSE`), published with its build recipe: the kernel work folder `platform/kernel/tools/README.md`, the
per-profile builds `vendors/<vendor>/kernel/lumen_port/README.md`.
