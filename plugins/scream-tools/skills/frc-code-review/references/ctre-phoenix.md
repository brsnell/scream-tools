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
| `name SupplyCurrentThreshold` | com.ctre.phoenix6 | — | 2025 | `SupplyCurrentLowerLimit` and `SupplyCurrentLowerTime`, which work differently: after `SupplyCurrentLowerTime` at `SupplyCurrentLimit`, the limit drops to `SupplyCurrentLowerLimit`. Re-check the values. |
| `name SupplyTimeThreshold` | com.ctre.phoenix6 | — | 2025 | `SupplyCurrentLowerTime` (see `SupplyCurrentThreshold`: the meaning changed) |
| `call withSupplyCurrentThreshold` | com.ctre.phoenix6 | — | 2025 | `withSupplyCurrentLowerLimit(...)` |
| `call withSupplyTimeThreshold` | com.ctre.phoenix6 | — | 2025 | `withSupplyCurrentLowerTime(...)` |

## Sources

Checked 2026-12-03 against CTRE's
[2024 kickoff release notes](https://store.ctr-electronics.com/blogs/news/2024-frc-kickoff-phoenix-software-release),
the [Phoenix 5 deprecated list](https://api.ctr-electronics.com/phoenix/release/java/deprecated-list.html)
and [New for 2025](https://v6.docs.ctr-electronics.com/en/2025/docs/yearly-changes/yearly-changelog.html).

- Confirmed: the Phoenix 5 `TalonFX`, `CANCoder` and `Pigeon2` classes deprecated in 2024 and
  marked for removal in 2025 (Phoenix 5 itself is still maintained for other devices);
  `SupplyCurrentThreshold` and `SupplyTimeThreshold` replaced in 2025 by the optional
  `SupplyCurrentLowerLimit` and `SupplyCurrentLowerTime`, which behave differently, so the values
  need re-checking rather than renaming.
