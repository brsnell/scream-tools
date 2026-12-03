# PathPlannerLib

Last checked: 2026-12-03 · Covers seasons up to: 2026

PathPlannerLib 2025 reads the robot's mass, inertia and module setup from the GUI settings
(`RobotConfig.fromGUISettings()`) and configures every drivetrain with `AutoBuilder.configure(...)`.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `call configureHolonomic` | com.pathplanner | — | 2025 | `AutoBuilder.configure(..., new PPHolonomicDriveController(...), RobotConfig.fromGUISettings(), ...)` |
| `type HolonomicPathFollowerConfig` | com.pathplanner | — | 2025 | `PPHolonomicDriveController` and `RobotConfig` |

## Sources

Checked 2026-12-03 against the PathPlannerLib docs:
[2024 build-an-auto](https://pathplanner.dev/pplib-build-an-auto.html) (uses
`AutoBuilder.configureHolonomic` with `HolonomicPathFollowerConfig`) and the current
[getting started](https://pathplanner.dev/pplib-getting-started.html) (uses `AutoBuilder.configure`
with `PPHolonomicDriveController` and `RobotConfig.fromGUISettings()`).

- Not confirmed from release notes: that the old API was removed in 2025 exactly, rather than
  replaced then. The 2025 release notes on GitHub were not reachable in this check.
