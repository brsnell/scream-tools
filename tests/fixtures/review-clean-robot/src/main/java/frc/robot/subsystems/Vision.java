package frc.robot.subsystems;

import edu.wpi.first.wpilibj.smartdashboard.SmartDashboard;
import edu.wpi.first.wpilibj2.command.SubsystemBase;

// clean: MECH-UNUSED (no command uses it, but its periodic() does work)
public class Vision extends SubsystemBase {
  private int frames = 0;

  @Override
  public void periodic() {
    frames++;
    SmartDashboard.putNumber("Vision/frames", frames);
  }
}
