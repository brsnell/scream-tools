# WPILib

Last checked: 2026-12-22 · Covers seasons up to: 2027

Changes that come up in team code, from WPILib's release notes. The command framework is
Commands v2 (`edu.wpi.first.wpilibj2.command`) through 2026; 2027 moves WPILib to the
`org.wpilib` namespace, renames Commands v2 to `org.wpilib.command2` and adds Commands v3
(`org.wpilib.command3`).

The 2027 rows describe `2027.1-1.0-beta` (2026-12-17), the first 2027 beta. Recheck them against the
kickoff release. Some do not apply yet to a project still on a 2027 alpha.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `import edu.wpi.first.wpilibj.command` | — | 2020 | 2023 | the command-based framework in `edu.wpi.first.wpilibj2.command` |
| `import edu.wpi.first` | — | — | 2027 | the same class under `org.wpilib` (WPILib moved namespace in 2027) |
| `type CommandBase` | edu.wpi.first.wpilibj2 | 2024 | 2025 | `Command` |
| `type CommandGroupBase` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `Commands.sequence(...)`, `Commands.parallel(...)` |
| `type PerpetualCommand` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `repeatedly()` |
| `call perpetually` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `repeatedly()` |
| `call withInterrupt` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `until(...)` |
| `call whenPressed` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `onTrue(...)` |
| `call whenReleased` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `onFalse(...)` |
| `call whileHeld` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `whileTrue(...)` (or `whileTrue(command.repeatedly())`) |
| `call whenHeld` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `whileTrue(...)` |
| `call toggleWhenPressed` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `toggleOnTrue(...)` |
| `call cancelWhenPressed` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `onTrue(Commands.runOnce(command::cancel))` |
| `call whenActive` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `onTrue(...)` |
| `call whenInactive` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `onFalse(...)` |
| `call whileActiveContinuous` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `whileTrue(command.repeatedly())` |
| `call whileActiveOnce` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `whileTrue(...)` |
| `call toggleWhenActive` | edu.wpi.first.wpilibj2 | 2023 | 2024 | `toggleOnTrue(...)` |
| `type PIDCommand` | edu.wpi.first.wpilibj2 | 2025 | 2027 | a `PIDController` in the subsystem and a `run(...)` command |
| `type ProfiledPIDCommand` | edu.wpi.first.wpilibj2 | 2025 | 2027 | a `ProfiledPIDController` in the subsystem and a `run(...)` command |
| `type PIDSubsystem` | edu.wpi.first.wpilibj2 | 2025 | 2027 | `SubsystemBase` with a `PIDController` field |
| `type ProfiledPIDSubsystem` | edu.wpi.first.wpilibj2 | 2025 | 2027 | `SubsystemBase` with a `ProfiledPIDController` field |
| `type TrapezoidProfileCommand` | edu.wpi.first.wpilibj2 | 2025 | 2027 | a `TrapezoidProfile` in the subsystem and a `run(...)` command |
| `type TrapezoidProfileSubsystem` | edu.wpi.first.wpilibj2 | 2025 | 2027 | `SubsystemBase` with a `TrapezoidProfile` field |
| `type RamseteController` | edu.wpi.first.math | 2025 | 2027 | `LTVUnicycleController` |
| `type RamseteCommand` | edu.wpi.first.wpilibj2 | — | 2027 | `LTVUnicycleController` in a `run(...)` command, or a path library |
| `type MecanumControllerCommand` | edu.wpi.first.wpilibj2 | — | 2027 | a path library (PathPlanner, Choreo), or the controllers in a `run(...)` command |
| `type SwerveControllerCommand` | edu.wpi.first.wpilibj2 | — | 2027 | a path library (PathPlanner, Choreo), or the controllers in a `run(...)` command |
| `type MotorControllerGroup` | edu.wpi.first.wpilibj | 2024 | 2027 | `addFollower(...)` on the leading PWM motor controller, or the vendor's follower mode |
| `import edu.wpi.first.wpilibj.interfaces.Gyro` | — | 2024 | 2025 | the gyro's own class, and `getRotation2d()` |
| `motor set` | — | — | 2027 | `setThrottle(...)` (WPILib, Phoenix 6 and REVLib motor controllers all renamed it) |
| `motor get` | — | — | 2027 | `getThrottle()` |
| `motor disable` | — | — | 2027 | `setThrottle(0)`, or `stopMotor()` on a Phoenix 6 or REVLib motor |
| `override robotInit` | org.wpilib | — | 2027 | the `Robot()` constructor |
| `override disabledInit` | org.wpilib | — | 2027 | `disabledStart()` |
| `override autonomousInit` | org.wpilib | — | 2027 | `autonomousStart()` |
| `override teleopInit` | org.wpilib | — | 2027 | `teleopStart()` |
| `override testInit` | org.wpilib | — | 2027 | `utilityStart()` |
| `override simulationInit` | org.wpilib | — | 2027 | `simulationStart()` |
| `override testPeriodic` | org.wpilib | — | 2027 | `utilityPeriodic()` |
| `override disabledExit` | org.wpilib | — | 2027 | `disabledEnd()` |
| `override autonomousExit` | org.wpilib | — | 2027 | `autonomousEnd()` |
| `override teleopExit` | org.wpilib | — | 2027 | `teleopEnd()` |
| `override testExit` | org.wpilib | — | 2027 | `utilityEnd()` |
| `type SmartDashboard` | org.wpilib | — | 2027 | `Telemetry.log(...)` to publish values, `Tunables` for values changed from the dashboard |
| `type Shuffleboard` | org.wpilib | — | 2027 | `Telemetry.log(...)` and `Tunables`, with Elastic or AdvantageScope as the dashboard |
| `type SendableChooser` | org.wpilib | — | 2027 | `Selectable`, published with `Tunables.publish(...)` |
| `type Sendable` | org.wpilib | — | 2027 | the Telemetry API (`TelemetryLoggable`) |
| `type SendableBuilder` | org.wpilib | — | 2027 | the Telemetry API (`TelemetryLoggable`) |
| `type Encoder` | org.wpilib | — | 2027 | `QuadratureEncoder` |
| `type PS4Controller` | org.wpilib | — | 2027 | `DualShock4Controller`, or `Gamepad` |
| `type PS5Controller` | org.wpilib | — | 2027 | `DualSenseController`, or `Gamepad` |
| `type StadiaController` | org.wpilib | — | 2027 | `Gamepad` |
| `type CommandPS4Controller` | org.wpilib | — | 2027 | `CommandDualShock4Controller`, or `CommandGamepad` |
| `type CommandPS5Controller` | org.wpilib | — | 2027 | `CommandDualSenseController`, or `CommandGamepad` |
| `type CommandStadiaController` | org.wpilib | — | 2027 | `CommandGamepad` |
| `type ChassisSpeeds` | org.wpilib | — | 2027 | `ChassisVelocities` |
| `type SwerveModuleState` | org.wpilib | — | 2027 | `SwerveModuleVelocity` |
| `type DifferentialDriveWheelSpeeds` | org.wpilib | — | 2027 | `DifferentialDriveWheelVelocities` |
| `type MecanumDriveWheelSpeeds` | org.wpilib | — | 2027 | `MecanumDriveWheelVelocities` |
| `type MutAngle` | org.wpilib | — | 2027 | the immutable `Angle` |
| `type MutAngularVelocity` | org.wpilib | — | 2027 | the immutable `AngularVelocity` |
| `type MutCurrent` | org.wpilib | — | 2027 | the immutable `Current` |
| `type MutDistance` | org.wpilib | — | 2027 | the immutable `Distance` |
| `type MutLinearVelocity` | org.wpilib | — | 2027 | the immutable `LinearVelocity` |
| `type MutVoltage` | org.wpilib | — | 2027 | the immutable `Voltage` |
| `call getFPGATimestamp` | org.wpilib | — | 2027 | `Timer.getMonotonicTimestamp()` (seconds) |
| `call getFPGATime` | org.wpilib | — | 2027 | `RobotController.getMonotonicTime()`, which returns nanoseconds, not microseconds |
| `type AprilTagFieldLayout` | org.wpilib | — | 2027 | `Field` in `org.wpilib.fields` |
| `type AprilTagFields` | org.wpilib | — | 2027 | `Fields` in `org.wpilib.fields` |
| `type TrajectoryGenerator` | org.wpilib | — | 2027 | `DrivetrainSplineTrajectoryGenerator` |
| `type Talon` | org.wpilib | — | 2027 | a motor controller that is legal for 2027 |
| `type VictorSP` | org.wpilib | — | 2027 | a motor controller that is legal for 2027 |
| `type Relay` | org.wpilib | — | 2027 | a sensor or device that Systemcore supports (Systemcore has no relay ports) |
| `type Servo` | org.wpilib | — | 2027 | a sensor or device that Systemcore supports (Systemcore has no servo power) |
| `type AnalogOutput` | org.wpilib | — | 2027 | a sensor or device that Systemcore supports (Systemcore has no analog outputs) |
| `type AnalogGyro` | org.wpilib | — | 2027 | a sensor or device that Systemcore supports (Systemcore has no analog gyro support) |
| `type AnalogTrigger` | org.wpilib | — | 2027 | a sensor or device that Systemcore supports (Systemcore has no analog triggers) |
| `type Ultrasonic` | org.wpilib | — | 2027 | a sensor or device that Systemcore supports (Systemcore has no ultrasonic support) |
| `type SPI` | org.wpilib | — | 2027 | a sensor or device that Systemcore supports (Systemcore has no SPI) |
| `type ADIS16448_IMU` | org.wpilib | — | 2027 | `OnboardIMU`, or a CAN gyro |
| `type ADIS16470_IMU` | org.wpilib | — | 2027 | `OnboardIMU`, or a CAN gyro |
| `type ADXRS450_Gyro` | org.wpilib | — | 2027 | `OnboardIMU`, or a CAN gyro |
| `type BuiltInAccelerometer` | org.wpilib | — | 2027 | `OnboardIMU`, or a CAN gyro |
| `type MotorControllerGroup` | org.wpilib | — | 2027 | `addFollower(...)` on the leading PWM motor controller, or the vendor's follower mode |
| `type RamseteController` | org.wpilib | — | 2027 | `LTVUnicycleController` |
| `type RamseteCommand` | org.wpilib | — | 2027 | `LTVUnicycleController` in a command, or a path library |
| `type MecanumControllerCommand` | org.wpilib | — | 2027 | a path library, or the controllers in a command |
| `type SwerveControllerCommand` | org.wpilib | — | 2027 | a path library, or the controllers in a command |
| `type PIDCommand` | org.wpilib | — | 2027 | a `PIDController` used in a command |
| `type ProfiledPIDCommand` | org.wpilib | — | 2027 | a `ProfiledPIDController` used in a command |
| `type TrapezoidProfileCommand` | org.wpilib | — | 2027 | a `TrapezoidProfile` used in a command |
| `type PIDSubsystem` | org.wpilib | — | 2027 | a `PIDController` field |
| `type ProfiledPIDSubsystem` | org.wpilib | — | 2027 | a `ProfiledPIDController` field |
| `type TrapezoidProfileSubsystem` | org.wpilib | — | 2027 | a `TrapezoidProfile` field |

## 2027 changes the scan cannot find

These compile, or cannot be matched by name. Look for them when reviewing a 2027 project.

- **Field origin**: it is now the center of the field, with +X toward the blue alliance. Poses,
  alliance flipping and paths written for the old blue-corner origin are wrong.
- **Rotation2d**: `getRadians()`, `getDegrees()` and `getRotations()` now return a wrapped angle. Code
  that counts turns needs a `double` or an `Angle`.
- **Time**: `RobotController.getTime()` returns nanoseconds, not microseconds.
- **Commands v2**: `Command.schedule()` is gone. Use `CommandScheduler.getInstance().schedule(command)`.
- **Commands v3**: the scheduler does not call `periodic()` on a `Mechanism`. Call an update method
  from `robotPeriodic()`.
- **DriverStation** is split: match data such as `getAlliance()` is in `MatchState`, and
  `isEnabled()` and similar are in `RobotState`.
- **MotorController** has no `stopMotor()` or `disable()` in the WPILib interface: use
  `setThrottle(0)`. Phoenix 6 and REVLib motors still have `stopMotor()`, but not `disable()`.
- **MathUtil**: `clamp` is now `Math.clamp`, `interpolate` is `lerp` and `inverseInterpolate` is
  `inverseLerp`.
- **Translation2d.getAngle()** returns an optional.
- **CAN devices** such as pneumatics and power distribution take a `CANPort` first.

## Sources

Checked 2026-12-22 against WPILib's yearly changelogs
([2024](https://docs.wpilib.org/en/2024/docs/yearly-overview/yearly-changelog.html),
[2025](https://docs.wpilib.org/en/2025/docs/yearly-overview/yearly-changelog.html),
[2027](https://docs.wpilib.org/en/latest/docs/yearly-overview/yearly-changelog.html)), the
[removed features](https://docs.wpilib.org/en/latest/docs/yearly-overview/removed-features.html)
page, the Commands v3
[migration guide](https://docs.wpilib.org/en/latest/docs/software/commandbased/commands-v3/migration-guide.html),
and the `allwpilib` source at the `v2020.1.2`, `v2022.4.1`, `v2023.1.1`, `v2026.2.2` and
[`v2027.1-1.0-beta`](https://github.com/wpilibsuite/allwpilib/tree/v2027.1-1.0-beta) tags (the 2023
changelog page no longer exists).

- 2020: the old command framework moved to a separate legacy library; it is gone from `v2023.1.1`.
- 2023: the `Button` binding methods, the old `Trigger` methods, `PerpetualCommand`,
  `perpetually()`, `withInterrupt()` and `CommandGroupBase` are marked `@Deprecated` in
  `v2023.1.1` (not in `v2022.4.1`); the 2024 changelog lists them under "Removed various deprecated
  command classes and functions".
- 2024: deprecated `Gyro`/`Accelerometer` interfaces and `MotorControllerGroup`; merged
  `CommandBase` into `Command`.
- 2025: removed `CommandBase` and the `Gyro` interface; deprecated the PID, ProfiledPID and
  TrapezoidProfile commands and subsystems and `RamseteController`.
- 2027: moved to `org.wpilib`; removed `MotorControllerGroup`, `RamseteController`,
  `RamseteCommand`, `MecanumControllerCommand`, `SwerveControllerCommand` and the control commands
  and subsystems. `RamseteCommand` has no deprecation year here because the 2025 changelog does
  not list it.
- 2027, checked by comparing the Java classes and methods at `v2026.2.2` and `v2027.1-1.0-beta`:
  every type in the 2027 rows exists in the first and not in the second, and every WPILib
  replacement exists in the second. The changelog says `robotInit()` became `robotStart()`, but the
  beta has no `robotStart()`, so the row names the constructor, as the removed features page does.
