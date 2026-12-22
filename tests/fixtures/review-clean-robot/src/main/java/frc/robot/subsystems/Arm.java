package frc.robot.subsystems;

import edu.wpi.first.math.MathUtil;
import edu.wpi.first.math.controller.PIDController;
import edu.wpi.first.math.geometry.Translation2d;
import edu.wpi.first.wpilibj.DigitalInput;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants.ArmConstants;
import frc.robot.Constants.Ports;
import java.util.ArrayList;
import java.util.List;

public class Arm extends SubsystemBase {
  private final ArmIO io = new ArmIOReal();
  // clean: LOOP-ALLOC (controller, sensor and list are created once)
  private final PIDController pid = new PIDController(ArmConstants.KP, 0, 0);
  private final DigitalInput home = new DigitalInput(Ports.ARM_HOME);
  private final List<Double> history = new ArrayList<>();
  private double targetRadians = 0;
  private double angleRadians = 0;
  private Translation2d tip = new Translation2d();

  @Override
  public void periodic() {
    // clean: MOTOR-SET-IN-PERIODIC (only reads sensors; hold() drives the motor)
    io.updateInputs();
    angleRadians = home.get() ? 0 : io.angleRadians();
    history.clear();
    history.add(angleRadians);
    tip = new Translation2d(angleRadians, 0); // small value objects are normal
  }

  public void setTarget(double radians) {
    targetRadians = MathUtil.clamp(radians, ArmConstants.MIN_RADIANS, ArmConstants.MAX_RADIANS);
  }

  public Command hold() {
    return run(() -> io.setVoltage(pid.calculate(angleRadians, targetRadians)));
  }
}
