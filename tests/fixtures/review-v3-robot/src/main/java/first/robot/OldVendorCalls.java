package first.robot;

import com.ctre.phoenix6.swerve.SwerveDrivetrain;
import com.revrobotics.spark.SparkMax;
import com.revrobotics.spark.config.SparkMaxConfig;
import org.littletonrobotics.junction.Logger;
import org.littletonrobotics.junction.networktables.LoggedNetworkNumber;

/** Vendor library calls that the 2027 betas removed or renamed. */
public class OldVendorCalls {
  // planted: API-DEPRECATED, AdvantageKit logs WPILib tunables in 2027
  private final LoggedNetworkNumber height = new LoggedNetworkNumber("Height", 0);

  public void setUp(SwerveDrivetrain<?, ?, ?> drivetrain, SparkMax motor, SparkMaxConfig config) {
    Logger.registerURCL(null); // planted: API-DEPRECATED
    drivetrain.getPigeon2().reset(); // planted: API-DEPRECATED, renamed getPigeon
    config.apply(SparkMaxConfig.Presets.REV_NEO); // planted: API-DEPRECATED
    config.encoder.uvwAverageDepth(2); // planted: API-DEPRECATED
    motor.disable(); // planted: API-DEPRECATED, removed from every motor
  }
}
