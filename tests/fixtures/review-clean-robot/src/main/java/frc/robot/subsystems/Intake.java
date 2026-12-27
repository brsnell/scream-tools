package frc.robot.subsystems;

import com.revrobotics.spark.SparkBase.PersistMode;
import com.revrobotics.spark.SparkBase.ResetMode;
import com.revrobotics.spark.SparkLowLevel.MotorType;
import com.revrobotics.spark.SparkMax;
import com.revrobotics.spark.config.SparkMaxConfig;
import edu.wpi.first.wpilibj.DigitalInput;
import edu.wpi.first.wpilibj.DriverStation;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants.CanIds;
import frc.robot.Constants.IntakeConstants;
import frc.robot.Constants.Ports;

public class Intake extends SubsystemBase {
  private final SparkMax motor = new SparkMax(CanIds.INTAKE, MotorType.kBrushless);
  private final DigitalInput beamBreak = new DigitalInput(Ports.INTAKE_BEAM_BREAK);

  public Intake() {
    SparkMaxConfig config = new SparkMaxConfig();
    config.smartCurrentLimit(IntakeConstants.CURRENT_LIMIT_AMPS);
    motor.configure(config, ResetMode.kResetSafeParameters, PersistMode.kPersistParameters);
  }

  public void setSpeed(double speed) {
    motor.set(speed);
  }

  public Command collect() {
    // clean: CMD-NO-STOP (finallyDo stops the motor however the command ends)
    return run(() -> motor.set(IntakeConstants.COLLECT_SPEED)).finallyDo(() -> motor.stopMotor());
  }

  public Command eject() {
    return runEnd(() -> motor.set(-IntakeConstants.COLLECT_SPEED), () -> motor.set(0));
  }

  public Command pulse() {
    // clean: LOOP-BLOCK (the timeout ends the command; nothing waits inside it)
    return runEnd(() -> motor.set(1.0), () -> motor.set(0)).withTimeout(IntakeConstants.PULSE_SECONDS);
  }

  public boolean hasPiece() {
    return !beamBreak.get();
  }

  public void loadSettings() {
    try {
      java.nio.file.Files.readString(java.nio.file.Path.of("/home/lvuser/intake.txt"));
    } catch (java.io.IOException e) {
      // clean: SWALLOWED-EXCEPTION
      DriverStation.reportError("Could not read settings", false);
    }
  }
}
