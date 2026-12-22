package frc.robot.subsystems;

import com.ctre.phoenix6.hardware.TalonFX;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants.CanIds;

public class Drive extends SubsystemBase {
  private final TalonFX left = new TalonFX(CanIds.DRIVE_LEFT);
  private final TalonFX right = new TalonFX(CanIds.DRIVE_RIGHT);

  public Command arcade() {
    return runEnd(() -> left.set(0.5), () -> left.set(0));
  }

  public Command slowArcade() {
    return runEnd(() -> left.set(0.5), () -> left.set(0));
  }
}
