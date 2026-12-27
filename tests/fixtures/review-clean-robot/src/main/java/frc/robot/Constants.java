package frc.robot;

import com.ctre.phoenix6.configs.TalonFXConfiguration;

// clean: CONST-MAGIC (every ID, port, gain and setpoint has a name here)
public final class Constants {
  public static final class CanIds {
    public static final int SHOOTER_LEADER = 10;
    public static final int SHOOTER_FOLLOWER = 15; // clean: CAN-DUP (its own ID)
    public static final int SHOOTER_ENCODER = 10; // a CANcoder may share an ID with a motor
    public static final int INTAKE = 11;
    public static final int ARM = 12;
    public static final int CLIMBER = 13;
    public static final int HOPPER = 14;
    public static final int FEEDER = 11; // on the CANivore, not the roboRIO bus
  }

  public static final class Ports {
    public static final int DRIVER = 0;
    public static final int INTAKE_BEAM_BREAK = 0;
    public static final int ARM_HOME = 3;
  }

  public static final class ShooterConstants {
    public static final double GEAR_RATIO = 1.5; // motor turns per flywheel turn
    public static final double READY_RPS = 50.0;
    public static final double TOLERANCE_RPS = 1.0;
    public static final double SPIN_SPEED = 0.8;
    public static final double SLOW_SPEED = 0.2;
    public static final double WARM_UP_SPEED = 0.1;
    public static final double WARM_UP_SECONDS = 2.0;
  }

  public static final class IntakeConstants {
    public static final int CURRENT_LIMIT_AMPS = 30;
    public static final double COLLECT_SPEED = 0.5;
    public static final double PULSE_SECONDS = 0.1;
  }

  public static final class ArmConstants {
    public static final int CURRENT_LIMIT_AMPS = 40;
    public static final double KP = 0.5;
    public static final double MIN_RADIANS = 0.0;
    public static final double MAX_RADIANS = 1.5;
  }

  public static final class HopperConstants {
    public static final int CURRENT_LIMIT_AMPS = 30;
    public static final double FEED_SPEED = 0.4;
  }

  public static final class ClimberConstants {
    public static final double CLIMB_SPEED = 0.6;
  }

  public static final String CANIVORE = "canivore";

  public static final class Motors {
    public static final TalonFXConfiguration SHOOTER = new TalonFXConfiguration();
    public static final TalonFXConfiguration CLIMBER = new TalonFXConfiguration();

    static {
      SHOOTER.CurrentLimits.StatorCurrentLimit = 80;
      SHOOTER.CurrentLimits.StatorCurrentLimitEnable = true;
      CLIMBER.CurrentLimits.StatorCurrentLimit = 60;
      CLIMBER.CurrentLimits.StatorCurrentLimitEnable = true;
      CLIMBER.SoftwareLimitSwitch.ForwardSoftLimitEnable = true;
      CLIMBER.SoftwareLimitSwitch.ForwardSoftLimitThreshold = 20;
    }
  }

  public enum RobotType { COMPBOT, PRACTICEBOT }

  public static final RobotType ROBOT = RobotType.COMPBOT;
}
