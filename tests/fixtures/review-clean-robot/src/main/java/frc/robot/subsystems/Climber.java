package frc.robot.subsystems;

import com.ctre.phoenix6.hardware.TalonFX;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants;
import frc.robot.Constants.CanIds;
import frc.robot.Constants.ClimberConstants;

/** What both robots' climbers share. */
public abstract class Climber extends SubsystemBase {
  protected final TalonFX motor = new TalonFX(CanIds.CLIMBER);

  protected Climber() {
    // clean: MECH-NO-LIMIT, MOTOR-NO-CURRENT-LIMIT (both limits are set in Constants.Motors)
    motor.getConfigurator().apply(Constants.Motors.CLIMBER);
  }

  public Command climb() {
    return runEnd(() -> motor.set(ClimberConstants.CLIMB_SPEED), motor::stopMotor);
  }
}
