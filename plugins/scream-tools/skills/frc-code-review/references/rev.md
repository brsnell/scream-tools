# REVLib

Last checked: 2026-12-27 · Covers seasons up to: 2027

REVLib 2025 renamed the SPARK classes and replaced the `set...` configuration methods with
configuration objects (`SparkMaxConfig`, `SparkFlexConfig`) applied with
`configure(config, ResetMode..., PersistMode...)`.

The 2027 rows describe `2027.0.0-beta-1` (2026-12-24), the first 2027 beta. Recheck them against the final
2027 release. Some do not apply yet to a project still on a 2027 alpha.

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
| `call setReference` | com.revrobotics | 2026 | 2027 | `setSetpoint(...)` on the closed-loop controller |
| `call positionConversionFactor` | com.revrobotics | — | 2027 | nothing: SPARK encoders report rotations and RPM. Convert in robot code, and re-check gains, setpoints and soft limits, which are now in those units |
| `call velocityConversionFactor` | com.revrobotics | — | 2027 | nothing: SPARK encoders report rotations and RPM. Convert in robot code, and re-check gains, setpoints and soft limits, which are now in those units |
| `call zeroCentered` | com.revrobotics | 2027 | — | `rangeOffset(...)` |
| `call dutyCycleZeroCentered` | com.revrobotics | 2027 | — | `dutyCycleRangeOffset(...)` |
| `type Presets` | com.revrobotics | — | 2027 | the `MotorPreset` and `EncoderPreset` enums, such as `MotorPreset.kREV_NEO` |
| `call uvwAverageDepth` | com.revrobotics | — | 2027 | nothing: the SPARK firmware now filters hall sensor velocity itself |
| `call uvwMeasurementPeriod` | com.revrobotics | — | 2027 | nothing: the SPARK firmware now filters hall sensor velocity itself |

## Sources

Checked 2026-12-22 against REV's [REVLib changelog](https://docs.revrobotics.com/revlib/changelog)
and the [2024 to 2025 migration guide](https://docs.revrobotics.com/revlib/24-to-25).

- 2025.0.0, breaking: "Renames CANSparkFlex and CANSparkMax to SparkFlex and SparkMax", "Renames
  SparkPIDController to SparkClosedLoopController", "Removes configuration parameter setter/getter
  methods. Use SparkBase.configure() and SparkBase.configAccessor instead", "Removes burnFlash()
  and restoreFactoryDefaults()". Also deprecates `kSmartMotion` and `kSmartVelocity`.
- 2026.0.0: "Removes SmartMotion in favor of MAXMotion"; "Deprecates setReference() in favor of
  setSetpoint()".
- 2027 (beta): checked 2026-12-27 against REV's
  [2027 changelog](https://github.com/wpilibsuite/SystemcoreTesting/blob/main/REV.md), up to
  `2027.0.0-beta-1`, and the [REVLib API docs](https://codedocs.revrobotics.com/java/com/revrobotics/spark/sparkmax),
  which describe the beta. "Removes Conversion Factors in SPARKs and MAXSplineEncoder", "Removes hall
  sensor velocity averaging configurations" and "Deprecates AbsoluteEncoderConfig.zeroCentered()"
  (alpha 7); "Replaces the `Presets` classes with the `MotorPreset` and `EncoderPreset` enums" and
  "Removes `disable()`" (beta 1; `references/wpilib.md` has the `disable()` row for every motor).
- `setReference(...)`: alpha 4 "Removes deprecated functions" without naming them, and the
  [closed-loop controller docs](https://codedocs.revrobotics.com/java/com/revrobotics/spark/sparkclosedloopcontroller)
  now list only `setSetpoint(...)`.

## 2027 changes the scan cannot find

Look for these when reviewing a 2027 project.

- **Constructor**: `new SparkMax(CANPort.CAN_S0, id, type)`.
- **Status getters** such as `getAppliedOutput()` return a `Signal` that needs `.get()`.
- **`SparkBase` and `SparkBaseConfig` references**: absolute encoders, analog sensors, limit switches,
  secondary current limits and the smart current free limit moved to `SparkExtended` and
  `SparkExtendedConfig`. `SparkMax` and `SparkFlex` variables still have them.
- **Config order**: call those config methods before any `SparkBaseConfig` method in a chain, as in
  `config.smartCurrentLimit(40, 20).inverted(true)`.
- **`new SparkBaseConfig()`** no longer builds: use `SparkMaxConfig`, `SparkFlexConfig` or `SparkLiteConfig`.
- **`measurementPeriod(...)`** on the alternate and external encoder configs used to apply half the
  value. Remove any workaround that doubled it.
- **Simulation**: `SparkSim` was reworked. `setPosition()`, `setVelocity()`, `setAppliedOutput()` and
  `setMotorCurrent()` are gone, and `iterate(double, double, double)` is deprecated.

## Not known yet for 2027

- When the final 2027 release comes, and whether it changes anything from the beta.
