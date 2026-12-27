package frc.robot.subsystems;

import com.ctre.phoenix6.hardware.TalonFX;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants.CanIds;

public class Elevator extends SubsystemBase {
  private final TalonFX motor = new TalonFX(CanIds.ELEVATOR);

  public Command score() {
    return runEnd(() -> motor.set(0.5), () -> motor.set(0));
  }

  public Command stow() {
    return runEnd(() -> motor.set(0.5), () -> motor.set(0));
  }

  public Command hold() {
    return runEnd(() -> motor.set(0.5), () -> motor.set(0));
  }
}
