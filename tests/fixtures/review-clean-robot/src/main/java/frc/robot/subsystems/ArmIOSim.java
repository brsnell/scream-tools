package frc.robot.subsystems;

import com.revrobotics.spark.SparkLowLevel.MotorType;
import com.revrobotics.spark.SparkMax;
import frc.robot.Constants.CanIds;

// clean: CAN-DUP (same ID as ArmIOReal, but only one ArmIO implementation is created at a time)
public class ArmIOSim implements ArmIO {
  private final SparkMax motor = new SparkMax(CanIds.ARM, MotorType.kBrushless);

  @Override
  public void updateInputs() {}

  @Override
  public double angleRadians() {
    return 0;
  }

  @Override
  public void setVoltage(double volts) {}
}
