# SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
"""check_hal.py: which check of the calls to the vendor interface an app of a model gets, and with which tables (hal_* in
devices/<model>/model.toml). tools/apps/rules.py asks it for every app before a package is made, and again for the finished classes.

  z9x-callers   apps/check_hal_callers.py <sources>
  play6-hidl    vendors/xgimi/hal/play6-hidl/test/check_play6_hal.py <sources>
  aidl-table    tools/devices/check_aidl_hal.py --app <sources> --codes <hal_codes> [--codes <each of hal_codes_also>] --banned
                <hal_banned> --allowed <the list of this app> [--dex <package>]. Without a list of allowed calls the check stops, and the app
                is refused. hal_codes_also are the tables of the other firmware that is supported, every call has to be the same row
                in each. hal_codes_iface are the tables of interfaces beside the one of the vendor
  none          no app of ours in the image talks to the vendor interface

A model has one such app (hal_app with hal_allowed) or more (each APP:ALLOWED of hal_more). hal_unbanned has the exceptions to the banned calls,
APP:LIST. A list goes to the check of that one app only, never to another app or another model.
"""
import os

def entries(d):
    """[(app, allowed)] of every HAL app of the device: hal_app with hal_allowed, then each APP:ALLOWED of hal_more."""
    out = [(d["hal_app"], d.get("hal_allowed", "none"))]
    for ent in d.get("hal_more", "").split():
        ap, _, al = ent.partition(":")
        out.append((ap, al))
    return out


def unbanned_for(d, app_rel):
    """The hal_unbanned list of app_rel on this device (relative path), or None: never another app's list."""
    for ent in d.get("hal_unbanned", "").split():
        ap, _, ub = ent.partition(":")
        if ap.rstrip("/") == app_rel.rstrip("/"):
            return ub
    return None


def command(root, d, dex=None, app=None, allowed=None, app_rel=None):
    app_rel = app_rel or d["hal_app"]
    app = app or os.path.join(root, d["hal_app"])
    allowed = allowed or d.get("hal_allowed", "none")
    k = d["hal_check"]
    if k == "z9x-callers":
        return [os.path.join(root, "apps/check_hal_callers.py"), os.path.join(app, "src")]
    if k == "play6-hidl":
        return [os.path.join(root, "vendors/xgimi/hal/play6-hidl/test/check_play6_hal.py"), app]
    cmd = [os.path.join(root, "tools/devices/check_aidl_hal.py"), "--app", app,
           "--codes", os.path.join(root, d["hal_codes"]), "--banned", os.path.join(root, d["hal_banned"])]
    for c in d.get("hal_codes_also", []):   # the other supported stock firmware: the same rows in every table
        cmd += ["--codes", os.path.join(root, c)]
    for c in d.get("hal_codes_iface", []):  # interfaces beside the vendor HAL (MediaTek's frame capture): own tables
        cmd += ["--codes-iface", os.path.join(root, c)]
    if allowed != "none":
        cmd += ["--allowed", os.path.join(root, allowed)]
    ub = unbanned_for(d, app_rel)
    if ub:
        cmd += ["--unbanned", os.path.join(root, ub)]
    return cmd + (["--dex", dex] if dex else [])
