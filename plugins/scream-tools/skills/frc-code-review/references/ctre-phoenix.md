# CTRE Phoenix

Last checked: 2026-12-27 · Covers seasons up to: 2027

Phoenix 5 (`com.ctre.phoenix`) stopped supporting Talon FX, CANcoder and Pigeon 2 after the 2024
season; use Phoenix 6 (`com.ctre.phoenix6`) for those devices. Phoenix 5 still runs Talon SRX and
Victor SPX. Phoenix 6 2025 changed `StatusSignal.getValue()` to return a unit type: use
`getValueAsDouble()` where the code needs a number.

The 2027 rows describe `27.0.0-beta-1` (2026-12-23), the first 2027 beta. Recheck them against the final
2027 release. Some do not apply yet to a project still on a 2027 alpha.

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
| `call withPigeon2Id` | com.ctre.phoenix6 | — | 2027 | `withPigeonId(...)`, and set the Pigeon model with `withPigeonType(...)` |
| `call withPigeon2Configs` | com.ctre.phoenix6 | — | 2027 | `withPigeonConfigs(...)` |
| `call getPigeon2` | com.ctre.phoenix6 | — | 2027 | `getPigeon()` |
| `type Pigeon2FeaturesConfigs` | com.ctre.phoenix6 | — | 2027 | `PigeonFeaturesConfigs` |
| `name RemotePigeon2Yaw` | com.ctre.phoenix6 | — | 2027 | `RemotePigeonYaw` |
| `name RemotePigeon2Pitch` | com.ctre.phoenix6 | — | 2027 | `RemotePigeonPitch` |
| `name RemotePigeon2Roll` | com.ctre.phoenix6 | — | 2027 | `RemotePigeonRoll` |
| `type DifferentialPigeon2Source` | com.ctre.phoenix6 | — | 2027 | `DifferentialPigeonSource` |
| `type SimpleDifferentialMechanism` | com.ctre.phoenix6 | — | 2027 | nothing named by CTRE. `DifferentialFollower` and `DifferentialStrictFollower` are still supported |
| `name TalonFX_Integrated` | com.ctre.phoenix6 | — | 2027 | `TalonFX_Integrated_KrakenX60`, or `TalonFX_Integrated_KrakenX44` for a Kraken X44 |
| `name BlueAlliance` | com.ctre.phoenix6 | — | 2027 | `RedAlliance`, because the 2027 field coordinates changed. Re-check the operator forward direction |
| `call withVolts` | com.ctre.phoenix6 | — | 2027 | `withVoltage(...)` on the SysId swerve requests |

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
- 2027 (beta): checked 2026-12-27 against the [changelog](https://api.ctr-electronics.com/changelog)
  entries for `26.50.0-alpha-1` (2026-06-12), `26.70.0-alpha-2` (2026-09-18) and `27.0.0-beta-1`
  (2026-12-23), and the `27.0.0-beta-1`
  [Java API](https://api.ctr-electronics.com/phoenix6/latest/java/com/ctre/phoenix6/hardware/TalonFX.html),
  where the only constructor is `TalonFX(int deviceId, CANBus canbus)`. The `withVolts(...)` rename was
  confirmed in CTRE's [beta examples](https://github.com/CrossTheRoadElec/Phoenix6-Examples/tree/2027_beta1).
  `set(...)`, `get()` and `disable()` are gone from every motor: `references/wpilib.md` has those rows.

## 2027 changes the scan cannot find

Look for these when reviewing a 2027 project.

- **Swerve**: the Pigeon model must now be given (`withPigeonType(...)`), and a drivetrain built with
  mismatched device types throws an exception when the code starts. Many `Speeds` names are now `Velocity`.
- **Swerve field coordinates** follow WPILib's 2027 field origin. `setOperatorForwardDirection(...)`
  takes the robot's `Alliance`; use `setOperatorForwardDirectionCustom(...)` for another direction.
- **`AbsoluteSensorDiscontinuityPoint`** is a plain number from 0 to 1, no longer an angle.
- **Pigeon 2** `AngularVelocity...World` signals now update at 4 Hz by default. Code that uses them in a
  control loop needs `setUpdateFrequency(...)` or the new `AngularVelocity...Proj` signals.
- **`BridgeOutputValue` and `MagnetHealthValue`** constants were renamed.
- **CAN buses**: `new CANBus(CANPort.CAN_S0)` names a Systemcore port.

## Not known yet for 2027

- When the final 2027 release comes, and whether it changes anything from the beta. CTRE has not
  published a "New for 2027" page or migration guide.
- Phoenix 5 is back for 2027 as `5.37.0-beta-1`. Its API changes have not been checked.
