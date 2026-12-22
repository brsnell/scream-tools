package frc.robot.commands;

import edu.wpi.first.wpilibj2.command.Command;
import frc.robot.Constants.IntakeConstants;
import frc.robot.subsystems.Intake;
import frc.robot.subsystems.Shooter;

public class RunIntake extends Command {
  private final Intake intake;
  private final Shooter shooter;

  public RunIntake(Intake intake, Shooter shooter) {
    this.intake = intake;
    this.shooter = shooter;
    addRequirements(intake); // clean: CMD-NO-REQUIREMENT (the shooter is only read)
  }

  @Override
  public void execute() {
    if (shooter.isReady()) {
      intake.setSpeed(IntakeConstants.COLLECT_SPEED);
    }
  }

  @Override
  public void end(boolean interrupted) {
    intake.setSpeed(0);
  }
}
