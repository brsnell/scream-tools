package frc.robot.subsystems;

import edu.wpi.first.math.controller.PIDController;
import edu.wpi.first.math.geometry.Translation2d;
import edu.wpi.first.wpilibj.DigitalInput;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import java.util.ArrayList;
import java.util.List;

public class Arm extends SubsystemBase {
  private final ArmIO io = new ArmIOReal();
  private final PIDController holdPid = new PIDController(1.0, 0, 0); // fine: created once
  private final List<Double> history = new ArrayList<>(); // fine: created once
  private double angle = 0;

  @Override
  public void periodic() {
    io.updateInputs();
    PIDController pid = new PIDController(0.5, 0, 0); // planted: LOOP-ALLOC, loses its state
    boolean home = new DigitalInput(3).get(); // planted: LOOP-ALLOC, re-opens the port
    List<Double> recent = new ArrayList<>(); // planted: LOOP-ALLOC (small), garbage every loop
    List<Double> older = new ArrayList<>(); // grouped with the line above
    Translation2d tip = new Translation2d(angle, 0); // fine: small value objects are normal
    holdPosition(); // planted: MOTOR-SET-IN-PERIODIC, reaches ArmIOReal.setVoltage
  }

  private void holdPosition() {
    io.setVoltage(holdPid.calculate(angle));
  }
}
