package frc.robot.subsystems;

public interface ArmIO {
  void updateInputs();

  double angleRadians();

  void setVoltage(double volts);
}
