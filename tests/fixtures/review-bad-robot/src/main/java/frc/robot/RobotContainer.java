package frc.robot;

import edu.wpi.first.wpilibj2.command.button.CommandXboxController;
import frc.robot.commands.RunIntake;
import frc.robot.commands.WaitForPiece;
import edu.wpi.first.wpilibj2.command.Commands;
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
        climber = new ClimberCompBot(); // planted: MECH-UNUSED, climber is never used
        break;
      default:
        climber = new ClimberPracticeBot(); // planted: MECH-UNUSED
        break;
    }
    configureBindings();
  }

  private void configureBindings() {
    driver.a().onTrue(shooter.spin());
    driver.a().onTrue(intake.collect()); // planted: BIND-DUP and CMD-NEVER-ENDS (run(...) never ends)
    driver.a().onFalse(shooter.stop()); // fine: release, not press
    driver.b().whileTrue(new WaitForPiece(intake));
    driver.x().onTrue(intake.pulse());
    // planted: CMD-NEVER-ENDS, RunIntake has no isFinished() and onTrue never cancels it
    driver.leftBumper().onTrue(new RunIntake(intake, shooter));
    driver.rightBumper().onTrue(intake.collect().until(intake::hasPiece)); // fine: ends
    driver.leftTrigger().toggleOnTrue(intake.collect()); // fine: a second press ends it
    driver.y().whileTrue(Commands.run(() -> shooter.setSpeed(0.4))); // planted: CMD-NO-REQUIREMENT
    driver.back().whileTrue(Commands.run(() -> shooter.setSpeed(0.2), shooter)); // fine: requires it
    driver.start().onTrue(Commands.runOnce(() -> shooter.resetEncoder())); // fine: only resets
    // planted: CMD-NEVER-ENDS (high: requires nothing, so nothing can interrupt it)
    driver.povUp().onTrue(Commands.run(() -> shooter.setSpeed(0.1)));
  }
}
