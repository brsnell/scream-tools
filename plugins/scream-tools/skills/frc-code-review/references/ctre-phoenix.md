# CTRE Phoenix

Last checked: 2026-12-22 · Covers seasons up to: 2026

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
| `call setNeutralMode` | com.ctre.phoenix6 | — | 2027 | `configNeutralMode(...)` |
| `type ApplyRobotSpeeds` | com.ctre.phoenix6 | — | 2027 | `ApplyRobotVelocity` |
| `type ApplyFieldSpeeds` | com.ctre.phoenix6 | — | 2027 | `ApplyFieldVelocity` |
| `call fpgaToCurrentTime` | com.ctre.phoenix6 | — | 2027 | the timestamp unchanged: both clocks are the same on Systemcore |
| `call currentTimeToFPGATime` | com.ctre.phoenix6 | — | 2027 | the timestamp unchanged: both clocks are the same on Systemcore |
| `call getSystemTimeSeconds` | com.ctre.phoenix6 | — | 2027 | `Utils.getMonotonicTimeSeconds()` |

## Sources

Checked 2026-12-22 against CTRE's
[2024 kickoff release notes](https://store.ctr-electronics.com/blogs/news/2024-frc-kickoff-phoenix-software-release)
("the TalonFX, CANcoder, and Pigeon2 classes in v5 are deprecated (but still present!) for 2024
and will be removed in 2025"),
[New for 2025](https://v6.docs.ctr-electronics.com/en/2025/docs/yearly-changes/yearly-changelog.html)
and [New for 2026](https://v6.docs.ctr-electronics.com/en/latest/docs/yearly-changes/yearly-changelog.html).

- 2025: "SupplyCurrentThreshold and SupplyTimeThreshold have been replaced with (optional)
  SupplyCurrentLowerLimit and SupplyCurrentLowerTime parameters", which work differently; also
  deprecated `Pigeon2.getAngle()`, `Pigeon2.getRate()` and `TalonFX.setInverted()`. These three
  are not in the table: the scan matches calls by name, and `getAngle()`, `getRate()` and
  `setInverted()` are common on WPILib classes too (`Translation2d`, simulations, PWM motors), so
  they would be reported on correct code. The review should mention them where it sees a Pigeon 2
  or Talon FX.
- 2026: the `new <Device>(id)` and `new <Device>(id, String canbus)` constructors are deprecated
  and removed in 2027 (use `new <Device>(id, CANBus)`). The scan cannot match a constructor by its
  arguments yet, so this is not checked; the review should mention it for 2026 projects.
- 2027 (alpha): [changelog](https://api.ctr-electronics.com/changelog) entries for `26.50.0-alpha-1`
  (2026-06-12) and `26.70.0-alpha-2` (2026-09-18), and the `26.70.0-alpha-2`
  [TalonFX API](https://api.ctr-electronics.com/phoenix6/latest/java/com/ctre/phoenix6/hardware/TalonFX.html),
  whose only constructor is `TalonFX(int deviceId, CANBus canbus)`. `set(...)` and `get()` became
  `setThrottle(...)` and `getThrottle()`: `references/wpilib.md` has that row for every motor.

## Not known yet for 2027

- The newest 2027 release is an alpha for WPILib alpha 7 and 8. As of 2026-12-22 WPILib's
  [compatibility table](https://github.com/wpilibsuite/SystemcoreTesting#third-party-library-compatibility-by-wpilib-version)
  lists no Phoenix 6 release for the WPILib beta, and CTRE says alphas break often.
- CTRE has not published a "New for 2027" page or migration guide.
- Phoenix 5: the first 2027 alpha listed it as unavailable. Whether it returns is not published.
- Not in the table, for the review to check: `new CANBus(CANPort.CAN_S0)` names a Systemcore port, and
  the swerve API renamed many `Speeds` names to `Velocity`.
