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
| `call restoreFactoryDefaults` | com.revrobotics | 2025 | 2026 | `configure(config, ResetMode.kResetSafeParameters, ...)` |
| `call burnFlash` | com.revrobotics | 2025 | 2026 | `configure(config, ..., PersistMode.kPersistParameters)` |
| `call setSmartCurrentLimit` | com.revrobotics | 2025 | — | `config.smartCurrentLimit(...)`, applied with `configure(...)` |
| `call setIdleMode` | com.revrobotics | 2025 | — | `config.idleMode(...)`, applied with `configure(...)` |
| `call getPIDController` | com.revrobotics | 2025 | — | `getClosedLoopController()`, with gains set in `config.closedLoop` |
| `name kSmartMotion` | com.revrobotics | — | 2026 | MAXMotion: `ControlType.kMAXMotionPositionControl`, tuned in `config.closedLoop.maxMotion` |
| `name kSmartVelocity` | com.revrobotics | — | 2026 | MAXMotion: `ControlType.kMAXMotionVelocityControl` |

## Sources

Checked 2026-12-03 against REV's
[REVLib 2024 to 2025 migration guide](https://docs.revrobotics.com/revlib/24-to-25),
[REVLib changelog](https://docs.revrobotics.com/revlib/changelog) and the
[REVLib Java API docs](https://codedocs.revrobotics.com/java/).

- Confirmed: the SPARK classes renamed and moved to `com.revrobotics.spark` in 2025; configuration
  moved to `SparkMaxConfig` / `SparkFlexConfig` applied with `configure(...)`; `SparkPIDController`
  renamed `SparkClosedLoopController`; `burnFlash()` and `restoreFactoryDefaults()` removed in
  2026.0.0 (use `ResetMode` and `PersistMode` in `configure()`); SmartMotion removed in 2026 in
  favor of MAXMotion.
- Not confirmed: whether `setSmartCurrentLimit`, `setIdleMode` and `getPIDController` were removed
  in 2025 or only deprecated. They are listed as deprecated in 2025 with no removal year, so the
  scan reports them as should-fix rather than "will not build".
