# WPILib

Last checked: 2026-12-03 · Covers seasons up to: 2026

Changes that come up in team code, from WPILib's release notes. The command framework is
Commands v2 (`edu.wpi.first.wpilibj2.command`) through 2026; 2027 moves WPILib to the
`org.wpilib` namespace and adds Commands v3 (`org.wpilib.command3`).

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `import edu.wpi.first.wpilibj.command` | — | 2020 | — | the command-based framework in `edu.wpi.first.wpilibj2.command` |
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
| `type PIDCommand` | edu.wpi.first.wpilibj2 | 2025 | — | a `PIDController` in the subsystem and a `run(...)` command |
| `type ProfiledPIDCommand` | edu.wpi.first.wpilibj2 | 2025 | — | a `ProfiledPIDController` in the subsystem and a `run(...)` command |
| `type PIDSubsystem` | edu.wpi.first.wpilibj2 | 2025 | — | `SubsystemBase` with a `PIDController` field |
| `type ProfiledPIDSubsystem` | edu.wpi.first.wpilibj2 | 2025 | — | `SubsystemBase` with a `ProfiledPIDController` field |
| `type TrapezoidProfileCommand` | edu.wpi.first.wpilibj2 | 2025 | — | a `TrapezoidProfile` in the subsystem and a `run(...)` command |
| `type TrapezoidProfileSubsystem` | edu.wpi.first.wpilibj2 | 2025 | — | `SubsystemBase` with a `TrapezoidProfile` field |
| `type RamseteController` | edu.wpi.first.math | 2025 | — | `LTVUnicycleController` |
| `type RamseteCommand` | edu.wpi.first.wpilibj2 | 2025 | — | `LTVUnicycleController` in a `run(...)` command, or a path library |
| `type MotorControllerGroup` | edu.wpi.first.wpilibj | 2024 | — | `addFollower(...)` on the leading PWM motor controller, or the vendor's follower mode |
| `import edu.wpi.first.wpilibj.interfaces.Gyro` | — | 2024 | 2025 | the gyro's own class, and `getRotation2d()` |
