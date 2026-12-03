package frc.robot.util;

import edu.wpi.first.math.geometry.Rotation2d;
import edu.wpi.first.math.util.Units;

public final class AimMath {
  private AimMath() {}

  public static double heightAt(double distance, double launchAngleDegrees) {
    return distance * Math.tan(launchAngleDegrees); // planted: UNITS-MIX, tan takes radians
  }

  public static Rotation2d heading(double headingDeg) {
    return new Rotation2d(headingDeg); // planted: UNITS-MIX, the constructor takes radians
  }

  public static double error(double targetRadians, Rotation2d current) {
    return targetRadians - current.getDegrees(); // planted: UNITS-MIX, radians minus degrees
  }

  public static double drop(double distance, double angleDegrees, double wheelRadius) {
    double angleRad = Units.degreesToRadians(angleDegrees); // fine: converted
    return distance * Math.sin(angleRad) + wheelRadius; // fine: "radius" is not radians
  }

  public static Rotation2d fromField(double headingDegrees) {
    return Rotation2d.fromDegrees(headingDegrees); // fine
  }
}
