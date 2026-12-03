package frc.robot;

import edu.wpi.first.wpilibj2.command.button.CommandXboxController;
import frc.robot.commands.WaitForPiece;
import edu.wpi.first.wpilibj2.command.SubsystemBase;
import frc.robot.subsystems.Arm;
import frc.robot.subsystems.ClimberCompBot;
import frc.robot.subsystems.ClimberPracticeBot;
import frc.robot.subsystems.Intake;
import frc.robot.subsystems.Shooter;

public class RobotContainer {
  private final Shooter shooter = new Shooter();
  private final Intake intake = new Intake();
  private final Arm arm = new Arm();
  private final CommandXboxController driver = new CommandXboxController(0);
  private final SubsystemBase climber;

  public RobotContainer() {
    switch (Constants.ROBOT) {
      case COMPBOT:
        climber = new ClimberCompBot();
        break;
      default:
        climber = new ClimberPracticeBot();
        break;
    }
    configureBindings();
  }

  private void configureBindings() {
    driver.a().onTrue(shooter.spin());
    driver.a().onTrue(intake.collect()); // planted: BIND-DUP, same button and binding as above
    driver.a().onFalse(shooter.stop()); // fine: release, not press
    driver.b().whileTrue(new WaitForPiece(intake));
    driver.x().onTrue(intake.pulse());
  }
}
