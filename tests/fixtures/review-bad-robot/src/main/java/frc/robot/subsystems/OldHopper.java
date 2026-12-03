package frc.robot.subsystems;

import com.revrobotics.CANSparkLowLevel.MotorType;
import com.revrobotics.CANSparkMax;
import edu.wpi.first.wpilibj2.command.PIDCommand;
import frc.robot.Constants.CanIds;
import org.littletonrobotics.junction.networktables.LoggedDashboardNumber;

// Code copied from an old season: these APIs are gone or deprecated in 2026.
public class OldHopper {
  private final CANSparkMax motor = new CANSparkMax(CanIds.HOPPER, MotorType.kBrushless); // planted: API-DEPRECATED (removed)
  private final LoggedDashboardNumber speed = new LoggedDashboardNumber("Hopper/Speed"); // planted: API-DEPRECATED (deprecated)

  public OldHopper() {
    motor.restoreFactoryDefaults(); // planted: API-DEPRECATED (removed)
    motor.setSmartCurrentLimit(30);
    motor.burnFlash();
  }

  public PIDCommand holdCommand() { // planted: API-DEPRECATED (deprecated)
    return null;
  }

  public void run() {
    motor.set(speed.get());
  }
}
