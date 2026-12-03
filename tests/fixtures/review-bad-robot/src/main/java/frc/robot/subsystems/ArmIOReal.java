package frc.robot.subsystems;

import com.revrobotics.spark.SparkLowLevel.MotorType;
import com.revrobotics.spark.SparkMax;
import frc.robot.Constants.CanIds;

public class ArmIOReal implements ArmIO {
  private final SparkMax motor = new SparkMax(CanIds.ARM, MotorType.kBrushless);

  @Override
  public void updateInputs() {
    motor.setSmartCurrentLimit(40); // planted: LOOP-CONFIG through an IO interface; API-DEPRECATED (REVLib 2025)
  }

  @Override
  public void setVoltage(double volts) {
    motor.setVoltage(volts);
  }
}
