# REVLib

Last checked: 2026-12-03 · Covers seasons up to: 2026

REVLib 2025 renamed the SPARK classes and replaced the `set...` configuration methods with
configuration objects (`SparkMaxConfig`, `SparkFlexConfig`) applied with
`configure(config, ResetMode..., PersistMode...)`.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `type CANSparkMax` | com.revrobotics | — | 2025 | `SparkMax` (`com.revrobotics.spark.SparkMax`) |
| `type CANSparkFlex` | com.revrobotics | — | 2025 | `SparkFlex` (`com.revrobotics.spark.SparkFlex`) |
| `import com.revrobotics.CANSparkLowLevel` | — | — | 2025 | `com.revrobotics.spark.SparkLowLevel` |
| `call restoreFactoryDefaults` | com.revrobotics | — | 2025 | `configure(config, ResetMode.kResetSafeParameters, ...)` |
| `call burnFlash` | com.revrobotics | — | 2025 | `configure(config, ..., PersistMode.kPersistParameters)` |
| `call setSmartCurrentLimit` | com.revrobotics | — | 2025 | `config.smartCurrentLimit(...)`, applied with `configure(...)` |
| `call setIdleMode` | com.revrobotics | — | 2025 | `config.idleMode(...)`, applied with `configure(...)` |
| `call getPIDController` | com.revrobotics | — | 2025 | `getClosedLoopController()`, with gains set in `config.closedLoop` |
| `name kSmartMotion` | com.revrobotics | 2025 | 2026 | MAXMotion: `ControlType.kMAXMotionPositionControl`, tuned in `config.closedLoop.maxMotion` |
| `name kSmartVelocity` | com.revrobotics | 2025 | 2026 | MAXMotion: `ControlType.kMAXMotionVelocityControl` |
| `call setReference` | com.revrobotics | 2026 | — | `setSetpoint(...)` on the closed-loop controller |

## Sources

Checked 2026-12-03 against REV's [REVLib changelog](https://docs.revrobotics.com/revlib/changelog)
and the [2024 to 2025 migration guide](https://docs.revrobotics.com/revlib/24-to-25).

- 2025.0.0, breaking: "Renames CANSparkFlex and CANSparkMax to SparkFlex and SparkMax", "Renames
  SparkPIDController to SparkClosedLoopController", "Removes configuration parameter setter/getter
  methods. Use SparkBase.configure() and SparkBase.configAccessor instead", "Removes burnFlash()
  and restoreFactoryDefaults()". Also deprecates `kSmartMotion` and `kSmartVelocity`.
- 2026.0.0: "Removes SmartMotion in favor of MAXMotion"; "Deprecates setReference() in favor of
  setSetpoint()".
