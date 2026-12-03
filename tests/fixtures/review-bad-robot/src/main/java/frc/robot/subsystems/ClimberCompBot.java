package frc.robot.subsystems;

import com.ctre.phoenix6.hardware.TalonFX;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants;
import frc.robot.Constants.CanIds;

// fine: same CAN ID as the other robot's climber; RobotContainer creates only one of them.
public class ClimberCompBot extends SubsystemBase {
  private final TalonFX motor = new TalonFX(CanIds.CLIMBER);

  public ClimberCompBot() {
    motor.getConfigurator().apply(Constants.Motors.CLIMBER); // fine: limit set in Constants.Motors
  }
}
