package frc.robot;

import com.ctre.phoenix6.configs.TalonFXConfiguration;

public final class Constants {
  public static final class CanIds {
    public static final int SHOOTER_LEADER = 10;
    public static final int SHOOTER_FOLLOWER = 10; // planted: same ID as the leader
    public static final int SHOOTER_ENCODER = 10; // fine: a CANcoder may share an ID with a motor
    public static final int INTAKE = 11;
    public static final int ARM = 12;
    public static final int CLIMBER = 13;
    public static final int HOPPER = 14;
    public static final int FEEDER = 11; // fine: on the CANivore, not the roboRIO bus
  }

  public static final String CANIVORE = "canivore";

  public static final class Motors {
    public static final TalonFXConfiguration CLIMBER = new TalonFXConfiguration();

    static {
      CLIMBER.CurrentLimits.StatorCurrentLimit = 60;
      CLIMBER.SoftwareLimitSwitch.ForwardSoftLimitEnable = true; // fine: ClimberCompBot's limit
    }
  }

  public enum RobotType { COMPBOT, PRACTICEBOT }

  public static final RobotType ROBOT = RobotType.COMPBOT;
}
