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
