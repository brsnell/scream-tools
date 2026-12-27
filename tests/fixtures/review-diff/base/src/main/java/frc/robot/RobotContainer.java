package frc.robot;

import edu.wpi.first.wpilibj2.command.button.CommandXboxController;
import frc.robot.subsystems.Climber;
import frc.robot.subsystems.Drive;
import frc.robot.subsystems.Elevator;
import frc.robot.subsystems.Intake;

public class RobotContainer {
  private final Drive drive = new Drive();
  private final Elevator elevator = new Elevator();
  private final Intake intake = new Intake();
  private final Climber climber = new Climber();
  private final CommandXboxController driver = new CommandXboxController(0);

  public RobotContainer() {
    drive.setDefaultCommand(drive.arcade());
    intake.setDefaultCommand(intake.idle());

    driver.a().onTrue(elevator.score());
    driver.b().whileTrue(climber.climb());
    driver.x().whileTrue(intake.collect()).onFalse(elevator.stow());
    driver.start().onTrue(elevator.stow());
  }
}
