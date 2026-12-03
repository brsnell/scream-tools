package frc.robot.commands;

import edu.wpi.first.wpilibj2.command.Command;
import frc.robot.subsystems.Intake;
import frc.robot.subsystems.Shooter;

// planted: CMD-NO-REQUIREMENT (drives the intake, never calls addRequirements)
public class RunIntake extends Command {
  private final Intake intake;
  private final Shooter shooter;

  public RunIntake(Intake intake, Shooter shooter) {
    this.intake = intake;
    this.shooter = shooter;
  }

  @Override
  public void execute() {
    if (shooter.isReady()) { // fine: only reads the shooter
      intake.setSpeed(0.6);
    }
  }

  @Override
  public void end(boolean interrupted) {
    intake.setSpeed(0);
  }
}
