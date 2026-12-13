# Dynamic laser for Lumen OS (Store module)

- 2.0 (Lumen OS core-api-1211): runs as a Lumen Store module on Lumen Core: the laser follows the picture under Core's
  limits, the projector's own DBLE is off while it runs.
- 2.1 (Lumen OS dble-1213): the projector's own DBLE is off only while Dynamic laser really works. When it pauses (HDR,
  3D, game mode, Full frame to black, or you turn DBLE on yourself) DBLE comes back at once and works as usual; it goes
  off again when Dynamic laser resumes. Before, simply having the module installed could keep DBLE off. While it runs,
  ClipGuard leaves DBLE alone instead of fighting over it.
