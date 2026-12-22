package frc.robot;

import com.ctre.phoenix6.configs.TalonFXConfiguration;

public final class Constants {
  public static final class CanIds {
    public static final int DRIVE_LEFT = 1;
    public static final int DRIVE_RIGHT = 2;
    public static final int INTAKE = 11;
    public static final int ELEVATOR = 12;
    public static final int CLIMBER = 13;
  }

  public static final class ElevatorConstants {
    public static final double KP = 8.0;
    public static final double MAX_HEIGHT_METERS = 1.2;
    public static final double SCORE_HEIGHT_METERS = 0.9;
    public static final double OLD_TRIM = 0.05;
    public static final double GEARING = 9.0;
    public static final TalonFXConfiguration CONFIG = new TalonFXConfiguration();

    static {
      CONFIG.CurrentLimits.StatorCurrentLimit = 60;
    }
  }

  public static final class IntakeConstants {
    public static final double COLLECT_SPEED = 0.5;
    public static final String LOG_NAME = "Intake";
  }
}
