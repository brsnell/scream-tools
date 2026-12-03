# PathPlannerLib

Last checked: 2026-12-03 · Covers seasons up to: 2026

PathPlannerLib 2025 reads the robot's mass, inertia and module setup from the GUI settings
(`RobotConfig.fromGUISettings()`) and configures every drivetrain with `AutoBuilder.configure(...)`.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `call configureHolonomic` | com.pathplanner | — | 2025 | `AutoBuilder.configure(..., new PPHolonomicDriveController(...), RobotConfig.fromGUISettings(), ...)` |
| `type HolonomicPathFollowerConfig` | com.pathplanner | — | 2025 | `PPHolonomicDriveController` and `RobotConfig` |

## Sources

Checked 2026-12-03 against the PathPlannerLib source: `AutoBuilder.configureHolonomic` and
`HolonomicPathFollowerConfig` exist at tags `v2024.1.5` and `2024.1.7` and are gone at `v2025.1.1`
(the first 2025 release), which has `AutoBuilder.configure(...)`. The current
[getting started](https://pathplanner.dev/pplib-getting-started.html) docs use
`AutoBuilder.configure` with `PPHolonomicDriveController` and `RobotConfig.fromGUISettings()`.
