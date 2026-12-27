# AdvantageKit

Last checked: 2026-12-27 · Covers seasons up to: 2027

The 2027 rows describe `27.0.0-beta-1` (2026-12-23), the first 2027 beta. Recheck them against the final
2027 release. Some do not apply yet to a project still on a 2027 alpha.

In 2027 AdvantageKit has no dashboard input classes of its own: it logs and replays WPILib's Tunables.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `type LoggedDashboardNumber` | org.littletonrobotics | 2025 | 2026 | `LoggedNetworkNumber` in 2026, or `TunableDouble` (`Tunables`) from 2027 |
| `type LoggedDashboardBoolean` | org.littletonrobotics | 2025 | 2026 | `LoggedNetworkBoolean` in 2026, or `TunableBoolean` (`Tunables`) from 2027 |
| `type LoggedDashboardString` | org.littletonrobotics | 2025 | 2026 | `LoggedNetworkString` in 2026, or a WPILib tunable (`Tunables`) from 2027 |
| `type LoggedDashboardChooser` | org.littletonrobotics | — | 2027 | WPILib's `Selectable`, published with `Tunables.publish(...)` |
| `type LoggedNetworkChooser` | org.littletonrobotics | — | 2027 | WPILib's `Selectable`, published with `Tunables.publish(...)` (this class existed only in the 2027 alphas) |
| `type LoggedNetworkNumber` | org.littletonrobotics | — | 2027 | WPILib's `TunableDouble`, from `Tunables.addDouble(...)` |
| `type LoggedNetworkBoolean` | org.littletonrobotics | — | 2027 | WPILib's `TunableBoolean` |
| `type LoggedNetworkString` | org.littletonrobotics | — | 2027 | a WPILib tunable (`Tunables`) |
| `call registerURCL` | org.littletonrobotics | — | 2027 | nothing: AdvantageKit's vendor log capture replaces it |
| `call registerDashboardInput` | org.littletonrobotics | — | 2027 | nothing: WPILib's Tunables are logged automatically |

## Sources

Checked 2026-12-22 against the AdvantageKit source and
[release notes](https://github.com/Mechanical-Advantage/AdvantageKit/releases): `LoggedDashboardNumber`
and the other `LoggedDashboard...` classes are marked `@Deprecated` (now subclasses of
`LoggedNetwork...`) from `v4.0.0`, the 2025 release; `v26.0.0-beta-1` "Removed 2025 deprecated
features (Logger.getRealTimestamp and duplicate LoggedDashboard classes)".
- 2027 (beta): checked 2026-12-27 against the source at
  [`v27.0.0-beta-1`](https://github.com/Mechanical-Advantage/AdvantageKit/tree/v27.0.0-beta-1) and its
  [migration guide](https://github.com/Mechanical-Advantage/AdvantageKit/blob/v27.0.0-beta-1/docs/docs/whats-new/migration-guide.md):
  "`LoggedDashboardChooser`, `LoggedNetworkNumber`, `LoggedNetworkBoolean`, `LoggedNetworkString`"
  are "Removed; use WPILib's built-in Tunables API". The alphas' `LoggedNetworkChooser` is gone too.
- `LoggedRobot` follows WPILib's `Init` to `Start` renames, so the `override` rows in
  `references/wpilib.md` apply to it.

## 2027 changes the scan cannot find

Look for these when reviewing a 2027 project.

- **`Logger.getTimestamp()`** (microseconds) is now `Logger.getTimestampNanos()` (nanoseconds). Re-check
  any math on the value.
- **`Logger.recordOutput(key, measure)`** is now `Logger.recordOutputMeasure(key, measure)`.
- **Power distribution** is no longer logged by default, and `LoggedPowerDistribution` is not public.
  Call `Logger.enablePowerDistributionLogging(new PowerDistribution(...))`.
- **`new WPILOGWriter(path, openBehavior)`** is now
  `new WPILOGWriter(path).withAdvantageScopeOpenBehavior(openBehavior)`. Logs are compressed
  (`.wpilogxz`) by default.
- **Log keys** changed: dashboard inputs are under `TunableInputs`, not `NetworkInputs`, and many
  `DriverStation` and `SystemStats` keys moved. Check saved AdvantageScope layouts and scripts.

## Not known yet for 2027

- When the final 2027 release comes, and whether it changes anything from the beta.
