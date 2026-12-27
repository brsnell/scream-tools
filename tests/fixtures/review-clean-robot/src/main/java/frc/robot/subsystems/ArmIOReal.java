package frc.robot.subsystems;

import com.revrobotics.spark.SparkBase.PersistMode;
import com.revrobotics.spark.SparkBase.ResetMode;
import com.revrobotics.spark.SparkLowLevel.MotorType;
import com.revrobotics.spark.SparkMax;
import com.revrobotics.spark.config.SparkMaxConfig;
import edu.wpi.first.math.util.Units;
import frc.robot.Constants.ArmConstants;
import frc.robot.Constants.CanIds;

public class ArmIOReal implements ArmIO {
  private final SparkMax motor = new SparkMax(CanIds.ARM, MotorType.kBrushless);
  private double angleRadians = 0;

  public ArmIOReal() {
    SparkMaxConfig config = new SparkMaxConfig();
    config.smartCurrentLimit(ArmConstants.CURRENT_LIMIT_AMPS);
    // clean: LOOP-CONFIG (once, in the constructor)
    motor.configure(config, ResetMode.kResetSafeParameters, PersistMode.kPersistParameters);
  }

  @Override
  public void updateInputs() {
    angleRadians = Units.rotationsToRadians(motor.getEncoder().getPosition());
  }

  @Override
  public double angleRadians() {
    return angleRadians;
  }

  @Override
  public void setVoltage(double volts) {
    motor.setVoltage(volts);
  }
}
