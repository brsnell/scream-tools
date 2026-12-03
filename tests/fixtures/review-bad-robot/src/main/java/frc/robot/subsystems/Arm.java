package frc.robot.subsystems;

import edu.wpi.first.wpilibj2.command.SubsystemBase;

public class Arm extends SubsystemBase {
  private final ArmIO io = new ArmIOReal();

  @Override
  public void periodic() {
    io.updateInputs();
  }
}
