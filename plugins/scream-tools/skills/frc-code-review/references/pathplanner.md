# PathPlannerLib

Last checked: 2026-12-22 · Covers seasons up to: 2026

PathPlannerLib 2025 reads the robot's mass, inertia and module setup from the GUI settings
(`RobotConfig.fromGUISettings()`) and configures every drivetrain with `AutoBuilder.configure(...)`.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `call configureHolonomic` | com.pathplanner | — | 2025 | `AutoBuilder.configure(..., new PPHolonomicDriveController(...), RobotConfig.fromGUISettings(), ...)` |
| `type HolonomicPathFollowerConfig` | com.pathplanner | — | 2025 | `PPHolonomicDriveController` and `RobotConfig` |

## Sources

Checked 2026-12-22 against the PathPlannerLib source: `AutoBuilder.configureHolonomic` and
`HolonomicPathFollowerConfig` exist at tags `v2024.1.5` and `2024.1.7` and are gone at `v2025.1.1`
(the first 2025 release), which has `AutoBuilder.configure(...)`. The current
[getting started](https://pathplanner.dev/pplib-getting-started.html) docs use
`AutoBuilder.configure` with `PPHolonomicDriveController` and `RobotConfig.fromGUISettings()`.

## Not known yet for 2027

- 2027 work is an alpha on the [`2027` branch](https://github.com/mjansen4857/pathplanner/tree/2027),
  which targets WPILib alpha 7. There is no tagged 2027 release or changelog, and as of 2026-12-22
  WPILib's [compatibility table](https://github.com/wpilibsuite/SystemcoreTesting#third-party-library-compatibility-by-wpilib-version)
  lists none for the WPILib beta.
- Comparing that branch with `v2026.1.2` shows no public method removed from PathPlannerLib, so there
  are no 2027 rows. Types changed with WPILib: `AutoBuilder.buildAutoChooser()` returns a
  `Selectable<Command>`, and speeds are `ChassisVelocities`.
- The branch builds on Commands v2 (`org.wpilib.command2`). Commands v3 support is not announced.
- How existing path files move to WPILib's new center-of-field origin is not published. Check every
  path before running it.
