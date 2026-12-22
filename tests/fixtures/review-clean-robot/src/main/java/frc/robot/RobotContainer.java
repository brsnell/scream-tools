package frc.robot;

import edu.wpi.first.wpilibj2.command.Command;
import edu.wpi.first.wpilibj2.command.Commands;
import edu.wpi.first.wpilibj2.command.button.CommandXboxController;
import frc.robot.Constants.Ports;
import frc.robot.Constants.ShooterConstants;
import frc.robot.commands.RunIntake;
import frc.robot.commands.WaitForPiece;
import frc.robot.subsystems.Arm;
import frc.robot.subsystems.Climber;
import frc.robot.subsystems.ClimberCompBot;
import frc.robot.subsystems.ClimberPracticeBot;
import frc.robot.subsystems.Hopper;
import frc.robot.subsystems.Intake;
import frc.robot.subsystems.Shooter;

public class RobotContainer {
  private final Shooter shooter = new Shooter();
  private final Intake intake = new Intake();
  private final Arm arm = new Arm();
  private final Hopper hopper = new Hopper();
  private final CommandXboxController driver = new CommandXboxController(Ports.DRIVER);
  private final Climber climber;

  public RobotContainer() {
    switch (Constants.ROBOT) {
      case COMPBOT:
        climber = new ClimberCompBot(); // clean: MECH-UNUSED (bound to povDown below)
        break;
      default:
        climber = new ClimberPracticeBot();
        break;
    }
    configureBindings();
  }

  private void configureBindings() {
    arm.setDefaultCommand(arm.hold());
    // clean: BIND-DUP (one press binding for A, and a separate release binding)
    driver.a().onTrue(shooter.spin());
    driver.a().onFalse(shooter.stop());
    driver.b().whileTrue(new WaitForPiece(intake));
    driver.x().onTrue(intake.pulse());
    // clean: CMD-NEVER-ENDS (whileTrue cancels RunIntake when the button is released)
    driver.leftBumper().whileTrue(new RunIntake(intake, shooter));
    driver.rightBumper().onTrue(intake.collect().until(intake::hasPiece)); // ends
    driver.leftTrigger().toggleOnTrue(intake.collect()); // a second press ends it
    driver.rightTrigger().whileTrue(hopper.feed());
    // clean: CMD-NO-REQUIREMENT (the shooter is passed as the requirement)
    driver.back()
        .whileTrue(
            Commands.runEnd(
                () -> shooter.setSpeed(ShooterConstants.SLOW_SPEED), () -> shooter.setSpeed(0), shooter));
    driver.start().onTrue(Commands.runOnce(() -> shooter.resetEncoder())); // only resets
    // clean: CMD-NEVER-ENDS (the timeout ends it)
    driver.povUp()
        .onTrue(
            Commands.runEnd(
                    () -> shooter.setSpeed(ShooterConstants.WARM_UP_SPEED),
                    () -> shooter.setSpeed(0),
                    shooter)
                .withTimeout(ShooterConstants.WARM_UP_SECONDS));
    driver.povDown().whileTrue(climber.climb());
  }

  public Command autoCommand() {
    return Commands.sequence(Commands.waitSeconds(0.25), intake.pulse());
  }
}
