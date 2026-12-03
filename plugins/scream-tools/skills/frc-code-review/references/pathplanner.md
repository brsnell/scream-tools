# PathPlannerLib

Last checked: 2026-12-03 · Covers seasons up to: 2026

PathPlannerLib 2025 reads the robot's mass, inertia and module setup from the GUI settings
(`RobotConfig.fromGUISettings()`) and configures every drivetrain with `AutoBuilder.configure(...)`.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `call configureHolonomic` | com.pathplanner | — | 2025 | `AutoBuilder.configure(..., new PPHolonomicDriveController(...), RobotConfig.fromGUISettings(), ...)` |
| `type HolonomicPathFollowerConfig` | com.pathplanner | — | 2025 | `PPHolonomicDriveController` and `RobotConfig` |
