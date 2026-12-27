package frc.robot;

import edu.wpi.first.wpilibj2.command.button.CommandXboxController;
import frc.robot.subsystems.Drive;
import frc.robot.subsystems.Elevator;
import frc.robot.subsystems.Intake;
import frc.robot.subsystems.Shooter;

public class RobotContainer {
  private final Drive drive = new Drive();
  private final Elevator elevator = new Elevator();
  private final Intake intake = new Intake();
  private final Shooter shooter = new Shooter();
  private final CommandXboxController driver = new CommandXboxController(0);

  public RobotContainer() {
    drive.setDefaultCommand(drive.slowArcade());
    elevator.setDefaultCommand(elevator.hold());

    driver.a().onTrue(shooter.shoot());
    driver.x().whileTrue(intake.eject()).onFalse(elevator.stow());
    driver.y().onTrue(elevator.score());
    driver.start().onTrue(elevator.stow());
  }
}
