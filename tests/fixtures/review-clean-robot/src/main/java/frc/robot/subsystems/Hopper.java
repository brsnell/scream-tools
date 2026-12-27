package frc.robot.subsystems;

import com.revrobotics.spark.SparkBase.PersistMode;
import com.revrobotics.spark.SparkBase.ResetMode;
import com.revrobotics.spark.SparkLowLevel.MotorType;
import com.revrobotics.spark.SparkMax;
import com.revrobotics.spark.config.SparkMaxConfig;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants.CanIds;
import frc.robot.Constants.HopperConstants;

// clean: API-DEPRECATED (the bad robot's OldHopper, moved to this season's REVLib classes)
public class Hopper extends SubsystemBase {
  private final SparkMax motor = new SparkMax(CanIds.HOPPER, MotorType.kBrushless);

  public Hopper() {
    SparkMaxConfig config = new SparkMaxConfig();
    config.smartCurrentLimit(HopperConstants.CURRENT_LIMIT_AMPS);
    motor.configure(config, ResetMode.kResetSafeParameters, PersistMode.kPersistParameters);
  }

  public Command feed() {
    return startEnd(() -> motor.set(HopperConstants.FEED_SPEED), motor::stopMotor);
  }
}
