# lumen-snapshot

One reading of Android's Virtual A/B update state for every app that judges a stock update before it writes
(`system/core/fs_mgr/libsnapshot`, `snapshot.cpp` and `snapshot.proto`, Android 14 on the XGIMI stock):

- `UpdateState.decode`: the `/metadata/ota/state` file;
- `UpdateState.pending` / `UpdateState.finished`: which states are an update still being finished, and which ones the
  next update would acknowledge and start over (libsnapshot `BeginUpdate`: none and merge-completed);
- the names libsnapshot leaves: the boot indicator and the other files `RemoveAllUpdateState` deletes, the
  device-mapper names of a partition under update, the `-cow` suffix and the `cow` group of its COW partitions.

Users: `apps/live-installer` (`Snapshots`) and `apps/installer` (`core/StockUpdate`), each through its own
`app.layers`. Lumen Installer's probe script keeps the same names; `tools/devices/test/cow_rules_parity.py` checks
them against this module.
