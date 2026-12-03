# CTRE Phoenix

Last checked: 2026-12-03 · Covers seasons up to: 2026

Phoenix 5 (`com.ctre.phoenix`) stopped supporting Talon FX, CANcoder and Pigeon 2 after the 2024
season; use Phoenix 6 (`com.ctre.phoenix6`) for those devices. Phoenix 5 still runs Talon SRX and
Victor SPX. Phoenix 6 2025 changed `StatusSignal.getValue()` to return a unit type: use
`getValueAsDouble()` where the code needs a number.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `import com.ctre.phoenix.motorcontrol.can.TalonFX` | — | 2024 | 2025 | Phoenix 6 `com.ctre.phoenix6.hardware.TalonFX` |
| `import com.ctre.phoenix.motorcontrol.can.WPI_TalonFX` | — | 2024 | 2025 | Phoenix 6 `com.ctre.phoenix6.hardware.TalonFX` |
| `import com.ctre.phoenix.sensors.CANCoder` | — | 2024 | 2025 | Phoenix 6 `com.ctre.phoenix6.hardware.CANcoder` |
| `import com.ctre.phoenix.sensors.WPI_CANCoder` | — | 2024 | 2025 | Phoenix 6 `com.ctre.phoenix6.hardware.CANcoder` |
| `import com.ctre.phoenix.sensors.Pigeon2` | — | 2024 | 2025 | Phoenix 6 `com.ctre.phoenix6.hardware.Pigeon2` |
| `import com.ctre.phoenix.sensors.WPI_Pigeon2` | — | 2024 | 2025 | Phoenix 6 `com.ctre.phoenix6.hardware.Pigeon2` |
| `name SupplyCurrentThreshold` | com.ctre.phoenix6 | — | 2025 | `SupplyCurrentLowerLimit` |
| `name SupplyTimeThreshold` | com.ctre.phoenix6 | — | 2025 | `SupplyCurrentLowerTime` |
| `call withSupplyCurrentThreshold` | com.ctre.phoenix6 | — | 2025 | `withSupplyCurrentLowerLimit(...)` |
| `call withSupplyTimeThreshold` | com.ctre.phoenix6 | — | 2025 | `withSupplyCurrentLowerTime(...)` |
