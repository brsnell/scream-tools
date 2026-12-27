package frc.robot.subsystems;

import com.ctre.phoenix6.CANBus;
import com.ctre.phoenix6.controls.VelocityVoltage;
import com.ctre.phoenix6.hardware.CANcoder;
import com.ctre.phoenix6.hardware.TalonFX;
import edu.wpi.first.math.MathUtil;
import edu.wpi.first.wpilibj.smartdashboard.SmartDashboard;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants;
import frc.robot.Constants.CanIds;
import frc.robot.Constants.ShooterConstants;

public class Shooter extends SubsystemBase {
  // ======= Hardware =======
  // clean: MERGE-MARKER (a line of equals signs in a comment is not a conflict)
  private final TalonFX leader = new TalonFX(CanIds.SHOOTER_LEADER);
  private final TalonFX follower = new TalonFX(CanIds.SHOOTER_FOLLOWER);
  private final CANcoder encoder = new CANcoder(CanIds.SHOOTER_ENCODER);
  private final TalonFX feeder = new TalonFX(CanIds.FEEDER, new CANBus(Constants.CANIVORE));
  private final VelocityVoltage velocity = new VelocityVoltage(0);

  private double kP = 0.1;
  private double lastKP = 0.1;
  private int shots = 0;

  public Shooter() {
    // clean: LOOP-CONFIG, MOTOR-NO-CURRENT-LIMIT (once each, with limits from Constants.Motors)
    leader.getConfigurator().apply(Constants.Motors.SHOOTER);
    follower.getConfigurator().apply(Constants.Motors.SHOOTER);
    feeder.getConfigurator().apply(Constants.Motors.SHOOTER);
  }

  public Command spin() {
    return runOnce(() -> leader.set(ShooterConstants.SPIN_SPEED));
  }

  public Command spinAt(double targetRpm) {
    // clean: PHOENIX-RPM (converted to rotations per second)
    return runOnce(() -> leader.setControl(velocity.withVelocity(targetRpm / 60)));
  }

  public void setSpeed(double speed) {
    leader.set(speed);
  }

  public void resetEncoder() {
    encoder.setPosition(0);
  }

  public double getFlywheelRpm() {
    // clean: GEAR-RATIO-DIRECTION (motor speed divided by motor turns per flywheel turn)
    return leader.getVelocity().getValueAsDouble() * 60 / ShooterConstants.GEAR_RATIO;
  }

  public boolean isReady() {
    return leader.getVelocity().getValueAsDouble() > ShooterConstants.READY_RPS;
  }

  public Command stop() {
    return runOnce(() -> leader.set(0));
  }

  @Override
  public void periodic() {
    SmartDashboard.putNumber("Shooter/rpm", getFlywheelRpm()); // clean: LOOP-PRINT
  }

  public boolean atTarget() {
    // clean: FLOAT-EQ (compared with a tolerance)
    return MathUtil.isNear(
        ShooterConstants.READY_RPS,
        leader.getVelocity().getValueAsDouble(),
        ShooterConstants.TOLERANCE_RPS);
  }

  public void applyTuning() {
    if (kP != lastKP) { // clean: FLOAT-EQ (change detection on a tuning value, exact on purpose)
      lastKP = kP;
    }
    if (shots == 3) { // whole numbers
      shots = 0;
    }
  }
}
