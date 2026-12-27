package frc.robot;

import com.ctre.phoenix6.configs.TalonFXConfiguration;

public final class Constants {
  public static final class CanIds {
    public static final int DRIVE_LEFT = 1;
    public static final int DRIVE_RIGHT = 3;
    public static final int INTAKE = 11;
    public static final int ELEVATOR = 12;
    public static final int SHOOTER = 14; // new
  }

  public static final class ElevatorConstants {
    public static final double KP = 40.0;
    public static final double MAX_HEIGHT_METERS = 1.4;
    public static final double SCORE_HEIGHT_METERS = 1.1;
    public static final double GEARING =
        9.0; // same value, only reformatted
    public static final TalonFXConfiguration CONFIG = new TalonFXConfiguration();

    static {
      CONFIG.CurrentLimits.StatorCurrentLimit = 80;
    }
  }

  public static final class IntakeConstants {
    public static final double COLLECT_SPEED = 0.7;
    public static final String LOG_NAME = "IntakeRoller";
  }
}
