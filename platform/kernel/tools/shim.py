#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0
# shim.py SRC STOCKCFG: add Kconfig that selects every =y stock option that ACK defines but olddefconfig would drop
import os,re,sys
src,cfg=sys.argv[1],sys.argv[2]
defined=set()
for root,ds,fs in os.walk(src):
    if "/.git" in root: continue
    for f in fs:
        if f.startswith("Kconfig"):
            for l in open(os.path.join(root,f),errors="replace"):
                m=re.match(r"^\s*(?:menu)?config\s+(\w+)\s*$",l)
                if m: defined.add(m.group(1))
ys=[]
for l in open(cfg):
    m=re.match(r"^CONFIG_(\w+)=y$",l)
    if m and m.group(1) in defined and m.group(1) not in ("LUMEN_STOCK_SELECTS",): ys.append(m.group(1))
skip=set(sys.argv[3].split(",")) if len(sys.argv)>3 else set()
open(os.path.join(src,"Kconfig.lumenshim"),"w").write("config LUMEN_STOCK_SELECTS\n\tdef_bool y\n"+"".join("\tselect %s\n"%s for s in ys if s not in skip))
k=open(os.path.join(src,"Kconfig")).read()
if "Kconfig.lumenshim" not in k: open(os.path.join(src,"Kconfig"),"a").write("\nsource \"Kconfig.lumenshim\"\n")
print("shim selects",len(ys))
