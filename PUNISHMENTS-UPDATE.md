# CWanticheat punishment configuration update

Only Russian (`ru.yml`) and English (`en.yml`) locale files are retained.

- `AutoSwapA` and `GhostHandA` each have their own dedicated punishment group.
- `BaritoneA`, `BaritoneB`, and `BaritoneC` are grouped under the shared `Baritone` punishment group.
- `VoidClipA` has its own punishment group.
- `StrafeA` and `StrafeB` are grouped under `Strafe`.
- `FlyA` (displayed as `Fly-A`) is grouped under `Fly`; `SpeedA` (displayed as `Speed-A`) is grouped under `Speed`.
- The existing movement, combat, inventory, and packet checks remain grouped by their current families.
- Movement check labels are `MoveA` (formerly `Prediction`) and `MoveB` (formerly `GhostGround`). The fall-sync checks are `FallSync-A`, `FallSync-B`, and `FallSync-C` (formerly `NoFall`, `NoFallA`, and `NoFallB`), grouped under `FallSync`; existing config and punishment identifiers are migrated automatically.
- Timer check labels are `Timer-A` through `Timer-E`: `Timer` → `TimerA`, `TickTimer` → `TimerB`, `NegativeTimer` → `TimerC`, `VehicleTimer` (including the legacy typo `VihicleTimer`) → `TimerD`, and `TimerLimit` → `TimerE`. The shared punishment group remains `Timer`; old config and punishment IDs migrate automatically.
- The block-breaking check labels are `BadDig-A`, `BadDig-B`, `BadDig-C`, `PacketNuker-A`, `InvalidDig-A` / `InvalidDig-B`, `SilentBreak-A`, and `FastBreak-A`; old and intermediate punishment identifiers are migrated automatically.
- Alert check names have no hover tooltip: existing `<hover:show_text>` markup is stripped at render time for both local and proxy alert templates, including older user configs.
- `FastBreak-A` cancels the triggering dig packet and rejects repeat digging packets for the same block for one second, without teleporting the player or changing camera rotation.

The build validates the new check classes and adds their default configuration before packaging the Bukkit/Paper plugin. The RU and EN punishment files contain 189 unique checks across 51 groups.

Both locale files include Grim's required `Punishments:` root key. On reload, the runtime migration repairs older CWAC-generated files that contain indented groups but lack that root, while leaving files with unrelated top-level settings untouched.

- Rename `NoSlow` → `NoSlowA`, `NoSlowA` → `NoSlowB`, `NoSlowB` → `NoSlowC`, and `NoSlowC` → `NoSlowD`. Rename `Reach` → `ReachA`, `ReachA` → `ReachB`, and `ReachB` → `ReachC`. Runtime migrations use one-time markers and simultaneous substitutions so overlapping identifiers do not cascade; shared `NoSlow` and `Reach` punishment group names remain unchanged.

- Rename `BackTrack` → `BackTrackA` and `BackTrackA` → `BackTrackB`; retain the shared `BackTrack` punishment group and nest `BackTrackB` inside the new `BackTrackA` config section. Rename `HitBox` → `HitBoxA`, `WallHit` / `HitTrace` → `HitTraceA` (displayed as `HitTrace-A`), `MobRaytrace` → `MobRaytraceA`, and `PacketNukerA` → `BadDigD`. Existing config and punishment identifiers are migrated without cascading the BackTrack chain.

- Rename `TickDesync` (formerly `Post`) → `TickDesyncA` (displayed as `TickDesync-A`).
- Rename `PacketOrderA`–`PacketOrderP` → `PacketFlowA`–`PacketFlowP`, preserving their shared `PacketFlow` punishment group. Existing config and punishment files are migrated automatically.

- Rename `VoidClip` → `VoidClipA`, `BlockReach` → `BlockReachA`, `TransactionOrder` → `PacketPingA`, and `Phase` → `WallClipA`. Rename `AimDuplicateLook` → `AimK` and `AimModulo360` → `AimSnapA` inside the `Aim` group. Existing config and punishment files migrate automatically while preserving settings and commands.

- Removed the exact `BadDig` check and `AuraA`, `AuraB`, `AuraC` from implementation sources and runtime registration. The `BadDigA`–`BadDigD` checks remain. Their config defaults and punishment groups are removed; existing server files are cleaned on reload without appending migration comments.

- Rename `AirStuck` → `AirStuckA`, `AirStuckA` → `AirStuckB`, `AirStuckB` → `AirStuckC`, and `AirStuckC` → `AirStuckD`. Keep the shared `AirStuck` config namespace for the original base check and former `AirStuckC` (now `AirStuckD`) check; migrate old `AirStuckA/B` config sections to `AirStuckB/C`.
- Rename `Baritone` → `BaritoneA`, `BaritoneA` → `BaritoneB`, and `BaritoneB` → `BaritoneC`, keeping all three checks under the shared `Baritone` punishment group. Existing config and punishment IDs migrate simultaneously without cascading.
- Every punishment group uses all four commands at `1:1`: `[alert]`, `[log]`, `[webhook]`, and `[proxy]`. Missing command channels are added during migration.

- Add `SetbackGuard`: for survival/adventure movement, immediately flags and performs a hard setback if accumulated horizontal travel exceeds 0.5 blocks in one server tick or the player rises more than 0.5 blocks above that tick's starting Y. Horizontal travel is accumulated across all position packets and upward movement tracks the highest point in the tick, preventing packet splitting from bypassing the threshold. Preserve server-authorized velocity (knockback, explosions, tridents), supported vanilla step-ups, creative flight, elytra, and vehicle movement.
