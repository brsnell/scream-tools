package frc.robot.subsystems;

import com.ctre.phoenix6.configs.CurrentLimitsConfigs;
import com.ctre.phoenix6.hardware.TalonFX;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants.CanIds;

// fine: same CAN ID as the other robot's climber; RobotContainer creates only one of them.
public class ClimberPracticeBot extends SubsystemBase {
  private final TalonFX motor = new TalonFX(CanIds.CLIMBER);

  public ClimberPracticeBot() {
    motor.getConfigurator().apply(new CurrentLimitsConfigs().withSupplyCurrentLimit(40)); // fine
  }
}
