package frc.robot;

import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import com.revrobotics.spark.SparkMax;

class Roller extends SubsystemBase {
  SparkMax motor = new SparkMax(1, MotorType.kBrushless);

  Command inlineCleanup() {
    return run(() -> motor.set(.5)).finallyDo(() -> motor.stopMotor());
  }

  Command separateCleanup() {
    Command spin = run(() -> motor.set(.5));
    return spin.finallyDo(() -> motor.stopMotor());
  }
}
