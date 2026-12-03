# AdvantageKit

Last checked: 2026-12-03 · Covers seasons up to: 2026

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `type LoggedDashboardNumber` | org.littletonrobotics | 2025 | 2026 | `LoggedNetworkNumber` |
| `type LoggedDashboardBoolean` | org.littletonrobotics | 2025 | 2026 | `LoggedNetworkBoolean` |
| `type LoggedDashboardString` | org.littletonrobotics | 2025 | 2026 | `LoggedNetworkString` |

## Sources

Checked 2026-12-03 against the AdvantageKit source and
[release notes](https://github.com/Mechanical-Advantage/AdvantageKit/releases): `LoggedDashboardNumber`
and the other `LoggedDashboard...` classes are marked `@Deprecated` (now subclasses of
`LoggedNetwork...`) from `v4.0.0`, the 2025 release; `v26.0.0-beta-1` "Removed 2025 deprecated
features (Logger.getRealTimestamp and duplicate LoggedDashboard classes)".
