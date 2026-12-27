package frc.robot.subsystems;

import com.ctre.phoenix6.hardware.TalonFX;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants.CanIds;

public class Intake extends SubsystemBase {
  private final TalonFX roller = new TalonFX(CanIds.INTAKE);

  public Command collect() {
    return runEnd(() -> roller.set(0.5), () -> roller.set(0));
  }

  public Command eject() {
    return runEnd(() -> roller.set(0.5), () -> roller.set(0));
  }

  public Command idle() {
    return runEnd(() -> roller.set(0.5), () -> roller.set(0));
  }
}
