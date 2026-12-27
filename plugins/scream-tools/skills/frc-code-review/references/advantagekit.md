# AdvantageKit

Last checked: 2026-12-22 · Covers seasons up to: 2026

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `type LoggedDashboardNumber` | org.littletonrobotics | 2025 | 2026 | `LoggedNetworkNumber` |
| `type LoggedDashboardBoolean` | org.littletonrobotics | 2025 | 2026 | `LoggedNetworkBoolean` |
| `type LoggedDashboardString` | org.littletonrobotics | 2025 | 2026 | `LoggedNetworkString` |
| `type LoggedDashboardChooser` | org.littletonrobotics | — | 2027 | `LoggedNetworkChooser` |

## Sources

Checked 2026-12-22 against the AdvantageKit source and
[release notes](https://github.com/Mechanical-Advantage/AdvantageKit/releases): `LoggedDashboardNumber`
and the other `LoggedDashboard...` classes are marked `@Deprecated` (now subclasses of
`LoggedNetwork...`) from `v4.0.0`, the 2025 release; `v26.0.0-beta-1` "Removed 2025 deprecated
features (Logger.getRealTimestamp and duplicate LoggedDashboard classes)".
- 2027 (alpha): the [2027 changelog](https://github.com/wpilibsuite/SystemcoreTesting/blob/main/AdvantageKit.md),
  "Replaced `LoggedDashboardChooser` with `LoggedNetworkChooser`" (`v27.0.0-alpha-5`), confirmed in the
  source at `v27.0.0-alpha-7`.

## Not known yet for 2027

- The newest 2027 release, `v27.0.0-alpha-7` (2026-10-23), targets WPILib alpha 7. As of 2026-12-22
  WPILib's [compatibility table](https://github.com/wpilibsuite/SystemcoreTesting#third-party-library-compatibility-by-wpilib-version)
  lists none for the WPILib beta. Whether `LoggedRobot` follows WPILib's `Init` to `Start` renames
  on release is therefore unconfirmed.
- Only the skeleton template has been updated for 2027.
