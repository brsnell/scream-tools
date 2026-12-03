package frc.robot;

import com.ctre.phoenix6.controls.VelocityVoltage;
import com.ctre.phoenix6.hardware.TalonFX;

class Shooter {
  static final double GEAR_RATIO = 1.5; // motor turns per flywheel turn
  static final double INVERSE_RATIO = 0.67; // flywheel turns per motor turn
  TalonFX motor = new TalonFX(1);
  VelocityVoltage request = new VelocityVoltage(0);

  void command(double targetRpm) {
    motor.setControl(new VelocityVoltage(targetRpm));
    motor.setControl(request.withVelocity(targetRpm));
    motor.setControl(request.withVelocity(targetRpm / 60));
    motor.setControl(request.withVelocity(RPM.of(targetRpm)));
    new OtherRequest().withVelocity(targetRpm);
  }

  double getFlywheelRpm() {
    return motor.getVelocity().getValueAsDouble() * 60 * GEAR_RATIO;
  }

  double getCorrectRpm() {
    return motor.getVelocity().getValueAsDouble() * 60 / GEAR_RATIO;
  }

  double getInverseRpm() {
    return motor.getVelocity().getValueAsDouble() * 60 * INVERSE_RATIO;
  }

  double getMotorRpm() {
    return motor.getVelocity().getValueAsDouble() * 60;
  }
}
