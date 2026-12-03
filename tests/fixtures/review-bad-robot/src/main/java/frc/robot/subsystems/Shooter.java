package frc.robot.subsystems;

import com.ctre.phoenix6.CANBus;
import com.ctre.phoenix6.configs.TalonFXConfiguration;
import com.ctre.phoenix6.hardware.CANcoder;
import com.ctre.phoenix6.hardware.TalonFX;
import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.Constants;
import frc.robot.Constants.CanIds;

public class Shooter extends SubsystemBase {
  private final TalonFX leader = new TalonFX(CanIds.SHOOTER_LEADER); // planted: MOTOR-NO-CURRENT-LIMIT
  private final TalonFX follower = new TalonFX(CanIds.SHOOTER_FOLLOWER);
  private final CANcoder encoder = new CANcoder(CanIds.SHOOTER_ENCODER);
  private final TalonFX feeder = new TalonFX(CanIds.FEEDER, new CANBus(Constants.CANIVORE));
  private final TalonFXConfiguration config = new TalonFXConfiguration();

  private boolean wasAtSpeed = false;

  public Shooter() {
    leader.getConfigurator().apply(config); // fine: once, in the constructor
  }

  public Command spin() {
    return runOnce(() -> leader.set(0.8));
  }

  public void setSpeed(double speed) {
    leader.set(speed);
  }

  public void resetEncoder() {
    encoder.setPosition(0);
  }

  public boolean isReady() {
    return leader.getVelocity().getValueAsDouble() > 50;
  }

  public Command stop() {
    return runOnce(() -> leader.set(0));
  }

  private void refreshConfig() {
    follower.getConfigurator().apply(config); // planted: LOOP-CONFIG, reached from periodic()
  }

  @Override
  public void periodic() {
    refreshConfig();
    System.out.println("Shooter speed: " + leader.getVelocity()); // planted: LOOP-PRINT
    boolean atSpeed = leader.getVelocity().getValueAsDouble() > 50;
    if (atSpeed != wasAtSpeed) {
      System.out.println("Shooter at speed: " + atSpeed); // planted: LOOP-PRINT, medium (guarded)
    }
    wasAtSpeed = atSpeed;
  }

  private static final double TARGET_RPS = 60.0;
  private double kP = 0.1;
  private double lastKP = 0.1;
  private int shots = 0;

  public boolean atTarget() {
    return leader.getVelocity().getValueAsDouble() == TARGET_RPS; // planted: FLOAT-EQ
  }

  public void applyTuning() {
    if (kP != lastKP) { // fine: change detection on a tuning value, exact on purpose
      lastKP = kP;
    }
    if (shots == 3) { // fine: whole numbers
      shots = 0;
    }
  }
}
