# REVLib

Last checked: 2026-12-22 · Covers seasons up to: 2026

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
| `call positionConversionFactor` | com.revrobotics | — | 2027 | nothing: SPARK encoders report rotations and RPM. Convert in robot code, and re-check gains, setpoints and soft limits, which are now in those units |
| `call velocityConversionFactor` | com.revrobotics | — | 2027 | nothing: SPARK encoders report rotations and RPM. Convert in robot code, and re-check gains, setpoints and soft limits, which are now in those units |
| `call zeroCentered` | com.revrobotics | 2027 | — | `rangeOffset(...)` |

## Sources

Checked 2026-12-22 against REV's [REVLib changelog](https://docs.revrobotics.com/revlib/changelog)
and the [2024 to 2025 migration guide](https://docs.revrobotics.com/revlib/24-to-25).

- 2025.0.0, breaking: "Renames CANSparkFlex and CANSparkMax to SparkFlex and SparkMax", "Renames
  SparkPIDController to SparkClosedLoopController", "Removes configuration parameter setter/getter
  methods. Use SparkBase.configure() and SparkBase.configAccessor instead", "Removes burnFlash()
  and restoreFactoryDefaults()". Also deprecates `kSmartMotion` and `kSmartVelocity`.
- 2026.0.0: "Removes SmartMotion in favor of MAXMotion"; "Deprecates setReference() in favor of
  setSetpoint()".
- 2027 (alpha): REV's
  [2027 changelog](https://github.com/wpilibsuite/SystemcoreTesting/blob/main/REV.md), up to
  `2027.0.0-alpha-9`, and the [REVLib API docs](https://codedocs.revrobotics.com/java/com/revrobotics/spark/sparkmax),
  which already describe 2027. "Removes Conversion Factors in SPARKs and MAXSplineEncoder"
  (alpha 7); "Deprecates AbsoluteEncoderConfig.zeroCentered(). Use rangeOffset() instead" (alpha 7).

## Not known yet for 2027

- The newest 2027 release is an alpha. As of 2026-12-22 WPILib's
  [compatibility table](https://github.com/wpilibsuite/SystemcoreTesting#third-party-library-compatibility-by-wpilib-version)
  lists no REVLib release for the WPILib beta, and REV's main changelog page stops at 2026.0.5.
- Alpha 4 "Removes deprecated functions" without naming them. The current API docs list only
  `setSetpoint(...)`, so `setReference(...)` is probably gone, but its row stays "deprecated" until
  REV says so.
- Not in the table, for the review to check: the constructor is now
  `new SparkMax(CANPort.CAN_S0, id, type)`, and status getters such as `getAppliedOutput()` return a
  `Signal` that needs `.get()`.
