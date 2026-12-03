package frc.robot.subsystems;

import com.revrobotics.spark.SparkLowLevel.MotorType;
import com.revrobotics.spark.SparkBase.PersistMode;
import com.revrobotics.spark.SparkBase.ResetMode;
import com.revrobotics.spark.SparkMax;
import com.revrobotics.spark.config.SparkMaxConfig;
import edu.wpi.first.wpilibj.DigitalInput;
import edu.wpi.first.wpilibj.DriverStation;
import edu.wpi.first.wpilibj.Timer;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants.CanIds;

public class Intake extends SubsystemBase {
  private final SparkMax motor = new SparkMax(CanIds.INTAKE, MotorType.kBrushless);
  private final DigitalInput beamBreak = new DigitalInput(0);

  public Intake() {
    SparkMaxConfig config = new SparkMaxConfig();
    config.smartCurrentLimit(30); // fine: current limit set
    motor.configure(config, ResetMode.kResetSafeParameters, PersistMode.kPersistParameters);
  }

  public void setSpeed(double speed) {
    motor.set(speed);
  }

  public Command collect() {
    return run(() -> { // planted: CMD-NO-STOP, nothing stops the motor when it ends
      motor.set(0.5);
      System.out.printf("intaking %b%n", hasPiece()); // planted: LOOP-PRINT inside run(...)
    });
  }

  public Command eject() {
    return runEnd(() -> motor.set(-0.5), () -> motor.set(0)); // fine: stops when it ends
  }

  public Command feed() {
    return run(() -> motor.set(0.4)).finallyDo(() -> motor.stopMotor()); // fine: finallyDo stops it
  }

  public Command pulse() {
    return runOnce(() -> {
      motor.set(1.0);
      Timer.delay(0.1); // planted: LOOP-BLOCK inside runOnce(...)
      motor.set(0);
    });
  }

  public boolean hasPiece() {
    return !beamBreak.get();
  }

  public void waitForPiece() {
    while (beamBreak.get()) { // planted: LOOP-BLOCK, a loop that waits on a sensor
      motor.set(0.3);
    }
  }

  public void loadSettings() {
    try {
      java.nio.file.Files.readString(java.nio.file.Path.of("/home/lvuser/intake.txt"));
    } catch (java.io.IOException e) {
      // planted: SWALLOWED-EXCEPTION, nothing reported
    }
    try {
      java.nio.file.Files.readString(java.nio.file.Path.of("/home/lvuser/other.txt"));
    } catch (java.io.IOException e) {
      DriverStation.reportError("Could not read settings", false); // fine: reported
    }
  }
}
