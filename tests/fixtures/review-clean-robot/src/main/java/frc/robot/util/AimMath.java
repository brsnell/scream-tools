package frc.robot.util;

import edu.wpi.first.math.geometry.Rotation2d;
import edu.wpi.first.math.util.Units;

// clean: UNITS-MIX (every angle is converted before it is used)
public final class AimMath {
  private AimMath() {}

  public static double heightAt(double distance, double launchAngleDegrees) {
    return distance * Math.tan(Math.toRadians(launchAngleDegrees));
  }

  public static Rotation2d heading(double headingDeg) {
    return Rotation2d.fromDegrees(headingDeg);
  }

  public static double error(double targetRadians, Rotation2d current) {
    return targetRadians - current.getRadians();
  }

  public static double drop(double distance, double angleDegrees, double wheelRadius) {
    double angleRad = Units.degreesToRadians(angleDegrees);
    return distance * Math.sin(angleRad) + wheelRadius; // "radius" is not radians
  }
}
